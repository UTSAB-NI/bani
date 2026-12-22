package app.trackapp

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/** Only the [pickable] ones are offered for care tasks; the rest mark what the gym needs. */
enum class Care(val label: String, val pickable: Boolean = true) {
    PILL("Tablet"), DROPS("Drops or spray"), WASH("Wash"), OTHER("Other"),
    WORKOUT("Workout", false), WEIGHT("Weight", false), PHOTO("Photo", false),
}

const val EVERY_DAY = 127
const val MAX_TIMES = 6

/** Starting points only. Times are left for the user, who has the prescription. */
val hairCare = listOf(
    Item(trackerId = 0, name = "Minoxidil", kind = ItemKind.CHECK, care = Care.DROPS),
    Item(trackerId = 0, name = "Finasteride", kind = ItemKind.CHECK, care = Care.PILL),
    Item(trackerId = 0, name = "Vitamin tablet", kind = ItemKind.CHECK, care = Care.PILL, hint = "Empty stomach"),
    Item(trackerId = 0, name = "Shampoo", kind = ItemKind.CHECK, care = Care.WASH, days = 0b0001001, weekly = 2),
)

fun Item.timeList(): List<Int> = times.split(',').mapNotNull { it.toIntOrNull() }.sorted()
fun Item.doses(): Int = timeList().size.coerceAtLeast(1)
fun isDueOn(days: Int, date: LocalDate) = days and (1 shl date.dayOfWeek.value - 1) != 0

/** OPTIONAL: offered today, but a weekly goal can still be met on later days. */
enum class Due { NO, OPTIONAL, YES }

/** The Monday of [day]'s week. */
fun weekStart(day: Long) = day - Math.floorMod(day + 3, 7)
fun weekCount(day: Long, ticked: Set<Long>): Int = (weekStart(day)..weekStart(day) + 6).count { it in ticked }
fun List<Entry>.tickedDays(itemId: Long): Set<Long> = filter { it.itemId == itemId }.map { it.day }.toSet()

/** Whether the item is due on [day]. A tick on [day] itself changes nothing, so finished tasks stay in place. */
fun Item.due(day: Long, ticked: Set<Long>): Due {
    if (weekly == 0) return if (isDueOn(days, LocalDate.ofEpochDay(day))) Due.YES else Due.NO
    val monday = weekStart(day)
    val need = weekly - (monday until day).count { it in ticked }
    val daysLeft = 7 - (day - monday)
    return when {
        need <= 0 -> Due.NO
        daysLeft <= need -> Due.YES
        weekly <= 3 && day - 1 in ticked -> Due.NO // a rest day spreads them out
        else -> Due.OPTIONAL
    }
}
fun Item.isComplete(mask: Int): Boolean = (1 shl doses()) - 1 and mask == (1 shl doses()) - 1

class CareTask(val item: Item, val slot: Int)

private const val EARLY = 180

/**
 * What floats in the garden now. Each item shows only its current time of day, from three hours ahead.
 * A missed earlier time is not offered next to the current one, so the game never suggests a double dose.
 */
fun openTasks(due: List<Item>, masks: Map<Long, Int>, minute: Int): List<CareTask> = due.mapNotNull { item ->
    val times = item.timeList()
    val slot = if (times.isEmpty() || item.weekly > 0) 0 else times.indexOfLast { it - EARLY <= minute }
    CareTask(item, slot).takeIf { slot >= 0 && (masks[item.id] ?: 0) and (1 shl slot) == 0 }
}

/** The next moment after [now] at [minutes] past midnight on a due weekday, or null if no day is due. */
fun nextDose(now: LocalDateTime, minutes: Int, days: Int): LocalDateTime? =
    (0L..7L).map { now.toLocalDate().plusDays(it).atTime(minutes / 60, minutes % 60) }
        .firstOrNull { it > now && isDueOn(days, it.toLocalDate()) }

private const val DAY_MINUTES = 1440

/**
 * When reminders for one time of day stop: at midnight, or well before the item's next time, so a late
 * dose is never pushed close to the following one.
 */
fun nudgeEnd(times: List<Int>, slot: Int): Int =
    times.getOrNull(slot + 1)?.let { next -> next - minOf(EARLY, (next - times[slot]) / 2) } ?: DAY_MINUTES

/**
 * The next repeat, [every] so many minutes, of a reminder first due today at [minutes]. Null if repeats are
 * off (0), it is not due yet, or [end] comes first.
 */
fun nextNudge(now: LocalDateTime, minutes: Int, every: Int, end: Int = DAY_MINUTES): LocalDateTime? {
    if (every <= 0) return null
    val midnight = now.toLocalDate().atStartOfDay()
    val late = Duration.between(midnight.plusMinutes(minutes.toLong()), now).toMinutes()
    if (now < midnight.plusMinutes(minutes.toLong())) return null
    return midnight.plusMinutes(minutes + (late / every + 1) * every).takeIf { it < midnight.plusMinutes(end.toLong()) }
}

