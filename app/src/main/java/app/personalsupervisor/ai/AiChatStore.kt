package app.personalsupervisor.ai

import android.content.Context
import androidx.core.content.edit
import app.personalsupervisor.data.SyncSnapshotCodec

private const val MAX_PERSISTED_CHAT_MESSAGES = 100

internal interface AiChatStore {
    fun loadMessages(): List<AiChatMessage>
    fun saveMessages(messages: List<AiChatMessage>)
    fun clear()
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

internal class SharedPrefsAiChatStore(context: Context) : AiChatStore {
    private val prefs = context.getSharedPreferences("human_agency_chat_log_v2", Context.MODE_PRIVATE)

    override fun loadMessages(): List<AiChatMessage> =
        AiChatCodec.decode(prefs.getString("messages_json", "").orEmpty())

    override fun saveMessages(messages: List<AiChatMessage>) {
        val encoded = AiChatCodec.encode(messages)
        prefs.edit { putString("messages_json", encoded) }
    }

    override fun clear() {
        prefs.edit { remove("messages_json") }
    }
}
