package app.personalsupervisor.ai

import android.content.Context
import androidx.core.content.edit
import app.personalsupervisor.data.SyncSnapshotCodec
import java.io.File
import java.time.LocalDate

private const val MAX_PERSISTED_CHAT_MESSAGES = 100
private const val MAX_DAILY_BACKUPS = 7

internal data class ChatBackupSummary(
    val backupCount: Int = 0,
    val latestFileName: String? = null,
    val latestMessageCount: Int = 0,
)

internal interface AiChatStore {
    fun loadMessages(): List<AiChatMessage>
    fun saveMessages(messages: List<AiChatMessage>)
    fun clear()
    fun backupSummary(): ChatBackupSummary = ChatBackupSummary()
    fun restoreLatestBackup(): List<AiChatMessage>? = null
    fun exportLatestJson(): String = AiChatCodec.encode(loadMessages())
}

internal object AiChatCodec {
    fun encode(messages: List<AiChatMessage>): String {
        val trimmed = messages.takeLast(MAX_PERSISTED_CHAT_MESSAGES)
        val payload = trimmed.map { msg ->
            linkedMapOf<String, Any?>(
                "id" to msg.id,
                "isUser" to msg.isUser,
                "text" to msg.text,
                "actions" to msg.actions.map { act ->
                    linkedMapOf<String, Any?>(
                        "label" to act.label,
                        "succeeded" to act.succeeded,
                    )
                },
            )
        }
        return SyncSnapshotCodec.encodeJsonValue(payload)
    }

    fun decode(rawJson: String): List<AiChatMessage> {
        if (rawJson.isBlank()) return emptyList()
        val list = runCatching { SyncSnapshotCodec.parseJsonValue(rawJson) as? List<*> }.getOrNull()
            ?: return emptyList()
        return list.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val text = obj["text"] as? String ?: return@mapNotNull null
            val isUser = (obj["isUser"] as? Boolean) ?: false
            val id = (obj["id"] as? String)?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString()
            val actions = (obj["actions"] as? List<*>).orEmpty().mapNotNull { a ->
                val ao = a as? Map<*, *> ?: return@mapNotNull null
                val label = ao["label"] as? String ?: return@mapNotNull null
                val ok = (ao["succeeded"] as? Boolean) ?: true
                AiActionRecord(label = label, succeeded = ok)
            }
            AiChatMessage(id = id, isUser = isUser, text = text, actions = actions)
        }
    }
}

/**
 * Persists the local AI chat log and automatically keeps rolling on-device backups
 * (chat-log-latest.json + up to 7 daily snapshots). Never synced to Supabase.
 */
internal class LocalFileChatBackup(
    private val backupDir: File,
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
) {
    private val latestFile: File get() = File(backupDir, "chat-log-latest.json")

    fun writeBackup(encodedJson: String) {
        runCatching {
            if (!backupDir.exists()) backupDir.mkdirs()
            latestFile.writeText(encodedJson, Charsets.UTF_8)
            val dailyFile = File(backupDir, "chat-log-${todayProvider()}.json")
            dailyFile.writeText(encodedJson, Charsets.UTF_8)
            pruneDailyBackups()
        }
    }

    fun summary(): ChatBackupSummary {
        if (!backupDir.exists()) return ChatBackupSummary()
        val dailies = backupDir.listFiles { f ->
            f.isFile && f.name.startsWith("chat-log-") && f.name.endsWith(".json") && f.name != "chat-log-latest.json"
        }.orEmpty().sortedByDescending { it.name }
        val latestExists = latestFile.exists() && latestFile.length() > 0L
        val target = when {
            latestExists -> latestFile
            dailies.isNotEmpty() -> dailies.first()
            else -> null
        }
        val count = if (target != null) {
            runCatching { AiChatCodec.decode(target.readText(Charsets.UTF_8)).size }.getOrDefault(0)
        } else 0
        return ChatBackupSummary(
            backupCount = dailies.size,
            latestFileName = target?.name,
            latestMessageCount = count,
        )
    }

    fun readLatest(): List<AiChatMessage>? {
        if (!backupDir.exists()) return null
        val target = if (latestFile.exists() && latestFile.length() > 0L) {
            latestFile
        } else {
            backupDir.listFiles { f ->
                f.isFile && f.name.startsWith("chat-log-") && f.name.endsWith(".json")
            }.orEmpty().maxByOrNull { it.name }
        } ?: return null
        return runCatching {
            AiChatCodec.decode(target.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun pruneDailyBackups() {
        val dailies = backupDir.listFiles { f ->
            f.isFile && f.name.startsWith("chat-log-") && f.name.endsWith(".json") && f.name != "chat-log-latest.json"
        }.orEmpty().sortedByDescending { it.name }
        dailies.drop(MAX_DAILY_BACKUPS).forEach { runCatching { it.delete() } }
    }
}

internal class SharedPrefsAiChatStore(context: Context) : AiChatStore {
    private val prefs = context.getSharedPreferences("human_agency_chat_log_v2", Context.MODE_PRIVATE)
    private val backups = LocalFileChatBackup(File(context.filesDir, "chat_backups"))

    override fun loadMessages(): List<AiChatMessage> =
        AiChatCodec.decode(prefs.getString("messages_json", "").orEmpty())

    override fun saveMessages(messages: List<AiChatMessage>) {
        val encoded = AiChatCodec.encode(messages)
        prefs.edit { putString("messages_json", encoded) }
        if (messages.isNotEmpty()) {
            backups.writeBackup(encoded)
        }
    }

    override fun clear() {
        prefs.edit { remove("messages_json") }
    }

    override fun backupSummary(): ChatBackupSummary = backups.summary()

    override fun restoreLatestBackup(): List<AiChatMessage>? {
        val restored = backups.readLatest() ?: return null
        if (restored.isNotEmpty()) {
            prefs.edit { putString("messages_json", AiChatCodec.encode(restored)) }
        }
        return restored
    }

    override fun exportLatestJson(): String =
        prefs.getString("messages_json", null)?.takeIf { it.isNotBlank() }
            ?: backups.readLatest()?.let(AiChatCodec::encode)
            ?: "[]"
}
