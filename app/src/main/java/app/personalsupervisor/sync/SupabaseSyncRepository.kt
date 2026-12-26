package app.personalsupervisor.sync

import app.personalsupervisor.ai.AiConfigStore
import app.personalsupervisor.ai.AiUsageEnvelopeCodec
import app.personalsupervisor.data.SyncImportResult
import app.personalsupervisor.data.SyncSnapshotCodec
import app.personalsupervisor.data.SyncSnapshotRepository
import app.personalsupervisor.data.SyncSnapshotValidationResult
import java.time.Instant
import java.time.YearMonth

internal sealed interface SupabaseSyncOutcome {
    data class Success(val message: String) : SupabaseSyncOutcome
    data class Error(val message: String) : SupabaseSyncOutcome
}

internal class SupabaseSyncRepository(
    private val configStore: SupabaseConfigStore,
    private val transport: SupabaseTransport,
    private val snapshotRepository: SyncSnapshotRepository,
    private val aiConfigStore: AiConfigStore? = null,
) {
    fun readConfig(): SupabaseConfig = configStore.readConfig()
    fun saveConfig(config: SupabaseConfig) = configStore.saveConfig(config)
    fun readLastStatus(): String? = configStore.readLastStatus()
    fun readLastSyncAtUtc(): String? = configStore.readLastSyncAtUtc()

    private fun enrichWithUsage(snapshotJson: String): String {
        val store = aiConfigStore ?: return snapshotJson
        val month = YearMonth.now()
        val usageMap = store.readDeviceUsageMap(month)
        return AiUsageEnvelopeCodec.injectIntoSnapshotJson(snapshotJson, month.toString(), usageMap)
    }

    private fun mergeUsageFromRemote(snapshotJson: String) {
        val store = aiConfigStore ?: return
        val (monthKey, remoteMap) = AiUsageEnvelopeCodec.extractFromSnapshotJson(snapshotJson) ?: return
        store.mergeRemoteUsageMap(monthKey, remoteMap, YearMonth.now())
    }

    suspend fun pushNow(): SupabaseSyncOutcome {
        val config = configStore.readConfig()
        val session = when (val auth = transport.signIn(config)) {
            is SupabaseAuthResult.Success -> auth.session
            is SupabaseAuthResult.Error -> return recordError(auth.message)
        }
        // Best-effort merge of remote AI usage so pushing never wipes another device's token count.
        when (val existing = transport.pull(config, session)) {
            is SupabasePullResult.Found -> mergeUsageFromRemote(existing.record.snapshotJson)
            else -> Unit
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
        val uploadJson = enrichWithUsage(json)
        return when (val pushed = transport.push(config, session, uploadJson, validated.snapshot.payloadSha256, summary)) {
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
                val uploadJson = enrichWithUsage(localJson)
                when (val pushed = transport.push(config, session, uploadJson, localSha, localSummary)) {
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
                val month = YearMonth.now()
                val remoteUsage = AiUsageEnvelopeCodec.extractFromSnapshotJson(remote.snapshotJson)
                mergeUsageFromRemote(remote.snapshotJson)

                // Protect against an empty/fresh local device accidentally overwriting a populated remote snapshot.
                if (localSummary.totalRecords == 0 && remote.payloadSha256 != localSha) {
                    return applyRemote(remote)
                }

                if (remote.payloadSha256.equals(localSha, ignoreCase = true)) {
                    configStore.saveLastRemoteSha256(remote.payloadSha256)
                    val localUsage = aiConfigStore?.readDeviceUsageMap(month).orEmpty()
                    val remoteMap = remoteUsage?.takeIf { it.first == month.toString() }?.second.orEmpty()
                    val usageNeedsPush = localUsage.isNotEmpty() && localUsage != remoteMap
                    if (usageNeedsPush) {
                        val uploadJson = enrichWithUsage(localJson)
                        return when (val pushed = transport.push(config, session, uploadJson, localSha, localSummary)) {
                            is SupabasePushResult.Success -> {
                                recordSuccess("In sync (${localSummary.totalRecords} records · usage updated).")
                            }
                            is SupabasePushResult.Error -> recordError(pushed.message)
                        }
                    }
                    return recordSuccess("Already in sync (${localSummary.totalRecords} records · ${remote.sourceDevice}).")
                }
                val lastRemoteSha = configStore.readLastRemoteSha256()
                val remoteTime = runCatching { Instant.parse(remote.exportedAtUtc) }.getOrNull()
                val lastSyncTime = configStore.readLastSyncAtUtc()?.let { runCatching { Instant.parse(it) }.getOrNull() }
                val remoteIsNewer = lastRemoteSha != remote.payloadSha256 &&
                    (lastSyncTime == null || (remoteTime != null && remoteTime.isAfter(lastSyncTime)))

                if (remoteIsNewer) {
                    applyRemote(remote)
                } else {
                    val uploadJson = enrichWithUsage(localJson)
                    when (val pushed = transport.push(config, session, uploadJson, localSha, localSummary)) {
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
        mergeUsageFromRemote(remote.snapshotJson)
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
