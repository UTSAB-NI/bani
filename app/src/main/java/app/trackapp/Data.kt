package app.trackapp

import android.app.Application
import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One journey, such as Hair or Weight. Days are stored as [LocalDate.toEpochDay]. */
@Entity
data class Tracker(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startDay: Long,
    val kind: Kind,
    /** Note to the future self, readable from day [LETTER_DAY]. */
    val letter: String? = null,
    /** Daily reminder as minutes after midnight. */
    val remindAt: Int? = null,
    /** Minutes between repeats of a missed photo reminder; 0 rings once. */
    @ColumnInfo(defaultValue = "30") val remindEvery: Int = 30,
    /** Exercise journeys only: what the character works towards. */
    @ColumnInfo(defaultValue = "FIT") val goal: Goal = Goal.FIT,
    /** Weight to reach, for [Goal.LOSE]. */
    val target: Double? = null,
    @ColumnInfo(defaultValue = "GARDEN") val theme: Theme = Theme.GARDEN,
    /** Cups already won, as "season:CUP" separated by commas, so a later edit never takes one away. */
    @ColumnInfo(defaultValue = "") val trophies: String = "",
    /** The home buttons follow [layout] instead of the time of day. */
    @ColumnInfo(defaultValue = "0") val ownOrder: Boolean = false,
    /** The user's own order of the home buttons, see [layoutText]. Kept while [ownOrder] is off. */
    @ColumnInfo(defaultValue = "") val layout: String = "",
)

