package app.personalsupervisor.sync

import app.personalsupervisor.data.SyncImportResult
import app.personalsupervisor.data.SyncSnapshotCodec
import app.personalsupervisor.data.SyncSnapshotRepository
import app.personalsupervisor.data.SyncSnapshotValidationResult
import java.time.Instant

internal sealed interface SupabaseSyncOutcome {
    data class Success(val message: String) : SupabaseSyncOutcome
    data class Error(val message: String) : SupabaseSyncOutcome
}

internal class SupabaseSyncRepository(
    private val configStore: SupabaseConfigStore,
    private val transport: SupabaseTransport,
    private val snapshotRepository: SyncSnapshotRepository,
) {
    fun readConfig(): SupabaseConfig = configStore.readConfig()
    fun saveConfig(config: SupabaseConfig) = configStore.saveConfig(config)
    fun readLastStatus(): String? = configStore.readLastStatus()
    fun readLastSyncAtUtc(): String? = configStore.readLastSyncAtUtc()

    suspend fun pushNow(): SupabaseSyncOutcome {
        val config = configStore.readConfig()
        val session = when (val auth = transport.signIn(config)) {
            is SupabaseAuthResult.Success -> auth.session
            is SupabaseAuthResult.Error -> return recordError(auth.message)
        }
        val (json, summary) = try {
            snapshotRepository.exportSnapshot()
        } catch (failure: Exception) {
            return recordError("Local export failed: ${failure.message ?: "error"}")
        }
        val validated = SyncSnapshotCodec.parseAndValidate(json)
        if (validated !is SyncSnapshotValidationResult.Valid) {
            return recordError("Local snapshot validation failed.")
        }
        return when (val pushed = transport.push(config, session, json, validated.snapshot.payloadSha256, summary)) {
            is SupabasePushResult.Success -> {
                configStore.saveLastSyncAtUtc(summary.exportedAtUtc)
                configStore.saveLastRemoteSha256(validated.snapshot.payloadSha256)
                recordSuccess("Pushed ${summary.totalRecords} records (${summary.sourceDevice}).")
            }
            is SupabasePushResult.Error -> recordError(pushed.message)
        }
    }

    suspend fun pullNow(): SupabaseSyncOutcome {
        val config = configStore.readConfig()
        val session = when (val auth = transport.signIn(config)) {
            is SupabaseAuthResult.Success -> auth.session
            is SupabaseAuthResult.Error -> return recordError(auth.message)
        }
        return when (val pulled = transport.pull(config, session)) {
            SupabasePullResult.Empty -> recordSuccess("No remote snapshot found yet.")
            is SupabasePullResult.Error -> recordError(pulled.message)
            is SupabasePullResult.Found -> applyRemote(pulled.record)
        }
    }

    suspend fun syncNow(): SupabaseSyncOutcome {
        val config = configStore.readConfig()
        if (!config.isConfigured) {
            return recordError("Configure Supabase settings first.")
        }
        val session = when (val auth = transport.signIn(config)) {
            is SupabaseAuthResult.Success -> auth.session
            is SupabaseAuthResult.Error -> return recordError(auth.message)
        }
        val (localJson, localSummary) = try {
            snapshotRepository.exportSnapshot()
        } catch (failure: Exception) {
            return recordError("Local export failed: ${failure.message ?: "error"}")
        }
        val localValid = SyncSnapshotCodec.parseAndValidate(localJson)
        if (localValid !is SyncSnapshotValidationResult.Valid) {
            return recordError("Local snapshot validation failed.")
        }
        val localSha = localValid.snapshot.payloadSha256

        return when (val pulled = transport.pull(config, session)) {
            is SupabasePullResult.Error -> recordError(pulled.message)
            SupabasePullResult.Empty -> {
                when (val pushed = transport.push(config, session, localJson, localSha, localSummary)) {
                    is SupabasePushResult.Success -> {
                        configStore.saveLastSyncAtUtc(localSummary.exportedAtUtc)
                        configStore.saveLastRemoteSha256(localSha)
                        recordSuccess("Initial push complete (${localSummary.totalRecords} records).")
                    }
                    is SupabasePushResult.Error -> recordError(pushed.message)
                }
            }
            is SupabasePullResult.Found -> {
                val remote = pulled.record
                if (remote.payloadSha256.equals(localSha, ignoreCase = true)) {
                    configStore.saveLastRemoteSha256(remote.payloadSha256)
                    return recordSuccess("Already in sync (${localSummary.totalRecords} records).")
                }
                val lastRemoteSha = configStore.readLastRemoteSha256()
                val remoteTime = runCatching { Instant.parse(remote.exportedAtUtc) }.getOrNull()
                val lastSyncTime = configStore.readLastSyncAtUtc()?.let { runCatching { Instant.parse(it) }.getOrNull() }
                val remoteIsNewer = lastRemoteSha != remote.payloadSha256 &&
                    (lastSyncTime == null || (remoteTime != null && remoteTime.isAfter(lastSyncTime)))

                if (remoteIsNewer) {
                    applyRemote(remote)
                } else {
                    when (val pushed = transport.push(config, session, localJson, localSha, localSummary)) {
                        is SupabasePushResult.Success -> {
                            configStore.saveLastSyncAtUtc(localSummary.exportedAtUtc)
                            configStore.saveLastRemoteSha256(localSha)
                            recordSuccess("Synced local changes (${localSummary.totalRecords} records).")
                        }
                        is SupabasePushResult.Error -> recordError(pushed.message)
                    }
                }
            }
        }
    }

    private suspend fun applyRemote(remote: RemoteSnapshotRecord): SupabaseSyncOutcome {
        return when (val valid = SyncSnapshotCodec.parseAndValidate(remote.snapshotJson)) {
            is SyncSnapshotValidationResult.Invalid -> recordError("Remote snapshot rejected: ${valid.reason}")
            is SyncSnapshotValidationResult.Valid -> {
                when (val imported = snapshotRepository.importSnapshotOverwrite(valid.snapshot)) {
                    is SyncImportResult.Failed -> recordError(imported.reason)
                    is SyncImportResult.Success -> {
                        configStore.saveLastSyncAtUtc(imported.summary.exportedAtUtc)
                        configStore.saveLastRemoteSha256(valid.snapshot.payloadSha256)
                        recordSuccess(
                            "Pulled ${imported.summary.totalRecords} records from ${imported.summary.sourceDevice}.",
                        )
                    }
                }
            }
        }
    }

    private fun recordSuccess(msg: String): SupabaseSyncOutcome.Success {
        configStore.saveLastStatus(msg)
        return SupabaseSyncOutcome.Success(msg)
    }

    private fun recordError(msg: String): SupabaseSyncOutcome.Error {
        configStore.saveLastStatus(msg)
        return SupabaseSyncOutcome.Error(msg)
    }
}
