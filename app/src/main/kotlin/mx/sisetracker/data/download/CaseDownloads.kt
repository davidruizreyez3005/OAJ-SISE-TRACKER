package mx.sisetracker.data.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import mx.sisetracker.R
import mx.sisetracker.SiseApp
import mx.sisetracker.data.check.canPostNotifications
import mx.sisetracker.data.check.postNotification

/** Where a case's download is, for its screen. */
sealed interface DownloadState {
    data object Idle : DownloadState

    /** Waiting for a connection or for its turn. */
    data object Queued : DownloadState

    data class Running(val progress: DownloadProgress) : DownloadState

    data class Finished(val files: SavedFiles, val missing: Int) : DownloadState

    data object Failed : DownloadState
}

/** The files as the user can open them, the case's PDF first. [folder] is where in Downloads, if they went there. */
data class SavedFiles(val uris: List<String>, val folder: String?)

/** Starts and follows case downloads. */
interface CaseDownloads {
    fun observe(neun: String): Flow<DownloadState>

    fun start(neun: String)

    fun cancel(neun: String)
}

/** One WorkManager job per case, so a download goes on when the user leaves the screen or the app. */
class WorkManagerCaseDownloads(private val workManager: () -> WorkManager) : CaseDownloads {
    override fun observe(neun: String): Flow<DownloadState> =
        workManager().getWorkInfosForUniqueWorkFlow(workName(neun)).map { infos -> infos.lastOrNull()?.toState() ?: DownloadState.Idle }

    override fun start(neun: String) {
        val request = OneTimeWorkRequestBuilder<CaseDownloadWorker>()
            .setInputData(workDataOf(CaseDownloadWorker.KEY_NEUN to neun))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        workManager().enqueueUniqueWork(workName(neun), ExistingWorkPolicy.KEEP, request)
    }

    override fun cancel(neun: String) {
        workManager().cancelUniqueWork(workName(neun))
    }

    private fun WorkInfo.toState(): DownloadState = when (state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadState.Queued
        WorkInfo.State.RUNNING -> DownloadState.Running(
            DownloadProgress(
                progress.getInt(CaseDownloadWorker.KEY_DONE, 0),
                progress.getInt(CaseDownloadWorker.KEY_TOTAL, 1),
            ),
        )
        WorkInfo.State.SUCCEEDED -> DownloadState.Finished(
            SavedFiles(
                outputData.getStringArray(CaseDownloadWorker.KEY_URIS)?.toList().orEmpty(),
                outputData.getString(CaseDownloadWorker.KEY_FOLDER),
            ),
            outputData.getInt(CaseDownloadWorker.KEY_MISSING, 0),
        )
        WorkInfo.State.FAILED -> DownloadState.Failed
        WorkInfo.State.CANCELLED -> DownloadState.Idle
    }

    companion object {
        fun workName(neun: String) = "case_download_$neun"
    }
}

class CaseDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val neun = inputData.getString(KEY_NEUN) ?: return Result.failure()
        val container = (applicationContext as SiseApp).container
        val outcome = container.caseDownloader.download(neun, resumed = runAttemptCount > 0) { (done, total) ->
            setProgress(workDataOf(KEY_DONE to done, KEY_TOTAL to total))
        }
        return when (outcome) {
            DownloadOutcome.NotSaved -> Result.failure()
            DownloadOutcome.OutOfTime -> Result.retry()
            is DownloadOutcome.Ready -> {
                val saved = save(outcome) ?: return Result.failure()
                notifyReady(applicationContext, outcome, saved)
                val output: Data = workDataOf(
                    KEY_URIS to saved.uris.toTypedArray(),
                    KEY_FOLDER to saved.folder,
                    KEY_MISSING to outcome.missing,
                )
                Result.success(output)
            }
        }
    }

    /**
     * Android 10+: into their own folder in Downloads. Before, there's no
     * permission-free way in: they stay in the app's cache, to share or open.
     */
    private suspend fun save(outcome: DownloadOutcome.Ready): SavedFiles? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val authority = "${applicationContext.packageName}.files"
            return SavedFiles(outcome.files.map { FileProvider.getUriForFile(applicationContext, authority, it.file).toString() }, folder = null)
        }
        val saver = (applicationContext as SiseApp).container.downloadsSaver
        val folder = caseFolder(outcome.case.expediente, outcome.case.neun)
        val uris = outcome.files.map { saver.saveToDownloads(it.file, it.mimeType, folder) ?: return null }
        outcome.files.first().file.parentFile?.deleteRecursively()
        return SavedFiles(uris.map(Uri::toString), folder)
    }

    companion object {
        const val KEY_NEUN = "neun"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_URIS = "uris"
        const val KEY_FOLDER = "folder"
        const val KEY_MISSING = "missing"
    }
}

/** Where in Downloads a case's files go. */
fun caseFolder(expediente: String, neun: String): String = "$FOLDER/${expediente.replace('/', '-')} NEUN $neun"

internal const val FOLDER = "Acuerdario"

/** Opens the first file (the case's PDF, unless [mimeType] says otherwise), or shares every file when they couldn't go to Downloads. */
fun SavedFiles.openIntent(context: Context, mimeType: String = DocumentType.PDF.mimeType): Intent {
    val all = ArrayList(uris.map(String::toUri))
    if (folder != null) {
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(all.first(), mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val send = Intent(Intent.ACTION_SEND_MULTIPLE)
        .setType("application/*")
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, all)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, all.first()).apply { all.drop(1).forEach { addItem(ClipData.Item(it)) } }
    return Intent.createChooser(send, context.getString(R.string.download_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** "1183/2025 descargado": the expediente only (hard rule 6). Opens the PDF. */
private fun notifyReady(context: Context, outcome: DownloadOutcome.Ready, saved: SavedFiles) {
    if (!context.canPostNotifications()) return
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL_ID, context.getString(R.string.download_channel), NotificationManager.IMPORTANCE_LOW).apply {
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        },
    )
    val id = "download|${outcome.case.neun}".hashCode()
    val open = PendingIntent.getActivity(
        context,
        id,
        saved.openIntent(context),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val text = if (outcome.missing == 0) {
        context.getString(R.string.download_open)
    } else {
        context.resources.getQuantityString(R.plurals.download_missing, outcome.missing, outcome.missing)
    }
    val notification = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.download_ready_title, outcome.case.expediente))
        .setContentText(text)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setContentIntent(open)
        .setAutoCancel(true)
        .build()
    context.postNotification(id, notification)
}

private const val CHANNEL_ID = "descargas"
