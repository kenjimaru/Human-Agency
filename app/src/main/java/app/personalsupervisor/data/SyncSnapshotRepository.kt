package app.personalsupervisor.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import java.time.Clock
import java.util.TreeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal interface SyncSnapshotStore {
    suspend fun readAllTables(tables: List<String>): Map<String, List<Map<String, Any?>>>
    suspend fun replaceAllTablesTransactional(
        tablesToClear: List<String>,
        rowsByTable: Map<String, List<Map<String, Any?>>>,
    )
}

internal class RoomSyncSnapshotStore(
    private val database: TaskDatabase,
) : SyncSnapshotStore {
    override suspend fun readAllTables(tables: List<String>): Map<String, List<Map<String, Any?>>> =
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val db = database.openHelper.readableDatabase
                val result = linkedMapOf<String, List<Map<String, Any?>>>()
                for (table in tables) {
                    val rows = mutableListOf<Map<String, Any?>>()
                    db.query("SELECT * FROM $table").use { cursor ->
                        val colNames = cursor.columnNames
                        while (cursor.moveToNext()) {
                            val row = TreeMap<String, Any?>()
                            for (i in colNames.indices) {
                                row[colNames[i]] = when (cursor.getType(i)) {
                                    Cursor.FIELD_TYPE_NULL -> null
                                    Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
                                    Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i)
                                    Cursor.FIELD_TYPE_STRING -> cursor.getString(i)
                                    else -> throw IllegalStateException("Unsupported column type in $table.${colNames[i]}")
                                }
                            }
                            rows.add(row)
                        }
                    }
                    result[table] = rows
                }
                result
            }
        }

    override suspend fun replaceAllTablesTransactional(
        tablesToClear: List<String>,
        rowsByTable: Map<String, List<Map<String, Any?>>>,
    ) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val db = database.openHelper.writableDatabase
                for (table in tablesToClear) {
                    db.execSQL("DELETE FROM $table")
                }
                for (table in SYNC_SNAPSHOT_TABLES) {
                    val rows = rowsByTable[table].orEmpty()
                    for (row in rows) {
                        val values = ContentValues()
                        for ((col, value) in row) {
                            when (value) {
                                null -> values.putNull(col)
                                is Boolean -> values.put(col, if (value) 1L else 0L)
                                is Int -> values.put(col, value)
                                is Long -> values.put(col, value)
                                is Float -> values.put(col, value)
                                is Double -> values.put(col, value)
                                is Number -> values.put(col, value.toLong())
                                is String -> values.put(col, value)
                                else -> values.put(col, value.toString())
                            }
                        }
                        val insertedId = db.insert(table, SQLiteDatabase.CONFLICT_ABORT, values)
                        if (insertedId == -1L) {
                            throw IllegalStateException("Failed inserting row into $table")
                        }
                    }
                }
            }
        }
    }
}

internal sealed interface SyncExportResult {
    data class Success(val bytesWritten: Long, val summary: SyncSnapshotSummary) : SyncExportResult
    data object Cancelled : SyncExportResult
    data class Failed(val reason: String) : SyncExportResult
}

internal sealed interface SyncImportResult {
    data class Success(val summary: SyncSnapshotSummary) : SyncImportResult
    data class Failed(val reason: String) : SyncImportResult
}

internal class SyncSnapshotRepository(
    private val store: SyncSnapshotStore,
    private val clock: Clock = Clock.systemUTC(),
    private val deviceNameProvider: () -> String = { Build.MODEL ?: "Android" },
) {
    suspend fun exportSnapshot(): Pair<String, SyncSnapshotSummary> {
        val payload = store.readAllTables(SYNC_SNAPSHOT_TABLES)
        val exportedAtUtc = clock.instant().toString()
        val sourceDevice = deviceNameProvider().ifBlank { "Android" }
        return SyncSnapshotCodec.encode(exportedAtUtc, sourceDevice, payload)
    }

    suspend fun exportToUri(context: Context, uri: Uri): SyncExportResult {
        return try {
            val (json, summary) = exportSnapshot()
            val bytes = json.toByteArray(Charsets.UTF_8)
            withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openOutputStream(uri, "wt")
                    ?: throw IllegalStateException("Could not open selected output file.")
                stream.use { out ->
                    out.write(bytes)
                    out.flush()
                }
            }
            SyncExportResult.Success(bytes.size.toLong(), summary)
        } catch (failure: Exception) {
            SyncExportResult.Failed(failure.message ?: "Snapshot export failed.")
        }
    }

    suspend fun readAndValidateUri(context: Context, uri: Uri): SyncSnapshotValidationResult {
        return try {
            val rawJson = withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Could not open selected snapshot file.")
                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
            SyncSnapshotCodec.parseAndValidate(rawJson)
        } catch (failure: Exception) {
            SyncSnapshotValidationResult.Invalid(failure.message ?: "Could not read selected file.")
        }
    }

    suspend fun importSnapshotOverwrite(snapshot: SyncSnapshot): SyncImportResult {
        if (!SyncSnapshotCodec.verifySnapshotChecksum(snapshot)) {
            return SyncImportResult.Failed("Snapshot validation failed (checksum or version mismatch).")
        }
        return try {
            store.replaceAllTablesTransactional(SYNC_CLEAR_TABLES, snapshot.payload)
            val counts = linkedMapOf<String, Int>()
            var total = 0
            for (table in SYNC_SNAPSHOT_TABLES) {
                val size = snapshot.payload[table]?.size ?: 0
                counts[table] = size
                total += size
            }
            SyncImportResult.Success(
                SyncSnapshotSummary(
                    exportedAtUtc = snapshot.exportedAtUtc,
                    sourceDevice = snapshot.sourceDevice,
                    tableCounts = counts,
                    totalRecords = total,
                ),
            )
        } catch (failure: Exception) {
            SyncImportResult.Failed(failure.message ?: "Atomic snapshot import failed; local data preserved.")
        }
    }
}
