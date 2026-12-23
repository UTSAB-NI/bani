package app.trackapp

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val CHANNEL = "daily"
private const val BACKUP_TAG = "backup"
private const val EXTRA_ID = "tracker"
private const val EXTRA_DAY = "day"
private const val CARE_TAG = "care"
private const val ACTION_DUE = "app.trackapp.DUE"
private const val ACTION_DONE = "app.trackapp.DONE"
private const val ACTION_REDRAW = "app.trackapp.REDRAW"
private const val ACTION_TICK = "app.trackapp.TICK"
private const val ACTION_UNTICK = "app.trackapp.UNTICK"
private const val VISIT_TAG = "visit"
private const val ACTION_VISIT = "app.trackapp.VISIT"
private const val ACTION_SKIP = "app.trackapp.SKIP"

/** When the widget next looks different by itself: at midnight, or when [skyAt] changes. */
fun nextRedraw(now: LocalDateTime): LocalDateTime =
    listOf(5, 8, 17, 19, 24).map { now.toLocalDate().atStartOfDay().plusHours(it.toLong()) }.first { it > now }

/** The next moment the clock shows [minutes] after midnight. */
fun nextReminder(now: LocalDateTime, minutes: Int): LocalDateTime {
    val today = now.toLocalDate().atTime(minutes / 60, minutes % 60)
    return if (today > now) today else today.plusDays(1)
}

object Reminders {
    private fun intent(context: Context, id: Long, action: String? = null) = PendingIntent.getBroadcast(
        context, id.toInt(),
        Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id).putExtra(EXTRA_DAY, LocalDate.now().toEpochDay()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Exact when Android allows it, because medicine times matter; otherwise it may arrive late. */
    private fun setAlarm(context: Context, at: LocalDateTime, intent: PendingIntent) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
    }

    /** Redraws the widget for a new day or sky. It never wakes a sleeping phone, but waits until the phone is next in use. */
    fun scheduleRedraw(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val millis = nextRedraw(LocalDateTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val redraw = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ACTION_REDRAW), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExact(AlarmManager.RTC, millis, redraw)
        else alarms.setWindow(AlarmManager.RTC, millis, 10 * 60_000L, redraw)
    }

    // A skip holds the day it was made for, so it ends by itself at midnight.
    private fun prefs(context: Context) = context.getSharedPreferences("skips", Context.MODE_PRIVATE)
    fun photoKey(id: Long, minutes: Int) = "photo:$id/$minutes"
    fun doseKey(item: Item, slot: Int) = "dose:${item.id}/${item.timeList()[slot]}"
    fun skip(context: Context, key: String, day: Long) = prefs(context).edit { putLong(key, day) }
    fun isSkipped(context: Context, key: String) = prefs(context).getLong(key, -1) == LocalDate.now().toEpochDay()

    private fun isPast(minutes: Int) = LocalTime.now().let { it.hour * 60 + it.minute } >= minutes

    /** Sets the one alarm for a photo reminder: a repeat today if it is still open, or its next normal time. */
    suspend fun schedule(app: TrackApp, id: Long, minutes: Int, every: Int) {
        val now = LocalDateTime.now()
        val open = !isSkipped(app, photoKey(id, minutes)) && now.toLocalDate().toEpochDay() !in app.dao.leafDays(id).first()
        setAlarm(app, (if (open) nextNudge(now, minutes, every) else null) ?: nextReminder(now, minutes), intent(app, id))
    }

    /** For a time the user just chose. If it has already passed today, it starts tomorrow. */
    suspend fun setPhotoTime(app: TrackApp, id: Long, minutes: Int, every: Int) {
        if (isPast(minutes)) skip(app, photoKey(id, minutes), LocalDate.now().toEpochDay())
        schedule(app, id, minutes, every)
    }

    private suspend fun scheduleDoses(app: TrackApp, item: Item) {
        val now = LocalDateTime.now()
        val today = now.toLocalDate().toEpochDay()
        val mask = app.dao.entry(item.id, today)?.value?.toInt() ?: 0
        val times = item.timeList()
        val due = item.due(today, app.dao.tickedDays(item.id, weekStart(today)).toSet())
        times.forEachIndexed { slot, minutes ->
            // An optional day of a weekly goal gets one gentle reminder, without repeats.
            val open = due == Due.YES && mask and (1 shl slot) == 0 && !isSkipped(app, doseKey(item, slot))
            val at = (if (open) nextNudge(now, minutes, item.repeatEvery, nudgeEnd(times, slot)) else null)
                ?: item.nextDose(now, minutes)
            if (at != null) setAlarm(app, at, doseIntent(app, item.id, slot, ACTION_DUE))
        }
    }

