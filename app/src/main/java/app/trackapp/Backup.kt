package app.trackapp

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A backup is one ZIP: the database plus every photo file. */
object Backup {
    private const val PHOTOS = "photos/"
    private fun prefs(context: Context) = context.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private fun ready(context: Context) = File(context.filesDir, "restore-ready")

    // Kept outside the screen, so leaving it neither hides the result nor allows a second run.
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)

    fun lastDay(context: Context): Long? = prefs(context).getLong("day", -1).takeIf { it >= 0 }
    fun isDue(context: Context) = lastDay(context).let { it == null || LocalDate.now().toEpochDay() - it >= 30 }

    /** Writes the ZIP, reads it back to prove it is whole, and returns the photo count. */
    suspend fun export(app: TrackApp, uri: Uri): Int = withContext(Dispatchers.IO) {
        try {
            var photos = emptyList<File>()
            val resolver = app.contentResolver
            ZipOutputStream((resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write there")).buffered()).use { zip ->
                zip.setLevel(0) // photos are already compressed
                fun add(name: String, file: File) {
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                app.db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
                    it.moveToFirst()
                    if (it.getInt(0) != 0) throw IOException("The app is still saving. Try again.")
                }
                // The open transaction blocks writers, so the file cannot change while it is copied.
                app.db.runInTransaction {
                    if (File(app.getDatabasePath(DB_NAME).path + "-wal").length() > 0) throw IOException("The app is still saving. Try again.")
                    add(DB_NAME, app.getDatabasePath(DB_NAME))
                }
                // Listed after the database, so a photo taken during the backup can only be extra, never missing.
                photos = File(app.filesDir, "photos").listFiles().orEmpty().toList()
                photos.forEach { add(PHOTOS + it.name, it) }
            }
            val found = ZipInputStream((resolver.openInputStream(uri) ?: throw IOException("Cannot read the file back")).buffered()).use { zip ->
                val sink = ByteArray(65536)
                generateSequence { zip.nextEntry }.onEach { while (zip.read(sink) >= 0) Unit }.count() // reading checks each CRC
            }
            if (found != photos.size + 1) throw IOException("The backup file is incomplete")
            prefs(app).edit { putLong("day", LocalDate.now().toEpochDay()) }
            photos.size
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
            throw e
        }
    }

    /** Unpacks and checks a backup beside the live data, which stays untouched until [applyPending]. */
    suspend fun stage(app: TrackApp, uri: Uri) = withContext(Dispatchers.IO) {
        val work = File(app.filesDir, "restore-work").apply { deleteRecursively(); mkdirs() }
        try {
            val photoDir = File(work, "photos").apply { mkdirs() }
            ZipInputStream((app.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open that file")).buffered()).use { zip ->
                for (entry in generateSequence { zip.nextEntry }) backupTarget(entry.name, work, photoDir)?.let { target ->
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
            val db = File(work, DB_NAME)
            if (!db.exists()) throw IOException("That file is not a Bani backup")
            SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READWRITE).use { check ->
                if (check.version > DB_VERSION) throw IOException("That backup is from a newer version of Bani. Update the app first.")
                if (!check.isDatabaseIntegrityOk) throw IOException("That backup is damaged")
                check.rawQuery("SELECT fileName FROM Photo", null).use {
                    while (it.moveToNext()) if (!File(photoDir, it.getString(0)).exists()) throw IOException("That backup is missing photos")
                }
            }
            ready(app).deleteRecursively()
            if (!work.renameTo(ready(app))) throw IOException("Could not prepare the restore")
        } catch (e: Exception) {
            work.deleteRecursively()
            // A cut-off ZIP or broken database reports in technical terms, so say what it means.
            if (e is EOFException || e is ZipException || e is SQLiteException) throw IOException("That backup is damaged or incomplete", e)
            throw e
        }
    }

    /** Swaps staged data in at start-up. Each step can be repeated, so a crash halfway is finished next time. */
    fun applyPending(context: Context) {
        val ready = ready(context)
        if (!ready.exists()) return
        val newPhotos = File(ready, "photos")
        if (newPhotos.exists()) {
            val photos = File(context.filesDir, "photos")
            photos.deleteRecursively()
            check(newPhotos.renameTo(photos)) { "Could not restore photos" }
        }
        val newDb = File(ready, DB_NAME)
        if (newDb.exists()) {
            val db = context.getDatabasePath(DB_NAME).apply { parentFile?.mkdirs() }
            listOf("-wal", "-shm", "-journal").forEach { File(db.path + it).delete() }
            check(newDb.renameTo(db)) { "Could not restore the journal" } // rename replaces the old file in one step
        }
        ready.deleteRecursively()
    }

    fun restart(context: Context) {
        // Their buttons would act on the replaced data.
        context.getSystemService(NotificationManager::class.java).cancelAll()
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        context.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }
}

/** Where a ZIP entry may be written. Anything unexpected, including path tricks like "../", is skipped. */
fun backupTarget(name: String, work: File, photoDir: File): File? = when {
    name == DB_NAME -> File(work, DB_NAME)
    Regex("photos/[A-Za-z0-9-]+\\.[A-Za-z0-9]+").matches(name) -> File(photoDir, name.removePrefix("photos/"))
    else -> null
}

@Composable
fun BackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    var restoring by remember { mutableStateOf<Uri?>(null) }

    fun run(label: String, work: suspend () -> String?) {
        if (Backup.busy) return
        Backup.busy = true
        Backup.message = label
        app.scope.launch {
            Backup.message = try { work() } catch (e: Exception) { "Failed: ${e.message}" }
            Backup.busy = false
        }
    }
    val create = rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri ->
        if (uri != null) run("Backing up. Keep the app open.") { "Backed up and checked: ${Backup.export(app, uri)} photos." }
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) { restoring = it }

    Scaffold(topBar = { TopAppBar(title = { Text("Backup and restore") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            Text("Your photos exist only on this phone. Uninstalling the app erases them, so keep a copy somewhere else.")
            Text(
                Backup.lastDay(context)?.let { "Last backup: ${dayText(it)}" } ?: "No backup yet",
                style = MaterialTheme.typography.titleLarge,
            )
            GameButton("Back up now", { create.launch("bani-${LocalDate.now()}.zip") }, Modifier.fillMaxWidth(), enabled = !Backup.busy)
            Text(
                "Choose where to save one ZIP file with every journey. It is not encrypted: anyone who opens it can see your photos.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton({ open.launch(arrayOf("application/zip", "application/octet-stream")) }, enabled = !Backup.busy) { Text("Restore a backup") }
            Backup.message?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        }
    }
    restoring?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoring = null },
            title = { Text("Replace everything?") },
            text = { Text("All journeys and photos now in the app are erased and replaced by this backup. The app then restarts.") },
            confirmButton = {
                TextButton({
                    restoring = null
                    run("Restoring. Keep the app open.") { Backup.stage(app, uri); Backup.restart(app); null }
                }) { Text("Replace", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ restoring = null }) { Text("Cancel") } },
        )
    }
}
