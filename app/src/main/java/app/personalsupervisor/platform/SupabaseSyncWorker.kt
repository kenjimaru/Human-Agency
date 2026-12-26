package app.personalsupervisor.platform

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.personalsupervisor.sync.SupabaseSyncOutcome

/**
 * Best-effort background sync worker scheduled when the app moves to background/closes.
 * Guarantees pending local changes reach Supabase even if Android terminates the UI process.
 */
class SupabaseSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? SupervisorApplication ?: return Result.failure()
        val cfg = app.supabaseSync.readConfig()
        if (!cfg.autoSync || !cfg.isConfigured) return Result.success()
        return when (app.supabaseSync.syncNow()) {
            is SupabaseSyncOutcome.Success -> Result.success()
            is SupabaseSyncOutcome.Error -> if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
}
