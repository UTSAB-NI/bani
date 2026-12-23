package app.trackapp

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val HOST = "https://api.telegram.org"
private const val PART = 45_000_000L // a bot may send files up to 50 MB

/** A failure that trying again will not fix: the user has to do something. */
class NeedsUser(message: String) : IOException(message)

/** Groups items in order so that each group stays within [limit]. Always at least one group, which may be empty. */
fun <T> groupsUpTo(limit: Long, items: List<T>, size: (T) -> Long): List<List<T>> {
    val groups = mutableListOf(mutableListOf<T>())
    var used = 0L
    for (item in items) {
        if (used + size(item) > limit && groups.last().isNotEmpty()) { groups += mutableListOf<T>(); used = 0 }
        groups.last() += item
        used += size(item)
    }
    return groups
}

private fun megabytes(bytes: Long) = numberText(Math.round(bytes / 100_000.0) / 10.0)

/** Whether Telegram's refusal to edit a message means that the message is gone. */
fun isDeleted(refusal: String) = listOf("message to edit not found", "message_id_invalid").any { refusal.contains(it, ignoreCase = true) }

/** Sends backups to one chat through the user's own bot. The token stays in this phone's settings, never in a backup. */
object Telegram {
    class Chat(val id: Long, val title: String, val isGroup: Boolean)

    private fun prefs(context: Context) = context.getSharedPreferences("telegram", Context.MODE_PRIVATE)
    private fun chat(context: Context) = prefs(context).getLong("chat", 0)
    fun chatTitle(context: Context): String? = prefs(context).getString("title", null)

    /** Chats where the bot was added or written to in the last day: groups first, then the newest. */
    suspend fun chats(token: String): List<Chat> = withContext(Dispatchers.IO) {
        if (!Regex("\\d+:[A-Za-z0-9_-]+").matches(token)) throw NeedsUser("That is not a bot token. Copy the whole line from BotFather.")
        val updates = call(token, "getUpdates").also(::check).getJSONArray("result")
        (updates.length() - 1 downTo 0).mapNotNull { i ->
            val update = updates.getJSONObject(i)
            val chat = (update.optJSONObject("message") ?: update.optJSONObject("my_chat_member"))?.optJSONObject("chat") ?: return@mapNotNull null
            Chat(chat.getLong("id"), chat.optString("title").ifEmpty { chat.optString("first_name", "Direct chat") }, chat.optString("type") != "private")
        }.distinctBy { it.id }.sortedByDescending { it.isGroup }
    }

    // Both wait for a running upload, which would otherwise mark photos as sent to the wrong chat.
    suspend fun connect(app: TrackApp, token: String, chat: Chat) = Backup.exclusive(app) {
        prefs(app).edit { clear(); putString("token", token); putLong("chat", chat.id); putString("title", chat.title) }
    }
    suspend fun disconnect(app: TrackApp) = Backup.exclusive(app) { prefs(app).edit { clear() } }

