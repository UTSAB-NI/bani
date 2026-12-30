package app.trackapp

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Only the [pickable] ones are offered for care tasks; the rest mark what the gym needs. */
enum class Care(val label: String, val pickable: Boolean = true) {
    PILL("Tablet"), VITAMIN("Vitamin"), DROPS("Drops or spray"), INJECTION("Injection"), ROLLER("Derma roller"), WASH("Wash"),
    WATER("Water"), FOOD("Food"), SLEEP("Sleep"), OTHER("Other"),
    WORKOUT("Workout", false), WEIGHT("Weight", false), PHOTO("Photo", false),
}

/** When in the day a task belongs, in order. */
enum class Part(val label: String) { MORNING("Morning"), AFTERNOON("Afternoon"), EVENING("Evening"), ANY("Any time") }

fun partAt(minute: Int) = if (minute < 12 * 60) Part.MORNING else if (minute < 17 * 60) Part.AFTERNOON else Part.EVENING

/** The part of the day it is, or null in the night: a new day has begun, but nobody should take the morning dose yet. */
fun nowPart(minute: Int): Part? = if (minute < LATE_TICKS) null else partAt(minute)

const val EVERY_DAY = 127
const val MAX_TIMES = 6

/** Starting points only. Times are left for the user, who has the prescription. */
val hairCare = listOf(
    Item(trackerId = 0, name = "Minoxidil", kind = ItemKind.CHECK, care = Care.DROPS),
    Item(trackerId = 0, name = "Shampoo", kind = ItemKind.CHECK, care = Care.WASH, days = 0b0001001, weekly = 2),
)

/** The part of the day of a dose: what the user chose for it, or else the one its reminder time falls in. */
fun Item.partOf(slot: Int): Part {
    val time = timeList().getOrNull(slot) ?: return part
    val chosen = parts.split(',').getOrNull(slot)
    return Part.entries.find { it.name == chosen } ?: partAt(time)
}

fun Item.timeList(): List<Int> = times.split(',').mapNotNull { it.toIntOrNull() }.sorted()
/** Ends the current schedule: it held until the day before [end]. A second change on one day adds nothing. */
fun Item.closed(end: Long): String =
    if (pastSchedules().any { it.first >= end }) history else "$history$end|$days|$weekly|$times|$every|$anchor;"

private fun Item.off() = copy(days = 0, weekly = 0, times = "", every = 0)

/** Records that nothing was due since the last stored schedule until [today]. */
fun Item.paused(today: Long): String = off().closed(today)

fun Item.isFinished(today: Long) = endsOn != null && today > endsOn

/** The day the current schedule stops counting if it is replaced [today]: earlier when the item had already ended. */
fun Item.runEnd(today: Long): Long = if (isFinished(today)) endsOn!! + 1 else today

/** The last day of a course of [months] from the first dose. A course that would be over already starts today. */
fun courseEnd(started: Long?, today: Long, months: Long): Long =
    LocalDate.ofEpochDay(started ?: today).plusMonths(months).toEpochDay().takeIf { it >= today }
        ?: LocalDate.ofEpochDay(today).plusMonths(months).toEpochDay()

private fun Item.pastSchedules(): List<Pair<Long, Item>> = history.split(';').filter { it.isNotEmpty() }.map {
    val part = it.split('|')
    // Versions before 2.7 stored only the first four parts.
    part[0].toLong() to copy(
        days = part[1].toInt(), weekly = part[2].toInt(), times = part[3],
        every = part.getOrNull(4)?.toInt() ?: 0, anchor = part.getOrNull(5)?.toLong() ?: 0,
    )
}

/** The item with the schedule it had on a given day; nothing is due from the day it was removed. */
fun Item.byDay(): (Long) -> Item {
    val past = pastSchedules()
    val now = if (active) this else off()
    return { day -> past.firstOrNull { day < it.first }?.second ?: now }
}

/**
 * Today's ticks after the times changed from [old] to [new]. A tick stays with its own time, or goes to a time
 * still open, so a dose already taken is not offered again.
 */