    /** The data URI makes each item and time its own alarm. */
    private fun doseIntent(context: Context, itemId: Long, slot: Int, action: String) = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java).setAction(action).setData("trackapp:$itemId/$slot".toUri())
            .putExtra(EXTRA_DAY, LocalDate.now().toEpochDay()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** A tap on a widget button. Its own actions keep it from refreshing the day inside an old notification's Done. */
    fun widgetTick(context: Context, task: CareTask, done: Boolean) =
        doseIntent(context, task.item.id, task.slot, if (done) ACTION_TICK else ACTION_UNTICK)

    /** Call after an edit. Times not in [before] that have already passed today start on their next day. */
    suspend fun scheduleItem(app: TrackApp, item: Item, before: Item?) {
        cancelItem(app, item.id)
        if (!item.active) return
        val known = before?.timeList().orEmpty()
        item.timeList().forEachIndexed { slot, minutes ->
            if (minutes !in known && isPast(minutes)) skip(app, doseKey(item, slot), LocalDate.now().toEpochDay())
        }
        scheduleDoses(app, item)
    }

    fun cancelItem(context: Context, itemId: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        for (slot in 0 until MAX_TIMES) alarms.cancel(doseIntent(context, itemId, slot, ACTION_DUE))
        dismiss(context, itemId)
    }

    fun dismiss(context: Context, itemId: Long) =
        context.getSystemService(NotificationManager::class.java).cancel(CARE_TAG, itemId.toInt())

    fun dismissPhoto(context: Context, id: Long) = context.getSystemService(NotificationManager::class.java).cancel(id.toInt())

    private fun again(minutes: Int, every: Int) = every > 0 && isPast(minutes + every)

    /** Reminders vanish when they stop repeating: a tick belongs to its own time and day. */
    private fun millisUntil(end: Int) =
        Duration.between(LocalDateTime.now(), LocalDate.now().atStartOfDay().plusMinutes(end.toLong())).toMillis().coerceAtLeast(1)

    fun notifyDose(context: Context, item: Item, slot: Int, week: String) = show(context, CARE_TAG, item.id.toInt(), "Care", item.trackerId) {
        setContentTitle(if (again(item.timeList()[slot], item.repeatEvery)) "Still to do: ${item.name}" else item.name)
            .setContentText(listOf(week, item.hint).filter { it.isNotEmpty() }.joinToString(". ").ifEmpty { "It's time." })
            .setTimeoutAfter(millisUntil(nudgeEnd(item.timeList(), slot)))
            .addAction(0, "Done", doseIntent(context, item.id, slot, ACTION_DONE))
            .addAction(0, if (item.doses() > 1) "Skip this time" else "Skip today", doseIntent(context, item.id, slot, ACTION_SKIP))
            // A locked screen that hides private content shows this instead of the medicine name.
            .setPublicVersion(
                NotificationCompat.Builder(context, "Care").setSmallIcon(R.drawable.ic_notification).setContentTitle("Time for your routine").build()
            )
    }

    fun cancel(context: Context, id: Long) =
        context.getSystemService(AlarmManager::class.java).cancel(intent(context, id))

    private fun visitIntent(context: Context, id: Long, before: Int) = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java).setAction(ACTION_VISIT).setData("trackapp:$id/$before".toUri()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** An appointment rings at 18:00 the day before and at 8:00 on its day. */
    fun scheduleVisit(context: Context, visit: Visit) {
        for (before in 0..1) {
            val at = LocalDate.ofEpochDay(visit.day - before).atTime(if (before == 1) 18 else 8, 0)
            if (at > LocalDateTime.now()) setAlarm(context, at, visitIntent(context, visit.id, before))
            else context.getSystemService(AlarmManager::class.java).cancel(visitIntent(context, visit.id, before))
        }
    }

    fun cancelVisit(context: Context, id: Long) {
        for (before in 0..1) context.getSystemService(AlarmManager::class.java).cancel(visitIntent(context, id, before))
        context.getSystemService(NotificationManager::class.java).cancel(VISIT_TAG, id.toInt())
    }

    fun notifyVisit(context: Context, visit: Visit, today: Long) = show(context, VISIT_TAG, visit.id.toInt(), "Care", visit.trackerId) {
        val day = if (visit.day == today) "today" else "tomorrow"
        setContentTitle("${visit.title} $day").setContentText(visit.minute?.let { "At ${timeText(it)}." } ?: "Appointment")
            .setTimeoutAfter(millisUntil(24 * 60))
            .setPublicVersion(NotificationCompat.Builder(context, "Care").setSmallIcon(R.drawable.ic_notification).setContentTitle("Appointment $day").build())
    }

    suspend fun scheduleAll(app: TrackApp) {
        app.dao.trackers().first().forEach { t -> t.remindAt?.let { schedule(app, t.id, it, t.remindEvery) } }
        app.dao.timedItems().forEach { scheduleDoses(app, it) }
        app.dao.visitsFrom(LocalDate.now().toEpochDay()).forEach { scheduleVisit(app, it) }
    }

    /** The text names no journey, because it can show on a locked screen. */
    fun notify(context: Context, id: Long, minutes: Int, every: Int, theme: Theme) = show(context, null, id.toInt(), CHANNEL, id) {
        val late = again(minutes, every)
        if (theme == Theme.FOOTBALL) setContentTitle(if (late) "The match isn't over" else "Kick-off time").setContentText("Time for today's photo.")
        else setContentTitle(if (late) "Your plant is still waiting" else "Your plant is ready").setContentText("Time for today's leaf.")
        this
            .setTimeoutAfter(millisUntil(24 * 60))
            .addAction(0, "Skip today", intent(context, id, ACTION_SKIP))
    }

    fun notifyBackup(context: Context, copy: Copy, problem: String) = show(context, BACKUP_TAG, copy.job, BACKUP_TAG, 0) {
        setContentTitle(if (copy == Copy.FOLDER) "Automatic backup failed" else "Telegram backup failed")
        setContentText(problem).setStyle(NotificationCompat.BigTextStyle().bigText("$problem Tap the pencil, then Backup and restore."))
    }

    fun dismissBackup(context: Context, copy: Copy) = context.getSystemService(NotificationManager::class.java).cancel(BACKUP_TAG, copy.job)

    private fun show(context: Context, tag: String?, id: Int, channel: String, trackerId: Long, fill: NotificationCompat.Builder.() -> Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, POST_NOTIFICATIONS) != PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            if (channel == CHANNEL) NotificationChannel(channel, "Daily photo reminder", NotificationManager.IMPORTANCE_DEFAULT)
            else if (channel == BACKUP_TAG) NotificationChannel(channel, "Backup problems", NotificationManager.IMPORTANCE_DEFAULT)
            else NotificationChannel(channel, "Care tasks", NotificationManager.IMPORTANCE_HIGH)
        )
        manager.notify(
            tag, id,
            NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(openApp(context, trackerId)).setAutoCancel(true).apply(fill).build(),
        )
    }
}

