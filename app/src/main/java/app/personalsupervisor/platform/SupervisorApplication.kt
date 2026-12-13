package app.personalsupervisor.platform

import android.app.Application
import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import android.provider.Settings
import app.personalsupervisor.data.PlanningRepository
import app.personalsupervisor.data.RoomActivityRepository
import app.personalsupervisor.data.RoomTaskRepository
import app.personalsupervisor.data.RecoveryHistoryRepository
import app.personalsupervisor.data.AccountabilityRepository
import app.personalsupervisor.data.TaskDatabase
import app.personalsupervisor.domain.ActivityClock
import app.personalsupervisor.domain.Reading
import java.util.UUID
import java.time.Clock

class SupervisorApplication : Application() {
    private val database by lazy { TaskDatabase.open(this) }
    internal val tasks by lazy { RoomTaskRepository(database) }
    private val bootCount by lazy {
        runCatching { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1) }
            .getOrDefault(-1).takeIf { it >= 0 }
    }
    internal val clock = ActivityClock {
        Reading(System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount)
    }
    private val installationId by lazy {
        val idFile = AtomicFile(File(noBackupFilesDir, "activity-installation"))
        if (idFile.baseFile.exists()) {
            idFile.readFully().toString(Charsets.UTF_8)
        } else {
            val id = UUID.randomUUID().toString()
            val output = idFile.startWrite()
            try {
                output.write(id.toByteArray(Charsets.UTF_8))
                idFile.finishWrite(output)
            } catch (failure: Exception) {
                idFile.failWrite(output)
                throw failure
            }
            id
        }
    }
    internal val planning by lazy { PlanningRepository(database) }
    internal val activities by lazy { RoomActivityRepository(database, clock) { installationId } }
    internal val recoveryHistory by lazy { RecoveryHistoryRepository(database) }
    internal val accountability by lazy { AccountabilityRepository(database, Clock.systemUTC()) }
}
