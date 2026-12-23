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
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A backup is one ZIP: the database plus every photo file. */
object Backup {
    private const val PHOTOS = "photos/"
    private fun prefs(context: Context) = context.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private fun ready(context: Context) = File(context.filesDir, "restore-ready")

    // Kept outside the screen, so leaving it neither hides the result nor allows a second run.
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var steps by mutableStateOf(emptyList<BackupStep>())

    fun lastDay(context: Context): Long? = prefs(context).getLong("day", -1).takeIf { it >= 0 }
    fun isDue(context: Context) = lastDay(context).let { it == null || LocalDate.now().toEpochDay() - it >= 30 }

    /** Goes up when something about backups changed, so the screen reads it again. */
    var changes by mutableIntStateOf(0)
    private val lock = Mutex()

    /** Runs one backup at a time, with an empty folder for its temporary files. */
    suspend fun <T> exclusive(app: TrackApp, block: suspend CoroutineScope.(work: File) -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            val work = File(app.cacheDir, "backup").apply { deleteRecursively(); mkdirs() }
            try { block(work) } finally { work.deleteRecursively() }
        }
    }

    fun markDone(context: Context) = prefs(context).edit { putLong("day", LocalDate.now().toEpochDay()) }

    fun copyDb(app: TrackApp, work: File): File {
        app.db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
            it.moveToFirst()
            if (it.getInt(0) != 0) throw IOException("The app is still saving. Try again.")
        }
        // The open transaction blocks writers, so the file cannot change while it is copied.
        val copy = File(work, DB_NAME)
        app.db.runInTransaction {
            if (File(app.getDatabasePath(DB_NAME).path + "-wal").length() > 0) throw IOException("The app is still saving. Try again.")
            app.getDatabasePath(DB_NAME).copyTo(copy, overwrite = true)
        }
        return copy
    }

    /** Changes whenever anything in the journeys does. Photo files never change, and the database names each one. */
    suspend fun fingerprint(app: TrackApp): String = exclusive(app) { work ->
        MessageDigest.getInstance("SHA-256").digest(copyDb(app, work).readBytes()).joinToString("") { "%02x".format(it) }
    }

    fun write(out: OutputStream, db: File, photos: List<File>, moved: (Int) -> Unit = {}) = ZipOutputStream(out.buffered()).use { zip ->
        zip.setLevel(0) // photos are already compressed
        fun add(name: String, file: File) {
            // The exact time tells a restore from several files which database is the newest.
            zip.putNextEntry(ZipEntry(name).setLastModifiedTime(FileTime.fromMillis(System.currentTimeMillis())))
            file.inputStream().use { it.pour(zip, moved) }
            zip.closeEntry()
        }
        add(DB_NAME, db)
        photos.forEach { add(PHOTOS + it.name, it) }
    }

    /** Writes the ZIP, reads it back to prove it is whole, and returns the photo count. */
    suspend fun export(app: TrackApp, uri: Uri, show: (Int, String) -> Unit): Int = exclusive(app) { work ->
        try {
            val resolver = app.contentResolver
            val db = copyDb(app, work)
            // Listed after the database, so a photo taken during the backup can only be extra, never missing.
            val photos = File(app.filesDir, "photos").listFiles().orEmpty().toList()
            var line = "Saving ${counted(photos.size, "photo")} and all records"
            val meter = Meter(2 * (db.length() + photos.sumOf { it.length() })) { show(it, line) } // written once, read back once
            write(resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write there"), db, photos, meter::add)
            line = "Checking the file"
            val found = ZipInputStream((resolver.openInputStream(uri) ?: throw IOException("Cannot read the file back")).buffered()).use { zip ->
                generateSequence { zip.nextEntry }.onEach { zip.pour(null, meter::add) }.count() // reading checks each CRC
            }
            if (found != photos.size + 1) throw IOException("The backup file is incomplete")
            markDone(app)
            photos.size
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
            throw e
        }
    }

    /**
     * Unpacks and checks a backup beside the live data, which stays untouched until [applyPending].
     * Several files from Telegram count as one backup: all their photos, and the newest database.
     */
    suspend fun stage(app: TrackApp, uris: List<Uri>, allowMissing: Boolean = false) = withContext(Dispatchers.IO) {
        val work = File(app.filesDir, "restore-work").apply { deleteRecursively(); mkdirs() }
        try {
            val photoDir = File(work, "photos").apply { mkdirs() }
            var newest = Long.MIN_VALUE
            for (uri in uris) ZipInputStream((app.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open that file")).buffered()).use { zip ->
                for (entry in generateSequence { zip.nextEntry }) {
                    val target = backupTarget(entry.name, work, photoDir) ?: continue
                    if (entry.name == DB_NAME) {
                        val time = entry.lastModifiedTime?.toMillis() ?: 0
                        if (time < newest) continue
                        newest = time
                    }
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
            val db = File(work, DB_NAME)
            if (!db.exists()) throw IOException("That file is not a Bani backup")
            SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READWRITE).use { check ->
                if (check.version > DB_VERSION) throw IOException("That backup is from a newer version of Bani. Update the app first.")
                if (!check.isDatabaseIntegrityOk) throw IOException("That backup is damaged")
                val names = photoNames(check)
                val missing = names.count { !File(photoDir, it).exists() }
                if (missing > 0 && !allowMissing) throw MissingPhotos(missing)
                photoDir.listFiles().orEmpty().forEach { if (it.name !in names) it.delete() } // deleted in the app since an older file was made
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

class MissingPhotos(val count: Int) : IOException("${counted(count, "photo")} missing from that backup")

fun counted(count: Int, what: String) = if (count == 1) "1 $what" else "$count ${what}s"

fun photoNames(db: SQLiteDatabase): Set<String> =
    db.rawQuery("SELECT fileName FROM Photo", null).use { rows -> buildSet { while (rows.moveToNext()) add(rows.getString(0)) } }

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
    var restoring by remember { mutableStateOf<List<Uri>?>(null) }
    var missing by remember { mutableStateOf<Pair<List<Uri>, Int>?>(null) }

    fun run(label: String?, work: suspend () -> String?) {
        if (Backup.busy) return
        if (label != null) Backup.steps = emptyList()
        Backup.busy = true
        Backup.message = label
        app.scope.launch {
            Backup.message = try { work() } catch (e: Exception) { "Failed: ${e.message}" }
            Backup.busy = false
        }
    }
    fun backUp(steps: List<BackupStep>, work: suspend (List<BackupStep>) -> Unit) {
        if (Backup.busy) return
        Backup.steps = steps
        run(null) { work(steps); null }
    }
    val create = rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri ->
        if (uri != null) backUp(listOf(BackupStep("ZIP file"))) { it.single().follow { show -> "Saved and checked: ${counted(Backup.export(app, uri, show), "photo")} and all records." } }
    }
    val open = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) restoring = it }

    fun restore(files: List<Uri>, allowMissing: Boolean) = run("Restoring. Keep the app open.") {
        try {
            Backup.stage(app, files, allowMissing)
            Backup.restart(app)
            null
        } catch (e: MissingPhotos) {
            missing = files to e.count
            "Nothing was changed."
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Backup and restore") }, navigationIcon = { BackButton(onBack) }) },
        // Always in view, whichever part of the page started the work.
        bottomBar = {
            if (Backup.steps.isNotEmpty()) BackupProgress(Backup.steps) { Backup.steps = emptyList() }
            else Backup.message?.let {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
                    Text(it, Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
                }
            }
        },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            Text("Your photos exist only on this phone. Uninstalling the app erases them, so keep a copy somewhere else.")
            Text(
                Backup.lastDay(context)?.let { "Last backup: ${dayText(it)}" } ?: "No backup yet",
                style = MaterialTheme.typography.titleLarge,
            )
            val folder = AutoBackup.isOn(context, Copy.FOLDER)
            val telegram = AutoBackup.isOn(context, Copy.TELEGRAM)
            GameButton("Back up now", {
                if (!folder && !telegram) create.launch("bani-${LocalDate.now()}.zip")
                else backUp(Copy.entries.filter { AutoBackup.isOn(context, it) }.map { BackupStep(it.label) }) { AutoBackup.runAll(app, it) }
            }, Modifier.fillMaxWidth(), enabled = !Backup.busy)
            Text(
                when {
                    folder && telegram -> "Saves to your folder and sends to Telegram."
                    folder -> "Saves to your folder."
                    telegram -> "Sends to Telegram."
                    else -> "Choose where to save one ZIP file with every journey."
                } + " Backups are not encrypted: anyone who opens one can see your photos.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton({ open.launch(arrayOf("application/zip", "application/octet-stream")) }, enabled = !Backup.busy) { Text("Restore a backup") }
            Text("For a Telegram copy, download every file from the chat first, then select them all together.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            key(Backup.changes) { AutoPanel(); TelegramPanel(::run) {
                backUp(listOf(BackupStep(Copy.TELEGRAM.label))) { steps -> Telegram.forgetFiles(app); AutoBackup.runAll(app, steps) }
            } }
            Spacer(Modifier.height(24.dp))
        }
    }
    restoring?.let { files ->
        AlertDialog(
            onDismissRequest = { restoring = null },
            title = { Text("Replace everything?") },
            text = { Text("All journeys and photos now in the app are erased and replaced by this backup. The app then restarts.") },
            confirmButton = {
                TextButton({
                    restoring = null
                    restore(files, allowMissing = false)
                }) { Text("Replace", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ restoring = null }) { Text("Cancel") } },
        )
    }
    missing?.let { (files, count) ->
        AlertDialog(
            onDismissRequest = { missing = null },
            title = { Text("${counted(count, "photo")} missing") },
            text = { Text("The files you selected do not hold every photo. If this is a Telegram copy, cancel and select all its files, including the oldest. If a file is lost, you can restore the rest: those photos will show as empty.") },
            confirmButton = { TextButton({ missing = null; restore(files, allowMissing = true) }) { Text("Restore the rest", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ missing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AutoPanel() = Panel {
    val context = LocalContext.current
    val folder = AutoBackup.folder(context)
    val pick = rememberLauncherForActivityResult(OpenDocumentTree()) { if (it != null) AutoBackup.setFolder(context, it) }
    Text("Automatic backup", style = MaterialTheme.typography.titleLarge)
    Text("Runs by itself while the phone is charging. Choose how often:")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(7, 15, 30).forEach { days -> FilterChip(AutoBackup.every(context) == days, { AutoBackup.setEvery(context, days) }, { Text("$days days") }) }
    }
    if (folder == null) {
        Text("Pick a folder such as Documents/Bani. The last 2 backups are kept there, even if you uninstall Bani.")
        Button({ pick.launch(null) }) { Text("Choose folder") }
    } else {
        Text("Folder: ${folder.lastPathSegment.orEmpty().substringAfter(':').ifEmpty { "main storage" }}")
        CopyStatus(Copy.FOLDER)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ pick.launch(null) }, enabled = !Backup.busy) { Text("Change folder") }
            TextButton({ AutoBackup.setFolder(context, null) }, enabled = !Backup.busy) { Text("Turn off") }
        }
    }
}

@Composable
private fun CopyStatus(copy: Copy) {
    val context = LocalContext.current
    Text(AutoBackup.lastDay(context, copy)?.let { "Up to date on ${dayText(it)}" } ?: "No copy yet", style = MaterialTheme.typography.titleMedium)
    AutoBackup.problem(context, copy)?.let { Text("Last try failed: $it", color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun TelegramPanel(run: (String, suspend () -> String?) -> Unit, onSendAll: () -> Unit) = Panel {
    val context = LocalContext.current
    val app = context.app
    val title = Telegram.chatTitle(context)
    var token by remember { mutableStateOf("") }
    var chats by remember { mutableStateOf(emptyList<Telegram.Chat>()) }
    Text("Telegram copy", style = MaterialTheme.typography.titleLarge)
    if (title == null) {
        Text("Sends new photos and all your records to your own Telegram group, on Wi-Fi while charging. The files are not encrypted: everyone in that chat, and Telegram, can open them.")
        Text("1. In Telegram, open @BotFather, send /newbot and copy the token.\n2. Add your bot to a group with only you in it.\n3. In that group, send /start@ followed by the bot's username.\n4. Paste the token here.")
        OutlinedTextField(
            token, { token = it.trim(); chats = emptyList() }, Modifier.fillMaxWidth(), label = { Text("Bot token") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Button({
            run("Looking for your group. This can take half a minute.") {
                chats = Telegram.chats(token)
                if (chats.isEmpty()) "The bot works, but no group was found. Send /start@ and the bot's username in the group, then try again." else null
            }
        }, enabled = token.isNotEmpty() && !Backup.busy) { Text("Find my group") }
        if (chats.isNotEmpty()) Text("Send backups to:", style = MaterialTheme.typography.titleMedium)
        chats.forEach { chat ->
            OutlinedButton({
                run("Connecting.") {
                    Telegram.connect(app, token, chat)
                    AutoBackup.reset(app, Copy.TELEGRAM)
                    "Connected to ${chat.title}. The first copy is sent when the phone next charges on Wi-Fi."
                }
            }, enabled = !Backup.busy) { Text(if (chat.isGroup) chat.title else "${chat.title} (direct chat)") }
        }
    } else {
        Text("Sending to: $title")
        CopyStatus(Copy.TELEGRAM)
        Text("Each file holds different photos, so keep them all in the chat. If one was deleted, the next backup sends its photos again.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onSendAll, enabled = !Backup.busy) { Text("Send everything again") }
        TextButton({ run("Disconnecting.") { Telegram.disconnect(app); AutoBackup.reset(app, Copy.TELEGRAM); "Disconnected. Files already in the chat stay there." } }, enabled = !Backup.busy) { Text("Disconnect") }
    }
}
