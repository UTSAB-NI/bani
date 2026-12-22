package app.trackapp

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What one journey shows on the home screen. No medicine names, since anyone can see it there. */
class WidgetLine(val name: String, val status: String, val streak: Int)

fun widgetLine(journey: Journey, today: Long): WidgetLine {
    val name = journey.tracker.name
    val workout = journey.workout
    if (journey.tracker.kind == Kind.EXERCISE && workout != null) {
        val log = journey.workouts
        val week = "${weekCount(today, log.map { it.day }.toSet())} of ${workout.weekly} this week"
        return WidgetLine(name, if (log.any { it.day == today }) "Workout done, $week" else week, gymWeeks(log, today).current)
    }
    val masks = journey.entries.filter { it.day == today }.associate { it.itemId to it.value.toInt() }
    val tasks = journey.items.filter { it.active && it.kind == ItemKind.CHECK }
    val left = tasks.count { it.due(today, journey.entries.tickedDays(it.id)) == Due.YES && !it.isComplete(masks[it.id] ?: 0) }
    val shot = journey.photos.filter { it.day == today }.map { it.angleId }.toSet()
    val photos = journey.angles.count { it.active && it.id !in shot }
    return WidgetLine(
        name,
        listOfNotNull(
            if (left > 0) "$left ${if (left == 1) "task" else "tasks"}" else null,
            if (photos > 0) "$photos ${if (photos == 1) "photo" else "photos"}" else null,
        ).joinToString(", ").let { if (it.isEmpty()) "All done today" else "$it left" },
        careStreak(careDays(journey.items, journey.entries, today)).current,
    )
}

class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        context.app.scope.launch { try { refresh(context.app) } finally { pending.finish() } }
    }

    companion object {
        private const val ROWS = 4

        suspend fun refresh(app: TrackApp) {
            val manager = AppWidgetManager.getInstance(app)
            val me = ComponentName(app, Widget::class.java)
            if (manager.getAppWidgetIds(me).isEmpty()) return
            val today = LocalDate.now().toEpochDay()
            val lines = app.dao.trackersNow().take(ROWS).mapNotNull { app.load(it.id).first() }.map { widgetLine(it, today) }
            val views = RemoteViews(app.packageName, R.layout.widget)
            views.removeAllViews(R.id.rows)
            lines.forEach { line ->
                views.addView(R.id.rows, RemoteViews(app.packageName, R.layout.widget_row).apply {
                    setTextViewText(R.id.name, line.name)
                    setTextViewText(R.id.status, line.status)
                    setTextViewText(R.id.streak, "${line.streak}")
                    setContentDescription(R.id.streak, "Streak ${line.streak}")
                    setViewVisibility(R.id.flame, if (line.streak > 0) View.VISIBLE else View.GONE)
                    setViewVisibility(R.id.streak, if (line.streak > 0) View.VISIBLE else View.GONE)
                })
            }
            views.setViewVisibility(R.id.empty, if (lines.isEmpty()) View.VISIBLE else View.GONE)
            views.setOnClickPendingIntent(
                R.id.widget,
                PendingIntent.getActivity(app, 1, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE),
            )
            manager.updateAppWidget(me, views)
        }
    }
}