@Entity(
    foreignKeys = [ForeignKey(Tracker::class, ["id"], ["trackerId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("trackerId")],
)
data class Angle(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    val name: String,
    /** False once the user stops shooting it; its old photos stay. */
    @ColumnInfo(defaultValue = "1") val active: Boolean = true,
)

enum class ItemKind { CHECK, NUMBER }

/** Something logged daily besides photos: a tick such as a medicine, or a number such as weight. */
@Entity(
    foreignKeys = [ForeignKey(Tracker::class, ["id"], ["trackerId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("trackerId")],
)
data class Item(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    val name: String,
    val kind: ItemKind,
    val active: Boolean = true,
    @ColumnInfo(defaultValue = "OTHER") val care: Care = Care.OTHER,
    /** Short instruction, such as "Empty stomach". */
    @ColumnInfo(defaultValue = "") val hint: String = "",
    /** Weekdays it is due: bit 0 is Monday. */
    @ColumnInfo(defaultValue = "127") val days: Int = EVERY_DAY,
    /** Reminder times as minutes after midnight, comma separated. Empty means once a day, no reminder. */
    @ColumnInfo(defaultValue = "") val times: String = "",
    /** Above 0: due this many times a week on any days, ignoring [days], at most once a day. */
    @ColumnInfo(defaultValue = "0") val weekly: Int = 0,
    /** Minutes between repeats of a missed reminder; 0 rings once. */
    @ColumnInfo(defaultValue = "30") val repeatEvery: Int = 30,
    /** Earlier schedules, so a change never rewrites the days before it; see [byDay]. */
    @ColumnInfo(defaultValue = "") val history: String = "",
    /** The last day of a prescription, or null if it has no end. */
    val endsOn: Long? = null,
    /** Above 0: due every so many days, counted from [anchor]. [MONTHLY]: once a month. 0: [days] or [weekly] decide. */
    @ColumnInfo(defaultValue = "0") val every: Int = 0,
    /** The first due day of an [every] schedule. */
    @ColumnInfo(defaultValue = "0") val anchor: Long = 0,
    /** Doses left in the pack, counted down by every tick, or null if not tracked. */
    val stock: Int? = null,
    /** When to do it if it has no reminder time. */
    @ColumnInfo(defaultValue = "ANY") val part: Part = Part.ANY,
    /** Parts of the day the user chose for the reminder times, in time order, comma separated. An empty one follows its time. */
    @ColumnInfo(defaultValue = "") val parts: String = "",
)

/** One item's value on one day. For a checklist item, bit n of the value means its n-th time that day is done. */
@Entity(
    primaryKeys = ["itemId", "day"],
    foreignKeys = [ForeignKey(Item::class, ["id"], ["itemId"], onDelete = ForeignKey.CASCADE)],
)
data class Entry(
    val itemId: Long, val day: Long, val value: Double,
    /** When each of the day's times was ticked; see [doneMinute]. */
    @ColumnInfo(defaultValue = "") val doneAt: String = "",
    /** The weekly goal when it was ticked, so changing the goal later never rewrites past weeks. */
    @ColumnInfo(defaultValue = "0") val goal: Int = 0,
)

/** Optional detail of a workout: one exercise on one day. A weight of 0 means none was used. */
@Entity(
    foreignKeys = [ForeignKey(Tracker::class, ["id"], ["trackerId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("trackerId")],
)
data class Lift(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long, val day: Long, val name: String, val sets: Int, val reps: Int, val weight: Double,
)

@Entity(
    primaryKeys = ["trackerId", "day"],
    foreignKeys = [ForeignKey(Tracker::class, ["id"], ["trackerId"], onDelete = ForeignKey.CASCADE)],
)
data class Note(
    val trackerId: Long, val day: Long, val text: String,
    /** Symptoms picked from a list, comma separated. */
    @ColumnInfo(defaultValue = "") val tags: String = "",
)

/** An appointment, such as a blood test. */
@Entity(
    foreignKeys = [ForeignKey(Tracker::class, ["id"], ["trackerId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("trackerId")],
)
data class Visit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long, val title: String, val day: Long,
    /** Minutes after midnight, or null if no time was given. */
    val minute: Int? = null,
)

@Entity(
    foreignKeys = [ForeignKey(Angle::class, ["id"], ["angleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("angleId")],
)
data class Photo(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val angleId: Long,
    val day: Long,
    val takenAt: Long,
    val fileName: String,
    /** Added on the day it was taken. Older imports fill the album but cannot fill a missed day. */
    @ColumnInfo(defaultValue = "1") val live: Boolean = true,
)

@Dao
interface TrackDao {
    @Query("SELECT * FROM Tracker ORDER BY id")
    fun trackers(): Flow<List<Tracker>>

    @Query("SELECT * FROM Tracker WHERE id = :id")
    fun tracker(id: Long): Flow<Tracker?>

    @Query("SELECT * FROM Angle WHERE trackerId = :trackerId ORDER BY id")
    fun angles(trackerId: Long): Flow<List<Angle>>

    @Query(
        "SELECT Photo.* FROM Photo JOIN Angle ON Angle.id = Photo.angleId " +
            "WHERE Angle.trackerId = :trackerId ORDER BY day DESC, takenAt DESC"
    )
    fun photos(trackerId: Long): Flow<List<Photo>>

    @Query("SELECT * FROM Photo WHERE id = :id")
    fun photo(id: Long): Flow<Photo?>

    @Query("SELECT * FROM Item WHERE trackerId = :trackerId ORDER BY id")
    fun items(trackerId: Long): Flow<List<Item>>

    @Query("SELECT Entry.* FROM Entry JOIN Item ON Item.id = Entry.itemId WHERE Item.trackerId = :trackerId ORDER BY day DESC")
    fun entries(trackerId: Long): Flow<List<Entry>>

    @Query("SELECT * FROM Note WHERE trackerId = :trackerId ORDER BY day DESC")
    fun notes(trackerId: Long): Flow<List<Note>>

    @Query("SELECT * FROM Lift WHERE trackerId = :trackerId ORDER BY day DESC, id")
    fun lifts(trackerId: Long): Flow<List<Lift>>

    @Query("SELECT * FROM Visit WHERE trackerId = :trackerId ORDER BY day, minute")
    fun visits(trackerId: Long): Flow<List<Visit>>

    @Query("SELECT * FROM Visit WHERE id = :id")
    suspend fun visit(id: Long): Visit?

    @Query("SELECT * FROM Visit WHERE day >= :from")
    suspend fun visitsFrom(from: Long): List<Visit>

    @Insert suspend fun insert(visit: Visit): Long
    @Update suspend fun update(visit: Visit)
    @Delete suspend fun delete(visit: Visit)

    @Query("UPDATE Item SET stock = MAX(stock - :used, 0) WHERE id = :id AND stock IS NOT NULL")
    suspend fun useStock(id: Long, used: Int)

    @Upsert suspend fun put(lift: Lift)
    @Delete suspend fun delete(lift: Lift)

    @Query("UPDATE Tracker SET goal = :goal, target = :target WHERE id = :id")
    suspend fun setGoal(id: Long, goal: Goal, target: Double?)

    @Query("UPDATE Tracker SET ownOrder = :own, layout = :layout WHERE id = :id")
    suspend fun setLayout(id: Long, own: Boolean, layout: String)

    @Query("UPDATE Tracker SET theme = :theme WHERE id = :id")
    suspend fun setTheme(id: Long, theme: Theme)

    @Query("UPDATE Tracker SET trophies = :trophies WHERE id = :id")
    suspend fun setTrophies(id: Long, trophies: String)

    @Query("UPDATE Tracker SET kind = :kind, remindAt = NULL WHERE id = :id")
    suspend fun setKind(id: Long, kind: Kind)

    @Query("UPDATE Entry SET goal = :goal WHERE itemId = :itemId AND goal = 0")
    suspend fun fillGoal(itemId: Long, goal: Int)

    @Query("UPDATE Entry SET goal = :goal WHERE itemId = :itemId AND day >= :from AND goal > :goal")
    suspend fun lowerGoal(itemId: Long, from: Long, goal: Int)

    /** Past days keep the schedule they had. Lowering a weekly goal counts for the current week at once. */
    @Transaction
    suspend fun saveItem(item: Item, today: Long) {
        val old = item(item.id) ?: return
        val changed = old.days != item.days || old.weekly != item.weekly || old.doses() != item.doses() || old.every != item.every || old.anchor != item.anchor
        val closed = old.closed(old.runEnd(today))
        val again = old.isFinished(today) && !item.isFinished(today)
        update(item.copy(history = if (again) old.copy(history = closed).paused(today) else if (changed) closed else old.history))
        entry(item.id, today)?.let { put(it.moved(old.timeList(), item.timeList())) }
        if (item.weekly > 0) lowerGoal(item.id, weekStart(today), item.weekly)
    }

    /** Turns an older weight journey into an exercise one, keeping every photo, number and note. */
    @Transaction
    suspend fun moveToGym(id: Long) {
        val items = itemsNow(id)
        items.firstOrNull { it.kind == ItemKind.NUMBER && it.name.contains("weight", ignoreCase = true) }
            ?.let { update(it.copy(care = Care.WEIGHT, active = true)) }
        val workout = addItem(workoutItem.copy(trackerId = id))
        item(workout)?.let { update(it.copy(care = Care.WORKOUT, weekly = workoutItem.weekly, times = it.times.substringBefore(','), active = true)) }
        fillGoal(workout, workoutItem.weekly)
        setGoal(id, Goal.LOSE, null)
        setKind(id, Kind.EXERCISE)
    }

    /** Days that grow a leaf: a photo or a number. Ticks never count, so the game cannot reward taking medicine. */
    @Query(
        "SELECT Photo.day FROM Photo JOIN Angle ON Angle.id = Photo.angleId WHERE Angle.trackerId = :trackerId AND Photo.live = 1 " +
            "UNION SELECT Entry.day FROM Entry JOIN Item ON Item.id = Entry.itemId " +
            "WHERE Item.trackerId = :trackerId AND Item.kind = 'NUMBER'"
    )
    fun leafDays(trackerId: Long): Flow<List<Long>>

    @Insert suspend fun insert(item: Item): Long
    @Update suspend fun update(item: Item)

    @Query("SELECT * FROM Item WHERE id = :id")
    suspend fun item(id: Long): Item?

    @Query("SELECT * FROM Item WHERE active = 1 AND times != ''")
    suspend fun timedItems(): List<Item>

    @Query("SELECT * FROM Entry WHERE itemId = :itemId AND day = :day")
    suspend fun entry(itemId: Long, day: Long): Entry?

    @Transaction
    suspend fun setDone(itemId: Long, day: Long, slot: Int, done: Boolean) {
        val item = item(itemId) ?: return // removed while its notification or button was still showing
        val old = entry(itemId, day)
        val before = old?.value?.toInt() ?: 0
        val after = if (done) before or (1 shl slot) else before and (1 shl slot).inv()
        // A late tick for yesterday gets no time, because the time now belongs to today.
        val now = LocalTime.now().let { it.hour * 60 + it.minute }.takeIf { done && day == LocalDate.now().toEpochDay() }
        useStock(itemId, after.countOneBits() - before.countOneBits())
        if (after == 0) clearEntry(itemId, day)
        else if (after != before) put(Entry(itemId, day, after.toDouble(), withDoneMinute(old?.doneAt.orEmpty(), slot, now), item.weekly))
    }

    @Query("UPDATE Tracker SET remindEvery = :minutes WHERE id = :id")
    suspend fun setRemindEvery(id: Long, minutes: Int)

    @Query("SELECT day FROM Entry WHERE itemId = :itemId AND day >= :from")
    suspend fun tickedDays(itemId: Long, from: Long): List<Long>

    @Query("SELECT * FROM Item WHERE trackerId = :trackerId")
    suspend fun itemsNow(trackerId: Long): List<Item>

    @Query("SELECT * FROM Angle WHERE trackerId = :trackerId")
    suspend fun anglesNow(trackerId: Long): List<Angle>

    @Query("SELECT * FROM Tracker")
    suspend fun trackersNow(): List<Tracker>

    /** Adds the item, or returns the one already there, so a double tap cannot create twins. */
    @Transaction
    suspend fun addItem(item: Item): Long =
        itemsNow(item.trackerId).firstOrNull { it.kind == item.kind && it.name.equals(item.name, ignoreCase = true) }?.id ?: insert(item)

    @Transaction
    suspend fun addAngle(angle: Angle) {
        if (anglesNow(angle.trackerId).none { it.name.equals(angle.name, ignoreCase = true) }) insert(angle)
    }

    @Insert suspend fun insert(angle: Angle)
    @Upsert suspend fun put(entry: Entry)
    @Upsert suspend fun put(note: Note)

    @Query("DELETE FROM Entry WHERE itemId = :itemId AND day = :day")
    suspend fun clearEntry(itemId: Long, day: Long)

    @Query("DELETE FROM Note WHERE trackerId = :trackerId AND day = :day")
    suspend fun clearNote(trackerId: Long, day: Long)

    @Query("UPDATE Tracker SET name = :name WHERE id = :id")
    suspend fun renameTracker(id: Long, name: String)

    @Query("UPDATE Tracker SET startDay = :day WHERE id = :id")
    suspend fun setStartDay(id: Long, day: Long)

    @Query("UPDATE Tracker SET remindAt = :minutes WHERE id = :id")
    suspend fun setReminder(id: Long, minutes: Int?)

    @Query("DELETE FROM Tracker WHERE id = :id")
    suspend fun deleteTracker(id: Long)

    @Query("UPDATE Angle SET name = :name WHERE id = :id")
    suspend fun renameAngle(id: Long, name: String)

    @Query("UPDATE Angle SET active = :active WHERE id = :id")
    suspend fun setAngleActive(id: Long, active: Boolean)

    @Query("DELETE FROM Angle WHERE id = :id AND NOT EXISTS (SELECT 1 FROM Photo WHERE angleId = :id)")
    suspend fun deleteUnusedAngle(id: Long): Int

    @Query("UPDATE Item SET name = :name WHERE id = :id")
    suspend fun renameItem(id: Long, name: String)

    @Query("SELECT MAX(day) FROM Entry WHERE itemId = :itemId")
    suspend fun lastDay(itemId: Long): Long?

    @Query("DELETE FROM Item WHERE id = :id AND NOT EXISTS (SELECT 1 FROM Entry WHERE itemId = :id)")
    suspend fun deleteUnusedItem(id: Long): Int

    @Query("UPDATE Photo SET angleId = :angleId WHERE id = :id")
    suspend fun setAngle(id: Long, angleId: Long)

    /** Removing never loses history: an angle with photos is only hidden. */
    @Transaction
    suspend fun removeAngle(id: Long) {
        if (deleteUnusedAngle(id) == 0) setAngleActive(id, false)
    }

    @Transaction
    suspend fun removeItem(id: Long, today: Long) {
        if (deleteUnusedItem(id) > 0) return
        item(id)?.let { update(it.copy(active = false, history = it.closed(it.runEnd(today)))) }
    }

    /** Nothing was due while the item was away, so those days are not misses. */
    @Transaction
    suspend fun restoreItem(id: Long, today: Long) {
        val old = item(id) ?: return
        // Versions before 2.6 did not store when it was removed; the last tick is the closest known day.
        val known = if (old.history.isEmpty()) old.copy(history = old.closed((lastDay(id) ?: today) + 1)) else old
        update(old.copy(active = true, history = known.paused(today), endsOn = old.endsOn.takeIf { !old.isFinished(today) }))
    }

    @Insert suspend fun insert(tracker: Tracker): Long
    @Insert suspend fun insert(angles: List<Angle>)
    @Insert suspend fun insert(photo: Photo)

    @Query("UPDATE Tracker SET letter = :letter WHERE id = :id")
    suspend fun setLetter(id: Long, letter: String)

    /** Only for imports: a corrected date never turns a missed day into a logged one. */
    @Query("UPDATE Photo SET day = :day, live = 0 WHERE id = :id")
    suspend fun setDay(id: Long, day: Long)

    @Query("DELETE FROM Photo WHERE id = :id")
    suspend fun deletePhoto(id: Long)

    @Transaction
    suspend fun createTracker(tracker: Tracker, angles: List<String>, items: List<Item>) {
        if (trackersNow().any { it.name.equals(tracker.name, ignoreCase = true) }) return
        val id = insert(tracker)
        insert(angles.map { Angle(trackerId = id, name = it) })
        items.forEach { insert(it.copy(trackerId = id)) }
    }
}

const val DB_VERSION = 12

/** The old hair wash preset had fixed days only because there was no weekly goal yet. */
class WashGoal : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) =
        db.execSQL("UPDATE Item SET weekly = 2 WHERE care = 'WASH' AND days = 9 AND times NOT LIKE '%,%'")
}
const val DB_NAME = "track.db"

@Database(
    entities = [Tracker::class, Angle::class, Photo::class, Item::class, Entry::class, Note::class, Lift::class, Visit::class],
    version = DB_VERSION,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5, spec = WashGoal::class), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9), AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11), AutoMigration(from = 11, to = 12)],
)
abstract class TrackDb : RoomDatabase() {
    abstract fun dao(): TrackDao
}

/** Everything about one journey, loaded together so a screen never shows half of it. */
class Journey(
    val tracker: Tracker, val angles: List<Angle>, val photos: List<Photo>,
    val items: List<Item>, val entries: List<Entry>, val notes: List<Note>, val leafDays: Set<Long>,
    val lifts: List<Lift>, val visits: List<Visit> = emptyList(),
)

class TrackApp : Application(), SingletonImageLoader.Factory {
    val db by lazy { Room.databaseBuilder(this, TrackDb::class.java, DB_NAME).build() }
    val dao by lazy { db.dao() }
    val photos by lazy { PhotoStore(this, dao) }

    val trackers by lazy { dao.trackers().stateIn(scope, SharingStarted.WhileSubscribed(5000), null) }
    private val journeys = HashMap<Long, StateFlow<Journey?>>()

    /** Shared and remembered, so a screen opens with its data in the first frame instead of flashing empty. */
    fun journey(id: Long): StateFlow<Journey?> = journeys.getOrPut(id) {
        load(id).stateIn(scope, SharingStarted.WhileSubscribed(5000), null)
    }

    /** Always read fresh, unlike [journey], which may still hold what a closed screen last saw. */
    fun load(id: Long): Flow<Journey?> =
        combine(
            combine(dao.tracker(id), dao.angles(id), dao.photos(id), ::Triple),
            combine(dao.items(id), dao.entries(id), dao.notes(id), ::Triple),
            dao.leafDays(id), dao.lifts(id), dao.visits(id),
        ) { (tracker, angles, photos), (items, entries, notes), days, lifts, visits ->
            tracker?.let { Journey(it, angles, photos, items, entries, notes, days.toSet(), lifts, visits) }
        }.flowOn(Dispatchers.Default)

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context).crossfade(180).build()

    /** For writes that must finish even if the user leaves the screen at once. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        Backup.applyPending(this) // must run before anything opens the database
        File(cacheDir, VIDEO_DIR).deleteRecursively() // shared or saved already
        // Unreviewed camera shots left by a crash. A fresh one may still be waiting for "Keep".
        cacheDir.listFiles { f -> f.name.startsWith("shot") && f.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() }
        scope.launch { Reminders.scheduleAll(this@TrackApp) }
        Copy.entries.forEach { AutoBackup.plan(this, it, onlyIfGone = true) }
        scope.launch {
            db.invalidationTracker.createFlow("Tracker", "Angle", "Photo", "Item", "Entry").collect {
                delay(400) // one refresh for a burst of writes
                Widget.refresh(this@TrackApp)
            }
        }
    }
}

val Context.app get() = applicationContext as TrackApp

/** Photo files live in app-private storage, so the gallery and other apps never see them. */
class PhotoStore(private val context: Context, private val dao: TrackDao) {
    private val dir = File(context.filesDir, "photos").apply { mkdirs() }

    fun file(photo: Photo) = File(dir, photo.fileName)

    /** CameraX saves front camera photos as a mirror image, like the preview, and notes that in the EXIF orientation. */
    fun isMirrored(photo: Photo) = runCatching { ExifInterface(file(photo)).isFlipped }.getOrDefault(false)

    /** Moves a reviewed camera shot into permanent storage. */
    suspend fun keep(shot: File, angleId: Long) = withContext(Dispatchers.IO + NonCancellable) {
        val now = System.currentTimeMillis()
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        Files.move(shot.toPath(), target.toPath())
        insertOrDiscard(Photo(angleId = angleId, day = dayOf(now), takenAt = now, fileName = target.name), target)
    }

    /** Copies picked photos in. Returns how many failed. */
    suspend fun import(uris: List<Uri>, angleId: Long): Int = withContext(Dispatchers.IO + NonCancellable) {
        uris.count { uri -> runCatching { importOne(uri, angleId) }.isFailure }
    }

    private suspend fun importOne(uri: Uri, angleId: Long) {
        val resolver = context.contentResolver
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolver.getType(uri)) ?: "jpg"
        val target = File(dir, "${UUID.randomUUID()}.$ext")
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")
            input.use { source -> target.outputStream().use { source.copyTo(it) } }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        val now = System.currentTimeMillis()
        val known = exifMillis(target) ?: pickerMillis(uri)
        val takenAt = known ?: now
        // A photo with no date of its own does not count, and its date can be corrected.
        val live = known != null && dayOf(known) == dayOf(now)
        insertOrDiscard(Photo(angleId = angleId, day = dayOf(takenAt), takenAt = takenAt, fileName = target.name, live = live), target)
    }

    private suspend fun insertOrDiscard(photo: Photo, file: File) {
        try {
            dao.insert(photo)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    suspend fun delete(photo: Photo) = withContext(Dispatchers.IO + NonCancellable) {
        dao.deletePhoto(photo.id)
        file(photo).delete()
    }

    suspend fun deleteTracker(id: Long) = withContext(Dispatchers.IO + NonCancellable) {
        val files = dao.photos(id).first().map(::file)
        dao.deleteTracker(id)
        files.forEach { it.delete() }
    }

    private fun exifMillis(file: File): Long? =
        runCatching { ExifInterface(file).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) }.getOrNull()
            ?.let(::parseExifDate)

    private fun pickerMillis(uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf("datetaken"), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0).takeIf { ms -> ms > 0 } else null
        }
    }.getOrNull()
}

private val exifFormat = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

/** EXIF dates carry no time zone, so they are read as local time. */
fun parseExifDate(text: String, zone: ZoneId = ZoneId.systemDefault()): Long? = try {
    LocalDateTime.parse(text.trim(), exifFormat).atZone(zone).toInstant().toEpochMilli()
} catch (_: DateTimeParseException) {
    null
}

fun dayOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

/** The start day is Week 1, Day 1. */
fun journeyLabel(startDay: Long, day: Long): String {
    val elapsed = day - startDay
    return if (elapsed < 0) "Before start" else "Week ${elapsed / 7 + 1}, day ${elapsed + 1}"
}

/** The angle to shoot next: the first one after [current], wrapping round, that has no photo today. */
fun nextAngle(angles: List<Long>, current: Long, doneToday: Set<Long>): Long? {
    val at = angles.indexOf(current)
    return (angles.drop(at + 1) + angles.take(at + 1)).firstOrNull { it != current && it !in doneToday }
}
