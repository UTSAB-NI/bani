package app.trackapp

import kotlin.math.min

/** How a plant journey looks. Both looks read the same days, so switching never changes progress. */
enum class Theme(val label: String) { GARDEN("Garden"), FOOTBALL("Football") }

const val SEASON_DAYS = 365

/**
 * One competition, in the order Barcelona plays them. Its [rounds] follow each other and end on season day
 * [last]; every round is [length] days long and needs [wins] won matches.
 */
enum class Cup(val label: String, val last: Int, val length: Int, val wins: Int, val rounds: Int = 1) {
    GAMPER("Joan Gamper", 14, 14, 10),
    SUPER_CUP("UEFA Super Cup", 30, 16, 12),
    SUPERCOPA("Supercopa", 160, 14, 11),
    COPA("Copa del Rey", 255, 19, 14, 5),
    LIGA("La Liga", 290, 290, 232),
    CHAMPIONS("Champions League", 305, 25, 19, 5),
    CLUB_WORLD("Club World Cup", 350, 30, 24),
    WORLD("World Cup", 350, 30, 24),
    BALLON("Ballon d'Or", 365, 365, 300);

    val firstDay get() = last - length * rounds + 1
    val rule get() = if (rounds > 1) "$rounds rounds of $length days, $wins wins in each" else "$wins wins in $length days"
}

/** CLOSED: the UEFA Super Cup is only for the last Champions League winner. */
enum class CupState { AHEAD, OPEN, WON, LOST, CLOSED }

/** [got] counts wins in the current [round], from 0. */
class CupRun(val cup: Cup, val state: CupState, val round: Int = 0, val got: Int = 0, val wonOn: Long? = null)

class Season(val number: Int, val day: Int, val runs: List<CupRun>)

private val roundNames = listOf("Round of 32", "Round of 16", "Quarter-final", "Semi-final", "Final")

fun CupRun.status(seasonStart: Long): String = when (state) {
    CupState.WON -> "Won on day ${wonOn!! - seasonStart + 1}"
    CupState.LOST -> "Not this season"
    CupState.CLOSED -> "Needs last season's Champions League"
    CupState.AHEAD -> "Starts on day ${cup.firstDay}"
    CupState.OPEN -> (if (cup.rounds > 1) "${roundNames[round]}: " else "") + if (got >= cup.wins) "won" else "$got of ${cup.wins} wins"
}

fun cupRun(cup: Cup, seasonStart: Long, wins: Set<Long>, today: Long): CupRun {
    val first = seasonStart + cup.firstDay - 1
    if (today < first) return CupRun(cup, CupState.AHEAD)
    for (round in 0 until cup.rounds) {
        val from = first + round * cup.length
        val to = from + cup.length - 1
        val won = (from..min(to, today)).filter { it in wins }
        val chances = if (today > to) 0 else (to - today).toInt() + if (today in wins) 0 else 1
        when {
            won.size < cup.wins -> return CupRun(cup, if (won.size + chances < cup.wins) CupState.LOST else CupState.OPEN, round, won.size)
            round == cup.rounds - 1 -> return CupRun(cup, CupState.WON, round, won.size, won[cup.wins - 1])
            today <= to -> return CupRun(cup, CupState.OPEN, round, won.size)
        }
    }
    error("every round returns")
}

fun seasonStart(first: Long, number: Int) = first + (number - 1L) * SEASON_DAYS

/** Every season so far, oldest first. [first] is the first matchday. */
fun seasons(first: Long, wins: Set<Long>, today: Long): List<Season> {
    var champion = false
    return (1..((today - first).coerceAtLeast(0) / SEASON_DAYS).toInt() + 1).map { number ->
        val start = seasonStart(first, number)
        val now = min(today, start + SEASON_DAYS - 1)
        // Both world cups come every few years, so they take turns.
        val runs = Cup.entries.filter { it != if (number % 2 == 1) Cup.WORLD else Cup.CLUB_WORLD }.map {
            if (it == Cup.SUPER_CUP && !champion) CupRun(it, CupState.CLOSED) else cupRun(it, start, wins, now)
        }
        champion = runs.any { it.cup == Cup.CHAMPIONS && it.state == CupState.WON }
        Season(number, (now - start).toInt() + 1, runs)
    }
}

/** Days with something logged: a photo, a number or a tick, even of a task removed later. */
private fun Journey.activeDays(): Set<Long> {
    val checks = items.filter { it.kind == ItemKind.CHECK }.map { it.id }.toSet()
    return leafDays + entries.filter { it.itemId in checks }.map { it.day }
}

/** Won matches: all care done, or, on a day with no care due, anything logged. */
fun Journey.matchWins(today: Long, entries: List<Entry> = this.entries): Set<Long> {
    val care = careDays(items, entries, today)
    val from = today - care.size + 1
    return buildSet {
        activeDays().forEach { day -> if (day <= today && (day < from || care[(day - from).toInt()] == CareDay.FREE)) add(day) }
        care.forEachIndexed { i, day -> if (day == CareDay.KEPT) add(from + i) }
    }
}

/** The season starts with the first logged day, so an earlier journey start does not cost any cups. */
fun Journey.firstMatch(today: Long): Long = activeDays().filter { it in tracker.startDay..today }.minOrNull() ?: today

fun trophyKeys(seasons: List<Season>, before: Long = Long.MAX_VALUE): Set<String> =
    seasons.flatMap { s -> s.runs.filter { (it.wonOn ?: Long.MAX_VALUE) < before }.map { "${s.number}:${it.cup}" } }.toSet()

fun String.trophyKeys(): Set<String> = split(',').filter { it.isNotEmpty() }.toSet()

fun trophyCount(keys: Set<String>, cup: Cup) = keys.count { it.substringAfter(':') == cup.name }

/** What the player says before the match is won. [left] tasks are still due today. */
fun matchLine(left: Int, photosLeft: Int, logged: Boolean, won: Boolean, backupDue: Boolean): String = when {
    left > 0 -> "$left left to win today's match."
    photosLeft > 0 && !logged -> if (won) "Match won. One more goal: today's photo." else "Kick-off! Take today's photo."
    photosLeft > 0 -> "Today's photo is in. $photosLeft more to finish the set."
    backupDue && logged -> "All done. Your photos need a backup: tap the pencil."
    logged || won -> "Match won. See you tomorrow."
    else -> "Kick-off! Ready for today?"
}
