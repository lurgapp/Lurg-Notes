package pro.lurg.notes.shared

import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import retrofit2.HttpException

internal object NotesWork {
    private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun activate(context: Context) {
        val work = WorkManager.getInstance(context)
        val periodic = PeriodicWorkRequestBuilder<NotesWorker>(15, TimeUnit.MINUTES, 5, TimeUnit.MINUTES)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true).build())
            .build()
        work.enqueueUniquePeriodicWork("notes-periodic", ExistingPeriodicWorkPolicy.KEEP, periodic)
        work.enqueueUniqueWork("notes-open", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<NotesWorker>().setConstraints(connected).build())
    }

    fun stopPeriodic(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("notes-periodic")
    }

    fun edited(context: Context, lurg: Boolean) {
        val request = OneTimeWorkRequestBuilder<NotesWorker>().setConstraints(connected)
        if (lurg) {
            if (Build.VERSION.SDK_INT >= 31) request.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        } else {
            request.setInitialDelay(3, TimeUnit.SECONDS)
        }
        // Let an upload already sent to the server finish recording its revision.
        val policy = if (lurg) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
        WorkManager.getInstance(context).enqueueUniqueWork("notes-edit", policy, request.build())
    }

    fun revoke(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork("notes-logout", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<RevokeWorker>().setConstraints(connected).build())
    }
}

class NotesWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        if (NotesRepository.get(applicationContext).synchronize()) Result.success() else Result.retry()
}

class RevokeWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        NotesRepository.get(applicationContext).revokePending()
        Result.success()
    } catch (_: java.io.IOException) {
        Result.retry()
    } catch (error: HttpException) {
        if (error.code() == 429 || error.code() >= 500) Result.retry() else Result.failure()
    }
}