    /** Sends the database and every photo not sent before, and says what was sent. */
    suspend fun send(app: TrackApp, show: (Int, String) -> Unit): String = Backup.exclusive(app) { work ->
        val db = Backup.copyDb(app, work)
        val sent = sentFiles(app).flatMap { it.photos }.toSet()
        val dir = File(app.filesDir, "photos")
        // From the database, not the folder: a photo still being imported is in the folder but not whole yet.
        val names = SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READWRITE).use { photoNames(it) }
        val room = PART - db.length()
        val (fits, tooBig) = (names - sent).map { File(dir, it) }.filter { it.exists() }.partition { it.length() <= room }
        val parts = groupsUpTo(room, fits) { it.length() }
        val day = LocalDate.now()
        val total = fits.sumOf { it.length() } + parts.size * db.length()
        var before = 0L
        parts.forEachIndexed { i, photos ->
            val zip = File(work, "bani-$day-${i + 1}of${parts.size}.zip")
            zip.outputStream().use { Backup.write(it, db, photos) }
            ensureActive()
            val holds = if (photos.isEmpty()) "all records, no new photos" else "all records and ${counted(photos.size, "photo")}"
            val caption = "Bani backup $day, file ${i + 1} of ${parts.size}: $holds. Keep every file: each holds different photos."
            val answer = request(app, "sendDocument", mapOf("caption" to caption, "disable_notification" to "true"), zip) { bytes ->
                show(((before + bytes) * 100 / total.coerceAtLeast(1)).coerceIn(0, 99).toInt(), "Sending file ${i + 1} of ${parts.size}, ${megabytes(before + bytes)} of ${megabytes(total)} MB")
            }
            before += zip.length()
            check(answer)
            // At once, so a stopped run goes on from here.
            save(app, sentFiles(app) + Sent(chat(app), answer.getJSONObject("result").getLong("message_id"), caption, photos.map { it.name }))
            zip.delete()
        }
        (if (fits.isEmpty()) "Sent all records. There were no new photos." else "Sent all records and ${counted(fits.size, "photo")}.") +
            if (tooBig.isEmpty()) "" else " ${counted(tooBig.size, "photo")} too big for Telegram: use a folder backup for those."
    }

    /**
     * True if the chat still holds every file a restore would need. A bot cannot look through a chat, but it can edit its own
     * messages, so giving a file the caption it already has shows whether it is still there. The photos of a deleted file count as unsent.
     */
    suspend fun filesExist(app: TrackApp, show: (Int, String) -> Unit): Boolean = Backup.exclusive(app) {
        val files = sentFiles(app)
        // Of the files without photos only the newest matters, because it has the latest records.
        val needed = files.filterIndexed { i, file -> file.photos.isNotEmpty() || i == files.lastIndex }
        show(0, "Checking the files already sent")
        val there = needed.filter { file ->
            if (file.chat != chat(app)) return@filter true // sent before the group got a new id, so it cannot be asked for
            val answer = request(app, "editMessageCaption", mapOf("message_id" to "${file.message}", "caption" to file.caption))
            val refusal = answer.optString("description")
            if (isDeleted(refusal)) return@filter false
            // Any other 400 is about the edit itself, such as "message is not modified", so the file is there.
            if (answer.optInt("error_code") != 400 || "chat not found" in refusal) check(answer)
            true
        }
        save(app, there)
        there.isNotEmpty() && there.size == needed.size
    }

    /** Makes the next backup send every photo again. */
    suspend fun forgetFiles(app: TrackApp) = Backup.exclusive(app) { save(app, emptyList()) }

    /** One file in the chat, so its photos can be sent again if it is deleted there. */
    private class Sent(val chat: Long, val message: Long, val caption: String, val photos: List<String>)

    private fun sentFiles(app: TrackApp): List<Sent> {
        val files = JSONArray(prefs(app).getString("files", "[]"))
        return List(files.length()) { i ->
            val file = files.getJSONObject(i)
            val photos = file.getJSONArray("photos")
            Sent(file.getLong("chat"), file.getLong("message"), file.getString("caption"), List(photos.length(), photos::getString))
        }
    }

    private fun save(app: TrackApp, files: List<Sent>) {
        val json = JSONArray(files.map { JSONObject().put("chat", it.chat).put("message", it.message).put("caption", it.caption).put("photos", JSONArray(it.photos)) })
        prefs(app).edit(commit = true) {
            putString("files", json.toString())
            remove("sent") // from 2.10.2 and older, which did not know which file held which photo
        }
    }

    /** Asks for something in the connected chat, waiting if Telegram says to. The answer may still be a refusal. */
    private suspend fun request(app: TrackApp, method: String, fields: Map<String, String>, file: File? = null, sending: (Long) -> Unit = {}): JSONObject {
        val prefs = prefs(app)
        repeat(4) {
            val token = prefs.getString("token", null) ?: throw NeedsUser("Telegram is not connected.")
            val answer = call(token, method, fields + ("chat_id" to "${chat(app)}"), file, sending)
            val hint = answer.optJSONObject("parameters")
            when {
                // A group gets a new id when Telegram turns it into a supergroup, and older messages get new numbers.
                hint?.has("migrate_to_chat_id") == true -> {
                    prefs.edit(commit = true) { putLong("chat", hint.getLong("migrate_to_chat_id")) }
                    if (method == "editMessageCaption") return JSONObject().put("ok", true)
                }
                hint?.has("retry_after") == true -> delay(hint.getLong("retry_after").coerceAtMost(60) * 1000)
                else -> return answer
            }
        }
        throw IOException("Telegram is busy. Try again later.")
    }

    private fun check(answer: JSONObject) {
        if (answer.optBoolean("ok")) return
        val code = answer.optInt("error_code")
        throw when {
            code == 401 || code == 404 -> NeedsUser("Telegram does not accept that bot token.")
            code == 403 -> NeedsUser("The bot cannot write there. Add it to the group again.")
            answer.optString("description").contains("chat not found") -> NeedsUser("Telegram cannot find the group. Disconnect, then connect again.")
            code >= 500 -> IOException("Telegram has a problem. Try again later.")
            else -> NeedsUser("Telegram said: ${answer.optString("description")}")
        }
    }

    private fun call(token: String, method: String, fields: Map<String, String> = emptyMap(), file: File? = null, sending: (Long) -> Unit = {}): JSONObject {
        val connection = URL("$HOST/bot$token/$method").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000 // per address: on some networks the first one never answers
            connection.readTimeout = 120_000
            if (fields.isNotEmpty()) {
                val edge = "bani-${System.nanoTime()}"
                val head = fields.entries.joinToString("") { (name, value) -> "--$edge\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n" } +
                    if (file == null) "" else "--$edge\r\nContent-Disposition: form-data; name=\"document\"; filename=\"${file.name}\"\r\nContent-Type: application/zip\r\n\r\n"
                val tail = (if (file == null) "" else "\r\n") + "--$edge--\r\n"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$edge")
                connection.setFixedLengthStreamingMode(head.toByteArray().size + (file?.length() ?: 0) + tail.length) // streamed, not held in memory
                connection.outputStream.use { out ->
                    out.write(head.toByteArray())
                    var bytes = 0L
                    file?.inputStream()?.use { it.pour(out) { moved -> bytes += moved; sending(bytes) } }
                    out.write(tail.toByteArray())
                }
            }
            val body = if (connection.responseCode < 400) connection.inputStream else connection.errorStream
            return JSONObject(body?.use { it.readBytes().decodeToString() }.orEmpty())
        } catch (e: IOException) {
            // The original text can hold the address, and the address holds the token.
            throw IOException("Cannot reach Telegram. Check the internet connection.")
        } catch (e: JSONException) {
            throw IOException("Telegram gave an unexpected answer. Try again later.")
        } finally {
            connection.disconnect()
        }
    }
}