fun Entry.moved(old: List<Int>, new: List<Int>): Entry {
    val slots = 0 until maxOf(new.size, 1)
    val ticked = (0 until MAX_TIMES).filter { value.toInt() and (1 shl it) != 0 }
    val kept = ticked.associateWith { slot -> old.getOrNull(slot)?.let(new::indexOf) ?: -1 }.filterValues { it >= 0 }
    val open = slots.filter { it !in kept.values }.sortedBy { new.getOrNull(it) in old } // new times first
    val moves = kept + ticked.filter { it !in kept }.zip(open)
    return copy(
        value = moves.values.fold(0) { mask, slot -> mask or (1 shl slot) }.toDouble(),
        doneAt = moves.entries.fold("") { text, (from, to) -> withDoneMinute(text, to, doneMinute(doneAt, from)) },
    )
}

fun Item.doses(): Int = timeList().size.coerceAtLeast(1)
fun isDueOn(days: Int, date: LocalDate) = days and (1 shl date.dayOfWeek.value - 1) != 0

/** OPTIONAL: offered today, but a weekly goal can still be met on later days. */
enum class Due { NO, OPTIONAL, YES }

/** The Monday of [day]'s week. */
fun weekStart(day: Long) = day - Math.floorMod(day + 3, 7)
fun weekCount(day: Long, ticked: Set<Long>): Int = (weekStart(day)..weekStart(day) + 6).count { it in ticked }
fun List<Entry>.tickedDays(itemId: Long): Set<Long> = filter { it.itemId == itemId }.map { it.day }.toSet()

/** Whether the item is due on [day]. A tick on [day] itself changes nothing, so finished tasks stay in place. */
const val MONTHLY = -1

private fun isTurn(every: Int, anchor: Long, day: Long): Boolean {
    if (day < anchor) return false
    if (every > 0) return (day - anchor) % every == 0L
    val date = LocalDate.ofEpochDay(day)
    // The 31st falls on the last day of shorter months.
    return date.dayOfMonth == minOf(LocalDate.ofEpochDay(anchor).dayOfMonth, date.lengthOfMonth())
}

fun Item.due(day: Long, ticked: Set<Long>): Due {
    if (isFinished(day)) return Due.NO
    if (weekly == 0 && every != 0) return if (isTurn(every, anchor, day)) Due.YES else Due.NO
    if (weekly == 0) return if (isDueOn(days, LocalDate.ofEpochDay(day))) Due.YES else Due.NO
    val monday = weekStart(day)
    val need = weekly - (monday until day).count { it in ticked }
    val daysLeft = 7 - (day - monday)
    return when {
        need <= 0 -> Due.NO
        daysLeft <= need -> Due.YES
        // It comes back a share of the week after the last time: 7 days for once a week, 3 for twice, 2 for three times.
        (day - 7 / weekly + 1 until day).any { it in ticked } -> Due.NO
        else -> Due.OPTIONAL
    }
}
fun Item.isComplete(mask: Int): Boolean = (1 shl doses()) - 1 and mask == (1 shl doses()) - 1

fun ordinal(slot: Int) = listOf("1st", "2nd", "3rd").getOrNull(slot) ?: "${slot + 1}th"

data class CareTask(val item: Item, val slot: Int) {
    /** Minutes after midnight, or null if this task has no set time. A weekly goal is one task, whatever its reminder. */
    val at: Int? get() = if (item.weekly > 0) null else item.timeList().getOrNull(slot)
    val part: Part get() = item.partOf(slot)
    val key: String get() = "${item.id}:$slot"
    /** Tells the buttons of a task with several times a day apart. */
    val turn: String? get() = if (item.weekly > 0 || item.doses() < 2) null else ordinal(slot)
}

/** Everything to do on a day, one task per dose, earliest first and any time last; weekly goals can wait for the others. All of it shows from midnight. */
fun careTasks(due: List<Item>): List<CareTask> =
    due.flatMap { item -> List(if (item.weekly > 0) 1 else item.doses()) { CareTask(item, it) } }
        .sortedWith(compareBy({ it.part }, { it.item.timeList().getOrNull(it.slot) ?: -1 }, { it.item.weekly > 0 }))

