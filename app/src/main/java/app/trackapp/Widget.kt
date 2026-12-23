package app.trackapp

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One tick button. */
class WidgetTask(val task: CareTask, val done: Boolean)

/** Asks for a second tap within [window] milliseconds, since swiping past a widget can tap it by accident. */
class TapTwice(private val window: Long) {
    private var key: String? = null
    private var at = 0L

    fun isWaiting(key: String, now: Long) = this.key == key && now - at < window

    /** True for the second tap on the same [key]. Any other tap starts over. */
    fun tap(key: String, now: Long): Boolean {
        val second = isWaiting(key, now)
        this.key = key.takeIf { !second }
        at = now
        return second
    }
}

/** What a journey shows on the home screen. [progress] is the done share of the day, or of the week in the gym. */
class WidgetLine(val id: Long, val name: String, val status: String, val streak: Int, val tasks: List<WidgetTask>, val progress: Float)

/** The tasks that fit in [room] buttons. Open ones go first if not all fit; the order of the day never changes. */
fun widgetTasks(tasks: List<WidgetTask>, room: Int): List<WidgetTask> =
    if (tasks.size <= room) tasks else tasks.sortedBy { it.done }.take(room).toSet().let { fits -> tasks.filter { it in fits } }

/** The journey each widget shows: the one [chosen] for it, or else the first that no other widget shows. */
fun widgetJourneys(widgets: List<Int>, chosen: Map<Int, Long>, journeys: List<Long>): Map<Int, Long> {
    val result = chosen.filter { (widget, journey) -> widget in widgets && journey in journeys }.toMutableMap()
    for (widget in widgets) if (widget !in result) (journeys.firstOrNull { it !in result.values } ?: journeys.firstOrNull())?.let { result[widget] = it }
    return result
}

fun widgetLine(journey: Journey, today: Long): WidgetLine {
    val name = journey.tracker.name
    val masks = journey.entries.filter { it.day == today }.associate { it.itemId to it.value.toInt() }
    val due = journey.items.filter { it.active && it.kind == ItemKind.CHECK }.groupBy { it.due(today, journey.entries.tickedDays(it.id)) }
    val must = due[Due.YES].orEmpty()
    val buttons = careTasks(must + due[Due.OPTIONAL].orEmpty()).map { WidgetTask(it, !it.isOpen(masks)) }
    val workout = journey.workout
    if (journey.tracker.kind == Kind.EXERCISE && workout != null) {
        val log = journey.workouts
        val done = weekCount(today, log.map { it.day }.toSet())
        val week = "$done of ${workout.weekly} this week"
        return WidgetLine(
            journey.tracker.id, name, if (log.any { it.day == today }) "Workout done, $week" else week, gymWeeks(log, today).current,
            buttons, (done.toFloat() / workout.weekly.coerceAtLeast(1)).coerceAtMost(1f),
        )
    }
    val left = openDoses(must, masks)
    // One photo is enough for the day, like the Photo button on the home page.
    val angles = journey.angles.filter { it.active }.map { it.id }
    val photo = angles.isNotEmpty() && journey.photos.none { it.day == today && it.angleId in angles }
    val total = careTasks(must).size
    return WidgetLine(
        journey.tracker.id, name,
        listOfNotNull(
            if (left > 0) "$left ${if (left == 1) "task" else "tasks"}" else null,
            if (photo) "1 photo" else null,
        ).joinToString(", ").let { if (it.isEmpty()) "All done today" else "$it left" },
        careStreak(careDays(journey.items, journey.entries, today)).current, buttons,
        if (total > 0) (total - left) / total.toFloat() else if (photo) 0f else 1f,
    )
}

