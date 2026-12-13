package app.personalsupervisor.domain

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** The context fingerprint must represent material inputs, not evaluation time. */
internal data class InterventionIdentity(
    val type: InterventionType,
    val trigger: SupervisionTrigger?,
    val taskId: String?,
    val commitmentId: String?,
    val planRevisionId: String?,
    val contextFingerprint: String,
    val policyVersion: Int,
) {
    init {
        require(contextFingerprint.isNotBlank() && policyVersion > 0)
    }

    fun equivalenceKey(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val fields = listOf(type.name, trigger?.name, taskId, commitmentId, planRevisionId,
            contextFingerprint, policyVersion.toString())
        fields.forEach { value ->
            val bytes = value?.toByteArray(StandardCharsets.UTF_8)
            digest.update(ByteBuffer.allocate(4).putInt(bytes?.size ?: -1).array())
            if (bytes != null) digest.update(bytes)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
