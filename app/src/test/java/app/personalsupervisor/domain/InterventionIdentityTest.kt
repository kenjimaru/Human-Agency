package app.personalsupervisor.domain

import org.junit.Assert.*
import org.junit.Test

class InterventionIdentityTest {
    private val identity = InterventionIdentity(InterventionType.InitialAssignment,
        SupervisionTrigger.WorkingDayBegins, "task", null, "plan", "context", 1)

    @Test fun equivalentInputsRetainTheSameKey() {
        assertEquals(identity.equivalenceKey(), identity.copy().equivalenceKey())
        assertEquals(64, identity.equivalenceKey().length)
    }

    @Test fun materialChangesAndFieldBoundariesChangeTheKey() {
        val variants = listOf(identity.copy(contextFingerprint = "changed"),
            identity.copy(policyVersion = 2), identity.copy(taskId = "other"),
            identity.copy(trigger = SupervisionTrigger.ExplicitRequest),
            identity.copy(commitmentId = "commit"), identity.copy(planRevisionId = null))
        variants.forEach { assertNotEquals(identity.equivalenceKey(), it.equivalenceKey()) }
        assertNotEquals(identity.copy(taskId = "ab", commitmentId = "c").equivalenceKey(),
            identity.copy(taskId = "a", commitmentId = "bc").equivalenceKey())
        assertNotEquals(identity.copy(commitmentId = "").equivalenceKey(), identity.equivalenceKey())
    }
}