/** Fires the reminder, and sets alarms again after a reboot, app update or clock change. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.app
        val pending = goAsync()
        app.scope.launch {
            try {
                val id = intent.getLongExtra(EXTRA_ID, -1)
                val today = LocalDate.now().toEpochDay()
                if (id >= 0) onPhoto(app, intent, id, today)
                intent.data?.schemeSpecificPart?.split('/')?.let { (item, slot) ->
                    if (intent.action == ACTION_VISIT) app.dao.visit(item.toLong())?.let { if (it.day == today + slot.toInt()) Reminders.notifyVisit(app, it, today) }
                    else onDose(app, intent, item.toLong(), slot.toInt(), today)
                }
                Reminders.scheduleAll(app)
                Widget.refresh(app)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun onPhoto(app: TrackApp, intent: Intent, id: Long, today: Long) {
        val tracker = app.dao.tracker(id).first() ?: return
        val minutes = tracker.remindAt ?: return
        val key = Reminders.photoKey(id, minutes)
        if (intent.action == ACTION_SKIP) {
            Reminders.skip(app, key, intent.getLongExtra(EXTRA_DAY, today))
            Reminders.dismissPhoto(app, id)
        } else if (today !in app.dao.leafDays(id).first() && !Reminders.isSkipped(app, key)) Reminders.notify(app, id, minutes, tracker.remindEvery, tracker.theme)
    }

    private suspend fun onDose(app: TrackApp, intent: Intent, itemId: Long, slot: Int, today: Long) {
        val action = intent.action
        if (action == ACTION_TICK || action == ACTION_UNTICK) {
            // A widget still showing yesterday changes nothing, and is redrawn for today.
            if (intent.getLongExtra(EXTRA_DAY, -1) == today && Widget.confirmed(app, itemId, slot)) {
                app.dao.setDone(itemId, today, slot, action == ACTION_TICK)
                if (action == ACTION_TICK) Reminders.dismiss(app, itemId)
            }
            return
        }
        if (action == ACTION_DONE) {
            // Yesterday's notification must never tick a dose that has not been taken today.
            if (intent.getLongExtra(EXTRA_DAY, today) == today) app.dao.setDone(itemId, today, slot, true)
            Reminders.dismiss(app, itemId)
            return
        }
        val item = app.dao.item(itemId) ?: return
        if (slot >= item.timeList().size) return
        val key = Reminders.doseKey(item, slot)
        if (action == ACTION_SKIP) {
            Reminders.skip(app, key, intent.getLongExtra(EXTRA_DAY, today))
            Reminders.dismiss(app, itemId)
            return
        }
        val done = (app.dao.entry(itemId, today)?.value?.toInt() ?: 0) and (1 shl slot) != 0
        val ticked = app.dao.tickedDays(itemId, weekStart(today)).toSet()
        val week = if (item.weekly > 0) "${weekCount(today, ticked)} of ${item.weekly} this week" else ""
        if (item.active && item.due(today, ticked) != Due.NO && !done && !Reminders.isSkipped(app, key)) Reminders.notifyDose(app, item, slot, week)
    }
}