class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        context.app.scope.launch { try { refresh(context.app) } finally { pending.finish() } }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = onUpdate(context, manager, intArrayOf(id))

    companion object {
        private val turn = Mutex()
        private const val AGAIN = 5000L
        private val taps = TapTwice(AGAIN)
        private fun key(item: Long, slot: Int) = "$item/$slot"

        /** Whether this tap on a button is the second one. After a first tap the button asks for another, for a few seconds. */
        fun confirmed(app: TrackApp, item: Long, slot: Int): Boolean {
            val second = taps.tap(key(item, slot), SystemClock.elapsedRealtime())
            if (!second) app.scope.launch { delay(AGAIN + 100); refresh(app) }
            return second
        }

        private fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        fun choose(context: Context, widget: Int, journey: Long) = prefs(context).edit { putLong("$widget", journey) }

        /** One at a time, so a slow older drawing never replaces a newer one. */
        suspend fun refresh(app: TrackApp) = turn.withLock {
            withContext(Dispatchers.Default) {
                val manager = AppWidgetManager.getInstance(app)
                val ids = manager.getAppWidgetIds(ComponentName(app, Widget::class.java)).toList()
                if (ids.isEmpty()) return@withContext
                val chosen = prefs(app).all.entries.associate { it.key.toInt() to it.value as Long }
                val shown = widgetJourneys(ids, chosen, app.dao.trackersNow().map { it.id })
                if (shown != chosen) prefs(app).edit { clear(); shown.forEach { (widget, journey) -> putLong("$widget", journey) } }
                Reminders.scheduleRedraw(app)
                val today = LocalDate.now().toEpochDay()
                for (id in ids) manager.updateAppWidget(id, draw(app, manager.getAppWidgetOptions(id), shown[id]?.let { app.load(it).first() }, today))
            }
        }

        private fun draw(app: TrackApp, options: Bundle, journey: Journey?, today: Long): RemoteViews {
            val views = RemoteViews(app.packageName, R.layout.widget)
            views.setOnClickPendingIntent(android.R.id.background, openApp(app, journey?.tracker?.id ?: 0))
            views.setViewVisibility(R.id.empty, if (journey == null) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.content, if (journey == null) View.GONE else View.VISIBLE)
            if (journey == null) return views

            // In portrait the real size is the smallest width and the largest height. 0 means the launcher does not say.
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 320
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 180
            // Labels grow only a little with the system text size: a cut-off name could be mistaken for another medicine.
            val text = app.resources.configuration.fontScale.coerceIn(1f, 1.1f)
            // Heights as in the layouts: 20 padding and 60 header, then 52 and up to two lines of text for each row.
            val space = height - 80
            val lines = if (space >= 52 + 32 * text) 2 else 1
            val rows = (space / (52 + 16 * lines * text)).toInt().coerceAtLeast(1)
            val columns = ((width - 24) / 56).coerceIn(1, 5)

            val line = widgetLine(journey, today)
            val art = WidgetArt(app, journey, today)
            views.setImageViewBitmap(R.id.scene, art.backdrop(width * 2, height * 2))
            views.setImageViewBitmap(R.id.portrait, art.portrait(line.progress))
            views.setTextViewText(R.id.name, line.name)
            views.setTextViewText(R.id.status, line.status)
            views.setTextViewText(R.id.streak, "${line.streak}")
            views.setContentDescription(R.id.streak_pill, "Streak ${line.streak}")
            views.setImageViewResource(R.id.flame, if (art.football) R.drawable.fb_crest else R.drawable.ic_flame)
            views.setViewVisibility(R.id.streak_pill, if (line.streak > 0) View.VISIBLE else View.GONE)
            views.removeAllViews(R.id.rows)
            widgetTasks(line.tasks, rows * columns).chunked(columns).forEach { row ->
                views.addView(R.id.rows, RemoteViews(app.packageName, R.layout.widget_coins).apply {
                    row.forEach { addView(R.id.coins, button(app, it, lines, 12 * text)) }
                })
            }
            return views
        }

        private fun button(app: TrackApp, it: WidgetTask, lines: Int, size: Float) = RemoteViews(app.packageName, R.layout.widget_task).apply {
            val name = listOfNotNull(it.task.item.name, it.task.turn)
            setTextViewText(R.id.label, name.joinToString(if (lines == 2) "\n" else " "))
            setInt(R.id.label, "setMaxLines", lines)
            setTextViewTextSize(R.id.label, TypedValue.COMPLEX_UNIT_DIP, size)
            setContentDescription(R.id.task, name.joinToString(" ") + if (it.done) ", done. Undo" else ", not done. Mark as done")
            val waiting = taps.isWaiting(key(it.task.item.id, it.task.slot), SystemClock.elapsedRealtime())
            setTextColor(R.id.label, if (waiting) 0xFFFFD77A.toInt() else 0xFFFFFFFF.toInt())
            if (waiting) {
                setTextViewText(R.id.label, if (it.done) "Undo?" else "Tap again")
                setContentDescription(R.id.task, name.joinToString(" ") + if (it.done) ". Tap again to undo" else ". Tap again to mark as done")
                setImageViewResource(R.id.icon, R.drawable.ic_again)
            } else if (it.done) setImageViewResource(R.id.icon, R.drawable.ic_done) else setImageViewBitmap(R.id.icon, WidgetArt.coin(it.task.item.care))
            setOnClickPendingIntent(R.id.task, Reminders.widgetTick(app, it.task, !it.done))
        }
    }
}