/** Tasks that only open something and stand among the home buttons. Negative ids never meet a real item. */
const val WEIGH_IN = -1L
const val PHOTOS = -2L

/** Every care task that can appear on the home page, due today or not. */
fun Journey.homeCare(today: Long) = items.filter { it.active && it.kind == ItemKind.CHECK && it.care != Care.WORKOUT && !it.isFinished(today) }

/** The home buttons for [care] in automatic order. The gym's weekly jobs come first among the tasks for any time; elsewhere the photo is last. */
fun homeTasks(j: Journey, care: List<Item>): List<CareTask> {
    val gym = j.tracker.kind == Kind.EXERCISE
    val photo = if (j.angles.any { it.active }) Item(PHOTOS, j.tracker.id, "Photo", ItemKind.CHECK, care = Care.PHOTO) else null
    if (!gym) return careTasks(care) + listOfNotNull(photo).map { CareTask(it, 0) }
    val weighIn = if (j.weight != null) Item(WEIGH_IN, j.tracker.id, "Weigh-in", ItemKind.CHECK, care = Care.WEIGHT) else null
    return careTasks(listOfNotNull(weighIn, photo) + care)
}

/** Home buttons on one side of the plant. Smaller screens fit fewer. */
const val PER_SIDE = 3

/** Where the home buttons stand, each side from the top. */
data class Places(val left: List<CareTask>, val right: List<CareTask>) {
    fun moved(task: CareTask, toRight: Boolean, to: Int): Places {
        fun List<CareTask>.with(here: Boolean) = (this - task).let { if (here) it.take(to) + task + it.drop(to) else it }
        return Places(left.with(!toRight), right.with(toRight))
    }

    /** Both sides as "item:dose" keys: "4:0,5:0|4:1". */
    fun layoutText() = left.joinToString(",") { it.key } + "|" + right.joinToString(",") { it.key }
}

/** [layout] is the user's own order, or null for automatic: down the left side, then down the right, a page at a time. */
fun places(all: List<CareTask>, layout: String?): Places {
    if (layout == null) return all.chunked(PER_SIDE * 2).map { it.chunked((it.size + 1) / 2) }
        .let { pages -> Places(pages.flatMap { it[0] }, pages.flatMap { it.getOrElse(1) { emptyList() } }) }
    val byKey = all.associateBy { it.key }
    fun side(text: String) = text.split(',').mapNotNull { byKey[it] }
    val known = Places(side(layout.substringBefore('|')), side(layout.substringAfter('|', "")))
    // Tasks added since go below, on the shorter side.
    return (all - known.left.toSet() - known.right.toSet()).fold(known) { p, task -> if (p.left.size <= p.right.size) p.copy(left = p.left + task) else p.copy(right = p.right + task) }
}

/** The tasks that get a button when only [room] fit: open ones, due now first, still in their given order. */
fun fitting(tasks: List<CareTask>, room: Int, now: Part?, isOpen: (CareTask) -> Boolean): List<CareTask> =
    if (tasks.size <= room) tasks
    else tasks.filter(isOpen).sortedBy { it.part != now }.take(room).toSet().let { fits -> tasks.filter { it in fits } }

/** How much a home button stands out: due in this part of the day, normal (such as one missed earlier), or faded until its time. */
enum class Focus { NOW, NORMAL, LATER }

/** [nowOpen]: something due now is still open, so tasks for any time step back. */
fun CareTask.focus(now: Part?, nowOpen: Boolean): Focus = when {
    part == Part.ANY -> if (nowOpen) Focus.LATER else Focus.NORMAL
    part == now -> Focus.NOW
    now == null || part > now -> Focus.LATER
    else -> Focus.NORMAL
}

/** What the home page says while something due now is open, or null. */
fun nowLine(tasks: List<CareTask>, now: Part?, isOpen: (CareTask) -> Boolean): String? =
    tasks.count { it.part == now && isOpen(it) }.let { if (it == 0) null else "${now?.label}: $it to do." }

/** How many of these items' doses are still to do. */
fun openDoses(due: List<Item>, masks: Map<Long, Int>) = careTasks(due).count { it.isOpen(masks) }

