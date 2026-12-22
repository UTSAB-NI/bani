package app.trackapp

import kotlin.math.abs

enum class Goal(val label: String) { FIT("Stay fit"), LOSE("Lose weight"), BUILD("Build muscle") }

val workoutItem = Item(trackerId = 0, name = "Workout", kind = ItemKind.CHECK, care = Care.WORKOUT, weekly = 3)

val gymItems = listOf(
    workoutItem,
    Item(trackerId = 0, name = "Weight (kg)", kind = ItemKind.NUMBER, care = Care.WEIGHT),
    Item(trackerId = 0, name = "Waist (cm)", kind = ItemKind.NUMBER),
)

val Journey.workout get() = items.firstOrNull { it.care == Care.WORKOUT }
val Journey.weight get() = items.firstOrNull { it.care == Care.WEIGHT && it.active }
val Journey.workouts get() = workout?.let { w -> entries.filter { it.itemId == w.id } }.orEmpty()

/** The unit the user wrote in the weight's name, such as "Weight (lb)". */
val Journey.weightUnit get() = weight?.name?.substringAfter('(', "")?.substringBefore(')')?.trim()?.ifEmpty { null } ?: "kg"

fun Lift.text(unit: String) = "$sets × $reps" + if (weight > 0) ", ${numberText(weight)} $unit" else ""

/** [fit] is muscle and posture from 0 to 1; [size] is body size, 1.3 at the start and 0 when slim. */
enum class Level(val label: String, val workouts: Int, val fit: Float, val size: Float) {
    STARTER("Starter", 0, 0f, 1.3f), MOVER("Mover", 5, 0.2f, 1f), STEADY("Steady", 20, 0.42f, 0.62f),
    STRONG("Strong", 50, 0.64f, 0.3f), ATHLETE("Athlete", 100, 0.84f, 0.08f), LEGEND("Legend", 200, 1f, 0f);

    val next get() = entries.getOrNull(ordinal + 1)
}

fun level(workouts: Int): Level = Level.entries.last { workouts >= it.workouts }

/** Earned by the best run of full weeks ever, so a bad week never takes one away. */
enum class Unlock(val label: String, val weeks: Int) {
    SHOES("New shoes", 2), RACK("Dumbbell rack", 4), DOG("Training dog", 8),
    GYM("Bigger gym", 12), TRACK("Outdoor track", 26), GOLD("Gold outfit", 52),
}

class GymWeeks(val current: Int, val best: Int) {
    val unlocks get() = Unlock.entries.filter { best >= it.weeks }.toSet()
}

/**
 * Full weeks in a row, Monday to Sunday. Rest days never matter, and an unfinished current week does not
 * break the run. A week is judged by the goal its workouts were logged under.
 */
fun gymWeeks(workouts: List<Entry>, today: Long): GymWeeks {
    val full = workouts.filter { it.day <= today }.groupBy { weekStart(it.day) }
        .filterValues { week -> week.size >= week.minOf { it.goal }.coerceAtLeast(1) }.keys
    var run = 0
    var best = 0
    full.sorted().forEach { week ->
        run = if (week - 7 in full) run + 1 else 1
        best = maxOf(best, run)
    }
    var week = weekStart(today)
    var current = if (week in full) 1 else 0
    week -= 7
    while (week in full) { current++; week -= 7 }
    return GymWeeks(current, best)
}

/**
 * The average of a week of weights ending with the newest on or before [day], or of the last three when
 * the user weighs in less often, so one odd reading barely moves it. [weights] is newest first.
 */
fun averageWeight(weights: List<Entry>, day: Long): Double? {
    val past = weights.filter { it.day <= day }
    val newest = past.firstOrNull() ?: return null
    return past.filterIndexed { i, it -> i < 3 || it.day > newest.day - 7 }.map { it.value }.average()
}

/** Change in the average over four weeks, in words that praise neither direction. Null without older data. */
fun weightTrend(weights: List<Entry>, today: Long, unit: String): String? {
    val change = (averageWeight(weights, today) ?: return null) - (averageWeight(weights, today - 28) ?: return null)
    val amount = numberText(Math.round(abs(change) * 10) / 10.0)
    return if (abs(change) < 0.5) "steady" else "${if (change < 0) "down" else "up"} $amount $unit in 4 weeks"
}

class Body(val fit: Float, val size: Float)

private const val START_SIZE = 1.3f

/** Changes a little with every workout. Only [Goal.LOSE] follows the scale, and never beyond the starting size. */
fun body(goal: Goal, workouts: Int, weights: List<Entry>, target: Double?, today: Long): Body {
    val at = level(workouts)
    val next = at.next
    val part = if (next == null) 0f else (workouts - at.workouts).toFloat() / (next.workouts - at.workouts)
    fun mix(pick: (Level) -> Float) = pick(at) + ((next?.let(pick) ?: pick(at)) - pick(at)) * part
    val fit = mix { it.fit }
    val first = weights.lastOrNull()?.value
    val now = averageWeight(weights, today)
    return Body(
        fit,
        when {
            goal == Goal.BUILD -> buildSize(fit)
            goal == Goal.LOSE && target != null && first != null && now != null ->
                if (first <= target) 0f else START_SIZE * ((now - target) / (first - target)).toFloat().coerceIn(0f, 1f)
            else -> mix { it.size }
        },
    )
}

fun buildSize(fit: Float) = -0.05f + 0.17f * fit

/** What the character says. [week] is workouts done this week, out of [goal]. */
fun gymLine(elapsed: Long, total: Int, week: Int, goal: Int, doneToday: Boolean, daysLeft: Int, backupDue: Boolean): String = when {
    elapsed < 0 -> "I'm ready when you are."
    doneToday && backupDue -> "Your photos need a backup: tap the pencil."
    total == 0 -> "Let's do the first one!"
    doneToday && week >= goal -> "Full week done. Rest well."
    doneToday -> "Good work today. Now rest."
    week >= goal -> "This week is full. More is a bonus."
    goal - week > daysLeft -> "Every workout still makes me fitter."
    goal - week == 1 -> "One more makes a full week."
    else -> "${goal - week} more for a full week."
}

/** A plausible body or lifting weight, or null. */
fun parseWeight(text: String): Double? = parseNumber(text)?.takeIf { it > 0 && it < 1000 }