private fun minutesOf(doneAt: String) = doneAt.split(',').map { it.toIntOrNull() }

/** Minute of the day the [slot]-th time was ticked, or null if unknown (entries from older versions). */
fun doneMinute(doneAt: String, slot: Int): Int? = minutesOf(doneAt).getOrNull(slot)

fun withDoneMinute(doneAt: String, slot: Int, minute: Int?): String {
    val old = minutesOf(doneAt)
    return List(maxOf(old.size, slot + 1)) { if (it == slot) minute else old.getOrNull(it) }.joinToString(",") { it?.toString().orEmpty() }
}

/** FREE: nothing was due. OPEN: today, not finished yet, so it neither counts nor breaks anything. */
enum class CareDay { KEPT, MISSED, FREE, OPEN }

/**
 * One state per day from the first tick to today. An item counts only from its own first tick, so adding
 * a medicine later does not spoil earlier days, and a removed one (say, the doctor stopped it) never hurts.
 */
fun careDays(items: List<Item>, entries: List<Entry>, today: Long): List<CareDay> {
    val care = items.filter { it.active && it.kind == ItemKind.CHECK }
    val masks = entries.groupBy { it.itemId }.mapValues { (_, list) -> list.associate { it.day to it.value.toInt() } }
    val first = care.mapNotNull { item -> masks[item.id]?.keys?.min()?.let { item.id to it } }.toMap()
    val start = first.values.minOrNull() ?: return emptyList()
    return (start..today).map { day ->
        val results = care.mapNotNull { item ->
            val since = first[item.id] ?: Long.MAX_VALUE
            val ticked = masks[item.id]?.keys.orEmpty()
            if (item.weekly > 0) {
                // A weekly goal is judged on Sunday, and not in the week it was started part-way through.
                val short = day == weekStart(day) + 6 && since <= weekStart(day) && weekCount(day, ticked) < item.weekly
                if (short) false else true.takeIf { day in ticked }
            } else if (item.due(day, ticked) == Due.YES && (day == today || day >= since)) item.isComplete(masks[item.id]?.get(day) ?: 0)
            else null
        }
        when {
            results.isEmpty() -> CareDay.FREE
            results.all { it } -> CareDay.KEPT
            day == today -> CareDay.OPEN
            else -> CareDay.MISSED
        }
    }
}

class CareStreak(val current: Int, val best: Int)

/** Counts kept days. One miss in any seven days is forgiven; a second one starts the count again. */
fun careStreak(days: List<CareDay>): CareStreak {
    var run = 0
    var best = 0
    var lastMiss = -7
    days.forEachIndexed { i, day ->
        if (day == CareDay.KEPT) { run++; best = maxOf(best, run) }
        if (day == CareDay.MISSED) {
            if (i - lastMiss < 7) run = 0
            lastMiss = i
        }
    }
    return CareStreak(run, best)
}

/** Garden friends, earned by the best streak ever, so a break never takes one away. */
enum class Friend(val label: String, val days: Int) {
    LADYBIRD("Ladybird", 3), BEE("Bee", 7), BUTTERFLY("Butterfly", 14),
    BLUEBIRD("Bluebird", 30), FIREFLIES("Fireflies", 60), GOLDEN("Golden butterfly", 100),
}

/** What happened with one task on one past or present day, in words. Null when it had not been started yet. */
fun dayReport(item: Item, entries: List<Entry>, day: Long, today: Long, time: (Int) -> String): String? {
    val mine = entries.filter { it.itemId == item.id }
    val entry = mine.firstOrNull { it.day == day }
    val first = mine.minOfOrNull { it.day }
    val ticked = mine.map { it.day }.toSet()
    val week = "${weekCount(day, ticked)} of ${item.weekly} this week"
    if (entry == null) return when {
        !item.active || (day != today && (first == null || day < first)) -> null
        item.weekly > 0 -> week
        item.due(day, ticked) == Due.NO -> "Not due"
        day == today -> "Not done yet"
        else -> "Missed"
    }
    val mask = entry.value.toInt()
    // Ticks beyond today's number of times still show, in case the schedule was changed later.
    val slots = maxOf(item.doses(), 32 - Integer.numberOfLeadingZeros(mask))
    return (0 until slots).joinToString(", ") { slot ->
        when {
            mask and (1 shl slot) != 0 -> doneMinute(entry.doneAt, slot)?.let { "done at ${time(it)}" } ?: "done"
            day == today -> "not done yet"
            else -> "missed"
        }
    }.replaceFirstChar { it.uppercase() } + if (item.weekly > 0 && item.active) ". $week" else ""
}