fun CareTask.isOpen(masks: Map<Long, Int>) = (masks[item.id] ?: 0) and (1 shl slot) == 0

/** The first due day after [today], or null if there is none in the next two months. Not for weekly goals. */
fun Item.nextDue(today: Long): Long? = (today + 1..today + 62).firstOrNull { due(it, emptySet()) == Due.YES }

/** For how many days after [today] the doses left will last, or null if that is unknown, far off, or after the course ends. */
fun Item.supplyDays(today: Long): Int? {
    var left = stock ?: return null
    if (weekly > 0) return (left * 7 / weekly).takeIf { it <= 60 && !isFinished(today + it + 1) }
    for (day in 1..60) {
        if (due(today + day, emptySet()) == Due.YES) left -= doses()
        if (left < 0) return day - 1
    }
    return null
}

/**
 * The next moment after [now] at [minutes] past midnight on a due day, or null if none is near. A weekly goal
 * rings daily and decides then, because it depends on the ticks until that day.
 */
fun Item.nextDose(now: LocalDateTime, minutes: Int): LocalDateTime? =
    (0L..62L).map { now.toLocalDate().plusDays(it).atTime(minutes / 60, minutes % 60) }
        .firstOrNull {
            val day = it.toLocalDate().toEpochDay()
            it > now && if (weekly > 0) !isFinished(day) else due(day, emptySet()) == Due.YES
        }

private const val DAY_MINUTES = 1440
private const val EARLY = 180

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
 * a medicine later does not spoil earlier days. A removed one counts until the day it was removed; if that day
 * is unknown (removed before 2.6), it does not count at all.
 */
