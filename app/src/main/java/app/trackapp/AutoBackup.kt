package app.trackapp

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.IOException
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val KEEP = 2
private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

/** Time until a copy last made on [last] is due again after [every] days. None if it was never made. */
fun backupWait(last: Long?, every: Int, now: LocalDateTime): Long =
    if (last == null) 0 else Duration.between(now, LocalDate.ofEpochDay(last + every).atStartOfDay()).toMillis().coerceAtLeast(0)

enum class Copy(val job: Int, val label: String) { FOLDER(1, "Folder"), TELEGRAM(2, "Telegram") }

/** Backups that run by themselves, as one system job each. Nothing of Bani runs or waits in between. */
object AutoBackup {
    private val lock = Mutex()
    private fun prefs(context: Context) = context.getSharedPreferences("auto", Context.MODE_PRIVATE)

    fun every(context: Context) = prefs(context).getInt("every", 15)
    fun setEvery(context: Context, days: Int) = changed(context) { putInt("every", days) }

    fun folder(context: Context): Uri? = prefs(context).getString("folder", null)?.toUri()
    fun setFolder(context: Context, uri: Uri?) {
        val old = folder(context)
        if (uri != null) context.contentResolver.takePersistableUriPermission(uri, ACCESS)
        if (old != null && old != uri) runCatching { context.contentResolver.releasePersistableUriPermission(old, ACCESS) }
        // Backups in the old folder are left alone from now on.
        changed(context) { putString("folder", uri?.toString()); if (old != uri) { remove("files"); remove("partial"); forget(Copy.FOLDER) } }
    }

    fun isOn(context: Context, copy: Copy) = if (copy == Copy.FOLDER) folder(context) != null else Telegram.chatTitle(context) != null
    fun lastDay(context: Context, copy: Copy) = prefs(context).getLong("day-$copy", -1).takeIf { it >= 0 }
    fun problem(context: Context, copy: Copy) = prefs(context).getString("problem-$copy", null)
    fun reset(context: Context, copy: Copy) = changed(context) { forget(copy) }

    private fun SharedPreferences.Editor.forget(copy: Copy) { remove("day-$copy"); remove("problem-$copy"); remove("warned-$copy"); remove("print-$copy") }
    private fun changed(context: Context, edit: SharedPreferences.Editor.() -> Unit) {
        prefs(context).edit(action = edit)
        Copy.entries.forEach { plan(context, it) }
        Backup.changes++
    }

    /** Sets the next run. With [onlyIfGone], a job that is already set or running is left as it is. */
    fun plan(context: Context, copy: Copy, onlyIfGone: Boolean = false) {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!isOn(context, copy)) return jobs.cancel(copy.job)
        if (onlyIfGone && jobs.getPendingJob(copy.job) != null) return
        jobs.schedule(
            JobInfo.Builder(copy.job, ComponentName(context, BackupJob::class.java))
                .setMinimumLatency(backupWait(lastDay(context, copy), every(context), LocalDateTime.now()))
                .setRequiresCharging(true).setPersisted(true)
                .setBackoffCriteria(3_600_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .apply { if (copy == Copy.TELEGRAM) setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED) }
                .build()
        )
    }

    /** Makes one copy, unless nothing changed since the last one, and remembers how it went. Returns what was done. */
    suspend fun run(app: TrackApp, copy: Copy, show: (Int, String) -> Unit = { _, _ -> }): String = lock.withLock {
        try {
            val print = Backup.fingerprint(app) // taken first: a change during the copy then counts as new next time
            val kept = if (copy == Copy.FOLDER) lastFileExists(app) else Telegram.filesExist(app, show)
            val done = when {
                kept && print == prefs(app).getString("print-$copy", null) -> "Nothing new since the last copy."
                copy == Copy.FOLDER -> "Saved and checked: ${counted(saveToFolder(app, show), "photo")} and all records."
                else -> Telegram.send(app, show)
            }
            val today = LocalDate.now().toEpochDay()
            prefs(app).edit { forget(copy); putLong("day-$copy", today); putString("print-$copy", print) }
            Backup.markDone(app)
            Reminders.dismissBackup(app, copy)
            done
        } catch (e: CancellationException) {
            throw e // stopped by the system, which starts it again
        } catch (e: Exception) {
            prefs(app).edit { putString("problem-$copy", e.message ?: "Something went wrong.") }
            throw e
        } finally {
            Backup.changes++
        }
    }

    /** Makes every copy that is set up, one [steps] entry each. */
    suspend fun runAll(app: TrackApp, steps: List<BackupStep>) = steps.forEach { step ->
        val copy = Copy.entries.first { it.label == step.name }
        step.follow { show -> run(app, copy, show).also { plan(app, copy) } }
    }

    private suspend fun lastFileExists(app: TrackApp) = withContext(Dispatchers.IO) {
        savedFiles(app).lastOrNull()?.let { exists(app, it) } == true
    }
    private fun savedFiles(app: TrackApp) = prefs(app).getString("files", null).orEmpty().lines().filter { it.isNotEmpty() }
    private fun exists(app: TrackApp, file: String) =
        runCatching { app.contentResolver.openFileDescriptor(file.toUri(), "r")?.use { it.statSize > 0 } }.getOrNull() == true

    /** Tells the user once per missed copy: at once if only they can fix it, otherwise after three days of trying. */
    fun warn(context: Context, copy: Copy, needsUser: Boolean) {
        val last = lastDay(context, copy) ?: -1
        val late = last >= 0 && LocalDate.now().toEpochDay() - last >= every(context) + 3
        if (!needsUser && !late || prefs(context).getLong("warned-$copy", -2) == last) return
        prefs(context).edit { putLong("warned-$copy", last) }
        Reminders.notifyBackup(context, copy, problem(context, copy).orEmpty())
    }

    private suspend fun saveToFolder(app: TrackApp, show: (Int, String) -> Unit): Int = withContext(Dispatchers.IO) {
        val prefs = prefs(app)
        val resolver = app.contentResolver
        val tree = folder(app) ?: throw NeedsUser("No backup folder is set.")
        fun delete(file: String) = runCatching { DocumentsContract.deleteDocument(resolver, file.toUri()) }
        prefs.getString("partial", null)?.let(::delete) // cut off when the phone stopped the last run
        val file = try {
            DocumentsContract.createDocument(
                resolver, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
                "application/zip", "bani-auto-${LocalDate.now()}.zip",
            )
        } catch (e: Exception) { null } ?: throw NeedsUser("Cannot write to the backup folder. Choose it again.")
        prefs.edit(commit = true) { putString("partial", "$file") }
        val count = Backup.export(app, file, show) // reads the file back, and deletes it if it is not whole
        // Only files made here are ever deleted, and only after the new one is proven good.
        // One deleted by hand no longer counts, and its name may since belong to the new file.
        val files = savedFiles(app).filter { it != "$file" && exists(app, it) } + "$file"
        files.dropLast(KEEP).forEach(::delete)
        prefs.edit(commit = true) { remove("partial"); putString("files", files.takeLast(KEEP).joinToString("\n")) }
        count
    }
}

/** Started by the system when a copy is due and the phone is charging. */
class BackupJob : JobService() {
    private val running = HashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val copy = Copy.entries.find { it.job == params.jobId } ?: return false
        running[params.jobId] = app.scope.launch {
            try {
                AutoBackup.run(app, copy)
                jobFinished(params, false)
                AutoBackup.plan(app, copy)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A problem only the user can fix is tried again when the app next starts, not every few hours.
                AutoBackup.warn(app, copy, e is NeedsUser)
                jobFinished(params, e !is NeedsUser)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }
}
