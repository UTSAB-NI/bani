package app.trackapp

/** WEIGHT is no longer offered; older journeys keep it until moved to EXERCISE. */
enum class Kind { HAIR, WEIGHT, CUSTOM, EXERCISE }

const val LETTER_DAY = 180
const val WEEK_GOAL = 5

class Chapter(val name: String, val firstDay: Int, val about: String)

private val chapterDays = listOf(0, 7, 56, 182)

fun chapters(kind: Kind): List<Chapter> {
    val text = if (kind == Kind.HAIR) listOf(
        "Baseline" to "Week 1. These photos are what you will compare everything with.",
        "The shedding phase" to "Weeks 2 to 8. Some people shed more at first.",
        "The patience phase" to "Weeks 9 to 26. Change is slow and hard to see day to day.",
        "The reveal" to "Week 27 onward. Compare with your baseline.",
    ) else listOf(
        "First steps" to "Week 1. These photos are your baseline.",
        "Finding a rhythm" to "Weeks 2 to 8. Showing up is the whole job.",
        "Going steady" to "Weeks 9 to 26. Small changes are adding up.",
        "The long view" to "Week 27 onward. Look how far back it goes.",
    )
    return text.zip(chapterDays) { (name, about), day -> Chapter(name, day, about) }
}

/** [elapsed] is days since the start, 0 on the first day. */
fun chapterIndex(elapsed: Long): Int = chapterDays.indexOfLast { elapsed >= it }.coerceAtLeast(0)

/** One leaf per logged day. Missed days never take leaves away. */
fun growth(days: Set<Long>, start: Long, today: Long): Int = days.count { it in start..today }

private val stages = listOf(0 to "Seed", 1 to "Sprout", 5 to "Seedling", 20 to "Sapling", 60 to "Young tree", 150 to "Tree", 300 to "Grand tree")

/** The same milestones as a football career. */
private val career = listOf("Academy kid", "Youth team", "B team", "First team", "Starter", "Captain", "Legend")

val stageDays = stages.map { it.first }
fun stageIndex(growth: Int): Int = stages.indexOfLast { growth >= it.first }.coerceAtLeast(0)
fun stageName(index: Int, theme: Theme = Theme.GARDEN): String = if (theme == Theme.FOOTBALL) career[index] else stages[index].second
fun stage(growth: Int, theme: Theme = Theme.GARDEN): String = stageName(stageIndex(growth), theme)

/** Leaves still needed for the next stage, with its name, or null at the last stage. */
fun nextStage(growth: Int, theme: Theme = Theme.GARDEN): Pair<Int, String>? =
    stages.indexOfFirst { it.first > growth }.takeIf { it >= 0 }?.let { stages[it].first - growth to stageName(it, theme) }

/** Journey weeks in a row that reached [WEEK_GOAL]. An unfinished current week does not break it. */
fun weekStreak(days: Set<Long>, start: Long, today: Long): Int {
    if (today < start) return 0
    val current = (today - start) / 7
    fun met(week: Long) = (0L..6L).count { start + week * 7 + it in days } >= WEEK_GOAL
    var streak = if (met(current)) 1 else 0
    var week = current - 1
    while (week >= 0 && met(week)) { streak++; week-- }
    return streak
}

class Badge(val name: String, val how: String, val petals: Int, val earned: Boolean)

fun badges(days: Set<Long>, photoCount: Int, fullSet: Boolean, streak: Int) = listOf(
    Badge("First photo", "Take one photo", 4, photoCount >= 1),
    Badge("Full set", "Every angle in one day", 5, fullSet),
    Badge("Seven leaves", "Log 7 days", 6, days.size >= 7),
    Badge("Thirty photos", "Take 30 photos", 8, photoCount >= 30),
    Badge("Steady month", "4 good weeks in a row", 10, streak >= 4),
    Badge("Welcome back", "Return after a week away", 7, days.sorted().zipWithNext().any { (a, b) -> b - a >= 7 }),
)

/** What the pot says. */
fun potLine(kind: Kind, elapsed: Long, doneToday: Int, angles: Int, leafToday: Boolean, backupDue: Boolean): String = when {
    elapsed < 0 -> "I'm ready when you are."
    leafToday && doneToday >= angles && backupDue -> "All done. Your photos need a backup: tap the pencil."
    leafToday && doneToday >= angles -> "All done for today. See you tomorrow."
    doneToday > 0 -> "Today's leaf is in. ${angles - doneToday} more to finish the set."
    leafToday -> "Today's leaf is in. Photos are next."
    elapsed == 0L && angles > 0 -> "Let's take your first photos."
    kind == Kind.HAIR && chapterIndex(elapsed) == 1 -> "Shedding can happen in these weeks. A photo is all I need."
    else -> "Ready for today's leaf?"
}

/** Accepts a comma or a point as the decimal mark. */
fun parseNumber(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

fun numberText(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