fun careDays(items: List<Item>, entries: List<Entry>, today: Long): List<CareDay> {
    val care = items.filter { (it.active || it.history.isNotEmpty()) && it.kind == ItemKind.CHECK }
    val masks = entries.groupBy { it.itemId }.mapValues { (_, list) -> list.associate { it.day to it.value.toInt() } }
    val first = care.mapNotNull { item -> masks[item.id]?.keys?.min()?.let { item.id to it } }.toMap()
    val start = first.values.minOrNull() ?: return emptyList()
    val plans = care.associate { it.id to it.byDay() }
    return (start..today).map { day ->
        val results = care.mapNotNull { now ->
            if (now.isFinished(day)) return@mapNotNull null
            val plan = plans.getValue(now.id)
            val item = plan(day)
            val since = first[item.id] ?: Long.MAX_VALUE
            val ticked = masks[item.id]?.keys.orEmpty()
            if (item.weekly > 0) {
                // A weekly goal is judged on Sunday, and not in the week it was started or raised part-way through.
                val monday = weekStart(day)
                val short = day == monday + 6 && since <= monday && weekCount(day, ticked) < minOf(item.weekly, plan(monday).weekly)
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

/** Until this many minutes after midnight, yesterday's care can still be ticked, for a dose taken just before bed. */
const val LATE_TICKS = 180

/**
 * Yesterday's tasks while they can still be ticked, done ones included. Like the streak, an item counts from its own first
 * tick. [optional] adds weekly goals that did not have to be done yesterday but may have been.
 */
fun lateTasks(items: List<Item>, entries: List<Entry>, today: Long, minute: Int, optional: Boolean = false): List<CareTask> {
    if (minute >= LATE_TICKS) return emptyList()
    val day = today - 1
    return careTasks(items.filter { it.active && it.kind == ItemKind.CHECK && !it.isFinished(day) }.mapNotNull { item ->
        val ticked = entries.tickedDays(item.id)
        val then = item.byDay()(day)
        val due = then.due(day, ticked)
        then.takeIf { ticked.any { it <= day } && (due == Due.YES || optional && due == Due.OPTIONAL) }
    })
}

fun List<Entry>.masksOn(day: Long): Map<Long, Int> = filter { it.day == day }.associate { it.itemId to it.value.toInt() }

/** What the home page says while yesterday has open tasks, or null. */
fun lateLine(items: List<Item>, entries: List<Entry>, today: Long, minute: Int): String? {
    val masks = entries.masksOn(today - 1)
    val left = lateTasks(items, entries, today, minute).count { it.isOpen(masks) }
    return if (left == 0) null else "${counted(left, "task")} not ticked yesterday."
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
    val plan = item.byDay()(day)
    val week = "${weekCount(day, ticked)} of ${plan.weekly} this week"
    if (entry == null) return when {
        (!item.active && plan.days == 0 && plan.weekly == 0) || item.isFinished(day) || (day != today && (first == null || day < first)) -> null
        plan.weekly > 0 -> week
        plan.due(day, ticked) == Due.NO -> "Not due"
        day == today -> "Not done yet"
        else -> "Missed"
    }
    val mask = entry.value.toInt()
    // Ticks beyond today's number of times still show, in case the schedule was changed later.
    val slots = maxOf(if (item.history.isEmpty()) item.doses() else plan.doses(), 32 - Integer.numberOfLeadingZeros(mask))
    return (0 until slots).joinToString(", ") { slot ->
        when {
            mask and (1 shl slot) != 0 -> doneMinute(entry.doneAt, slot)?.let { "done at ${time(it)}" } ?: "done"
            day == today -> "not done yet"
            else -> "missed"
        }
    }.replaceFirstChar { it.uppercase() } + if (plan.weekly > 0 && item.active) ". $week" else ""
}

/** Doses done out of those due. [missedMost] is the time of day missed more often than any other, if there is one. */
class CareStat(val done: Int, val due: Int, val missedMost: Int?) {
    val percent get() = done * 100 / due
}

/** How regularly [item] was done from [from] on, counted from its first tick. Today counts only once done. Null without data. */
fun careStat(item: Item, entries: List<Entry>, from: Long, today: Long): CareStat? {
    val masks = entries.filter { it.itemId == item.id }.associate { it.day to it.value.toInt() }
    val first = masks.keys.minOrNull() ?: return null
    val plan = item.byDay()
    var done = 0
    var due = 0
    val missed = IntArray(MAX_TIMES)
    for (day in maxOf(from, first)..today) {
        if (item.isFinished(day)) break
        val then = plan(day)
        if (then.weekly > 0) {
            val monday = weekStart(day)
            if (day != monday + 6 || day == today || first > monday) continue // judged when the week is over
            val goal = minOf(then.weekly, plan(monday).weekly)
            due += goal
            done += minOf(goal, weekCount(day, masks.keys))
        } else if (then.due(day, emptySet()) == Due.YES) for (slot in 0 until then.doses()) {
            val taken = (masks[day] ?: 0) and (1 shl slot) != 0
            if (taken) done++ else if (day < today) missed[slot]++
            if (taken || day < today) due++
        }
    }
    val most = missed.max()
    return if (due == 0) null else CareStat(done, due, missed.indexOf(most).takeIf { most > 0 && item.doses() > 1 && missed.count { it == most } == 1 })
}

/** A schedule in words, such as "Every 2 weeks at 8:00 AM". */
fun scheduleText(item: Item, time: (Int) -> String): String = when {
    item.weekly > 0 -> if (item.weekly == 1) "Once a week" else "${item.weekly} times a week"
    item.every == MONTHLY -> "Once a month"
    item.every > 0 && item.every % 7 == 0 -> if (item.every == 7) "Every week" else "Every ${item.every / 7} weeks"
    item.every > 0 -> "Every ${item.every} days"
    item.days == EVERY_DAY -> "Every day"
    else -> DayOfWeek.entries.filter { item.days and (1 shl it.value - 1) != 0 }.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
} + if (item.times.isEmpty()) "" else item.timeList().joinToString(", ", " at ") { time(it) }

/** Appointments of today and tomorrow, in one line for the home page. */
fun visitLine(visits: List<Visit>, today: Long, time: (Int) -> String): String? =
    visits.filter { it.day in today..today + 1 }.minWithOrNull(compareBy({ it.day }, { it.minute ?: 0 }))
        ?.let { "${it.title} ${if (it.day == today) "today" else "tomorrow"}${it.minute?.let { m -> " at ${time(m)}" }.orEmpty()}." }

fun Note.tagList(): List<String> = tags.split(',').filter { it.isNotEmpty() }
