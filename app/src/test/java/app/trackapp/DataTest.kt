package app.trackapp

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataTest {
    @Test fun journeyLabelCountsFromStartDay() {
        assertEquals("Before start", journeyLabel(100, 99))
        assertEquals("Week 1, day 1", journeyLabel(100, 100))
        assertEquals("Week 1, day 7", journeyLabel(100, 106))
        assertEquals("Week 2, day 8", journeyLabel(100, 107))
    }

    @Test fun exifDateKeepsItsLocalDay() {
        val zone = ZoneId.of("Asia/Kathmandu")
        val millis = parseExifDate("2026:12:22 00:10:00", zone)!!
        assertEquals(LocalDate.of(2026, 12, 22).toEpochDay(), dayOf(millis, zone))
        assertNull(parseExifDate("0000:00:00 00:00:00", zone))
        assertNull(parseExifDate("", zone))
    }

    @Test fun nextAngleSkipsDoneAndWraps() {
        val angles = listOf(1L, 2L, 3L)
        assertEquals(3L, nextAngle(angles, 1, setOf(1, 2)))
        assertEquals(1L, nextAngle(angles, 3, setOf(3)))
        assertNull(nextAngle(angles, 2, setOf(1, 2, 3)))
    }

    @Test fun growthCountsDistinctDaysSinceStart() {
        assertEquals(2, growth(setOf(98, 100, 103), start = 100, today = 105))
    }

    @Test fun streakNeedsFiveDaysAndForgivesTheCurrentWeek() {
        val twoFullWeeks = (0L..4L).toSet() + (7L..11L)
        assertEquals(2, weekStreak(twoFullWeeks, start = 0, today = 15))
        assertEquals(3, weekStreak(twoFullWeeks + (14L..18L), start = 0, today = 18))
        assertEquals(0, weekStreak(twoFullWeeks, start = 0, today = 22))
        assertEquals(0, weekStreak(emptySet(), start = 10, today = 5))
    }

    @Test fun chaptersFollowTheWeek() {
        assertEquals(0, chapterIndex(0))
        assertEquals(1, chapterIndex(7))
        assertEquals(2, chapterIndex(56))
        assertEquals(3, chapterIndex(182))
    }

    @Test fun comebackNeedsAWeekAway() {
        fun earned(days: Set<Long>) = badges(days, photoCount = days.size, fullSet = false, streak = 0)
            .first { it.name == "Welcome back" }.earned
        assertEquals(false, earned(setOf(1, 7)))
        assertEquals(true, earned(setOf(1, 8)))
    }

    @Test fun cameraSetupSurvivesSavingAndBadData() {
        val setup = CameraSetup(front = true, flash = Flash.ON, zoom = 2, timer = 10, ghost = Ghost.LAST)
        assertEquals(setup, CameraSetup.decode(setup.encode()))
        assertEquals(CameraSetup(), CameraSetup.decode(null))
        assertEquals(CameraSetup(), CameraSetup.decode("true,NOPE,2"))
    }

    @Test fun frontCameraNeverUsesSteadyLight() {
        assertEquals(Flash.ON, CameraSetup(flash = Flash.LIGHT).flipped().flash)
        assertEquals(Flash.OFF, CameraSetup(front = true, flash = Flash.ON).nextFlash().flash)
    }

    @Test fun numbersAcceptCommaAndRejectJunk() {
        assertEquals(72.5, parseNumber(" 72,5 ")!!, 0.0)
        assertNull(parseNumber("72kg"))
        assertNull(parseNumber("NaN"))
        assertEquals("72", numberText(72.0))
    }

    @Test fun reminderMovesToTomorrowOncePassed() {
        val now = LocalDateTime.of(2026, 12, 31, 20, 0)
        assertEquals(LocalDateTime.of(2026, 12, 31, 20, 1), nextReminder(now, 1201))
        assertEquals(LocalDateTime.of(2027, 1, 1, 20, 0), nextReminder(now, 1200))
    }

    @Test fun backupFilesStayWithinTheLimit() {
        assertEquals(listOf(listOf(4L, 5L), listOf(6L), listOf(12L), listOf(1L)), groupsUpTo(10, listOf(4L, 5L, 6L, 12L, 1L)) { it })
        assertEquals(listOf(emptyList<Long>()), groupsUpTo(10, emptyList<Long>()) { it }) // the records are still sent
    }

    @Test fun backupProgressNeverClaimsToBeDoneEarly() {
        val shown = mutableListOf<Int>()
        val meter = Meter(200) { shown += it }
        listOf(50, 50, 100, 10).forEach(meter::add)
        assertEquals(listOf(25, 50, 99, 99), shown)
        Meter(0) { assertEquals(0, it) }.add(5)
    }

    @Test fun onlyAMissingMessageCountsAsDeleted() {
        assertTrue(isDeleted("Bad Request: message to edit not found"))
        assertTrue(isDeleted("Bad Request: MESSAGE_ID_INVALID"))
        assertFalse(isDeleted("Bad Request: message is not modified: specified new message content is the same"))
        assertFalse(isDeleted("Bad Request: chat not found"))
    }

    @Test fun yesterdayCanBeTickedUntilThree() {
        val monday = LocalDate.of(2026, 12, 21).toEpochDay()
        val twice = Item(id = 1, trackerId = 1, name = "Minoxidil", kind = ItemKind.CHECK, times = "480,1260")
        val wash = Item(id = 2, trackerId = 1, name = "Shampoo", kind = ItemKind.CHECK, weekly = 2)
        val new = Item(id = 3, trackerId = 1, name = "Vitamin D", kind = ItemKind.CHECK)
        val ended = new.copy(id = 4, endsOn = monday)
        val items = listOf(twice, wash, new, ended)
        val before = listOf(Entry(1, monday, 3.0), Entry(1, monday + 2, 1.0), Entry(2, monday - 7, 1.0), Entry(4, monday, 1.0))
        val today = monday + 3
        fun open(minute: Int, entries: List<Entry> = before) = lateTasks(items, entries, today, minute).filter { it.isOpen(entries.masksOn(today - 1)) }
        // Only the evening dose: the new item has no tick yet, the ended one is over, and the wash could still wait.
        assertEquals(listOf(1L to 1), open(0).map { it.item.id to it.slot })
        assertEquals(1, open(LATE_TICKS - 1).size)
        assertEquals(0, open(LATE_TICKS).size)
        assertEquals("1 task not ticked yesterday.", lateLine(items, before, today, 9))
        assertTrue(lateTasks(items, before, today, 9, optional = true).any { it.item.id == 2L })
        // The late tick mends the streak.
        val after = before.filterNot { it.day == today - 1 } + Entry(1, today - 1, 3.0)
        assertNull(lateLine(items, after, today, 9))
        assertEquals(CareDay.MISSED, careDays(listOf(twice), before, today)[2])
        assertEquals(CareDay.KEPT, careDays(listOf(twice), after, today)[2])
        // On Monday the wash that had to be done by Sunday is offered too.
        assertTrue(lateTasks(items, before, monday + 7, 9).any { it.item.id == 2L })
    }

    @Test fun backupWaitsUntilItIsDue() {
        val now = LocalDateTime.of(2026, 12, 31, 23, 0)
        val today = now.toLocalDate().toEpochDay()
        assertEquals(0, backupWait(null, 15, now))
        assertEquals(0, backupWait(today - 15, 15, now))
        assertEquals(0, backupWait(today - 40, 15, now))
        assertEquals(3_600_000, backupWait(today - 14, 15, now))
    }

    @Test fun backupIgnoresUnsafeEntries() {
        val work = File("w"); val photos = File("w/photos")
        assertEquals(File("w/track.db"), backupTarget("track.db", work, photos))
        assertEquals(File("w/photos/a-1.jpg"), backupTarget("photos/a-1.jpg", work, photos))
        assertNull(backupTarget("photos/../../x.jpg", work, photos))
        assertNull(backupTarget("../track.db", work, photos))
    }

    private fun care(times: String = "", days: Int = EVERY_DAY) =
        Item(id = 1, trackerId = 1, name = "x", kind = ItemKind.CHECK, times = times, days = days)

    @Test fun weeklyDoseSkipsToTheNextChosenDay() {
        val tuesday = LocalDateTime.of(2026, 12, 22, 9, 0)
        val monThu = 0b0001001
        assertEquals(LocalDateTime.of(2026, 12, 24, 8, 0), care(days = monThu).nextDose(tuesday, 480))
        assertEquals(LocalDateTime.of(2026, 12, 23, 8, 0), care().nextDose(tuesday, 480))
        // Only Tuesday, already past: a full week later.
        assertEquals(LocalDateTime.of(2026, 12, 29, 8, 0), care(days = 0b0000010).nextDose(tuesday, 480))
        assertNull(care(days = 0).nextDose(tuesday, 480))
    }

    @Test fun everyDoseIsOfferedAllDay() {
        val twice = care("480,1260").copy(id = 1) // 8:00 and 21:00
        val pill = care("540").copy(id = 2)
        val any = care().copy(id = 3)
        val wash = care("600,700").copy(id = 4, weekly = 2)
        val all = careTasks(listOf(twice, pill, any, wash))
        assertEquals(listOf(1L to 0, 2L to 0, 4L to 0, 1L to 1, 3L to 0), all.map { it.item.id to it.slot })
        // A tick closes only its own dose.
        assertEquals(listOf(2L to 0, 4L to 0, 1L to 1, 3L to 0), all.filter { it.isOpen(mapOf(1L to 1)) }.map { it.item.id to it.slot })
        assertEquals("2 left to win today's match.", matchLine(2, 1, false, false, false))
    }

    @Test fun aChosenPartOfTheDayWinsOverTheReminderTime() {
        val twice = care("480,1260") // 8:00 and 21:00
        assertEquals(listOf(Part.MORNING, Part.EVENING), (0..1).map { twice.partOf(it) })
        assertEquals(listOf(Part.MORNING, Part.ANY), (0..1).map { twice.copy(parts = ",ANY").partOf(it) })
        assertEquals(listOf(Part.AFTERNOON, Part.EVENING), (0..1).map { twice.copy(parts = "AFTERNOON,").partOf(it) })
        assertEquals(Part.EVENING, care().copy(part = Part.EVENING, parts = "MORNING").partOf(0)) // no time: only [Item.part] counts
    }

    @Test fun homeButtonsStandWhereTheUserPutThem() {
        fun keys(p: Places) = p.layoutText()
        val twice = care("480,1260").copy(id = 1)
        val tasks = careTasks(listOf(twice) + (2L..4L).map { care().copy(id = it) }) // 1:0, 1:1, 2:0, 3:0, 4:0
        assertEquals("1:0,1:1,2:0|3:0,4:0", keys(places(tasks, null)))
        val many = careTasks((1L..8L).map { care().copy(id = it) })
        assertEquals("1:0,2:0,3:0,7:0|4:0,5:0,6:0,8:0", keys(places(many, null))) // what fits first comes first
        assertEquals("1:0|", keys(places(tasks.take(1), null)))
        assertEquals("|", keys(places(emptyList(), null)))
        // Both doses on their own side; an unknown task is skipped and new ones go to the shorter side.
        assertEquals("1:1,3:0,4:0|1:0,2:0", keys(places(tasks, "1:1|1:0,9:0,2:0")))
        val own = places(tasks, "1:1,3:0|1:0,2:0,4:0")
        assertEquals("1:1|1:0,3:0,2:0,4:0", keys(own.moved(tasks.first { it.key == "3:0" }, toRight = true, to = 1)))
        assertEquals("3:0,1:1|1:0,2:0,4:0", keys(own.moved(tasks.first { it.key == "3:0" }, toRight = false, to = 0)))
        assertEquals(own, places(tasks, keys(own)))
    }

    @Test fun whenRoomIsShortWhatIsDueNowComesFirst() {
        val tasks = careTasks((1L..4L).map { care().copy(id = it) } + care().copy(id = 5, part = Part.EVENING)).sortedBy { it.item.id }
        fun ids(room: Int, now: Part?, done: Set<Long> = emptySet()) = fitting(tasks, room, now) { it.item.id !in done }.map { it.item.id }
        assertEquals(listOf(1L, 2L, 5L), ids(3, Part.EVENING))
        assertEquals(listOf(1L, 2L, 3L), ids(3, Part.MORNING))
        assertEquals(listOf(2L, 3L, 4L), ids(3, Part.MORNING, done = setOf(1L)))
        assertEquals(5, ids(5, null, done = setOf(1L)).size) // with room for all, a finished one keeps its spot
    }

    @Test fun homeHighlightsWhatIsDueInThisPartOfTheDay() {
        val twice = care("480,1260").copy(id = 1) // 8:00 and 21:00
        val noon = care().copy(id = 2, part = Part.AFTERNOON)
        val any = care().copy(id = 3)
        val tasks = careTasks(listOf(any, noon, twice))
        assertEquals(listOf(Part.MORNING, Part.AFTERNOON, Part.EVENING, Part.ANY), tasks.map { it.part })
        fun at(hour: Int, masks: Map<Long, Int> = emptyMap()): List<Focus> {
            val now = nowPart(hour * 60)
            return tasks.map { it.focus(now, tasks.any { t -> t.part == now && t.isOpen(masks) }) }
        }
        val n = Focus.NOW; val o = Focus.NORMAL; val l = Focus.LATER
        assertEquals(listOf(n, l, l, l), at(8))
        assertEquals(listOf(n, l, l, o), at(8, mapOf(1L to 1))) // the morning is done, so any time comes forward
        assertEquals(listOf(o, n, l, l), at(12)) // a missed morning dose stays, without the glow
        assertEquals(listOf(o, o, n, l), at(17))
        assertEquals(listOf(l, l, l, o), at(1)) // after midnight nothing asks for the morning dose yet
        assertEquals("Morning: 1 to do.", nowLine(tasks, nowPart(480)) { true })
        assertNull(nowLine(tasks, null) { true })
    }

    @Test fun completeNeedsEveryDose() {
        assertEquals(false, care("480,1260").isComplete(1))
        assertEquals(true, care("480,1260").isComplete(3))
        assertEquals(true, care().isComplete(1))
    }

    private fun streak(pattern: String) = careStreak(pattern.map {
        when (it) { 'k' -> CareDay.KEPT; 'm' -> CareDay.MISSED; 'f' -> CareDay.FREE; else -> CareDay.OPEN }
    }).let { it.current to it.best }

    @Test fun careStreakForgivesOneMissAWeek() {
        assertEquals(0 to 0, streak(""))
        assertEquals(3 to 3, streak("kkko")) // today unfinished changes nothing
        assertEquals(4 to 4, streak("kkfkk")) // a day with nothing due is neutral
        assertEquals(5 to 5, streak("kkkmkk"))
        assertEquals(1 to 3, streak("kkkmmk")) // two misses in a week start again, best stays
        assertEquals(7 to 7, streak("mkkkkkkmk")) // misses seven days apart are both forgiven
    }

    @Test fun careDaysRespectScheduleAndLateAdditions() {
        val monday = LocalDate.of(2026, 12, 21).toEpochDay()
        val daily = care().copy(id = 1)
        val wash = care(days = 0b0001001).copy(id = 2) // Monday and Thursday
        val added = care().copy(id = 3)
        val entries = (0L..3L).map { Entry(1, monday + it, 1.0) } + Entry(2, monday, 1.0) + Entry(3, monday + 2, 1.0)
        // Tuesday has no wash due and the later medicine not started; Thursday lacks the wash and the later medicine.
        assertEquals(
            listOf(CareDay.KEPT, CareDay.KEPT, CareDay.KEPT, CareDay.MISSED, CareDay.OPEN),
            careDays(listOf(daily, wash, added), entries, monday + 4),
        )
        assertEquals(CareDay.KEPT, careDays(listOf(daily, wash.copy(active = false), added.copy(active = false)), entries, monday + 4)[3])
    }

    @Test fun doneTimesAreKeptPerDose() {
        val evening = withDoneMinute("", 1, 1265)
        assertNull(doneMinute(evening, 0))
        assertEquals(1265, doneMinute(evening, 1))
        val both = withDoneMinute(evening, 0, 485)
        assertEquals(listOf(485, 1265), listOf(doneMinute(both, 0), doneMinute(both, 1)))
        assertNull(doneMinute(withDoneMinute(both, 0, null), 0))
    }

    @Test fun dayReportTellsWhatHappened() {
        val monday = LocalDate.of(2026, 12, 21).toEpochDay()
        val twice = care("480,1260")
        val entries = listOf(Entry(1, monday, 1.0, "485"), Entry(1, monday + 3, 3.0, "480,1262"))
        fun report(item: Item, day: Long) = dayReport(item, entries, day, monday + 4) { "$it" }
        assertEquals("Done at 485, missed", report(twice, monday))
        assertEquals("Missed", report(twice, monday + 1))
        assertEquals("Done at 480, done at 1262", report(twice, monday + 3))
        assertEquals("Not done yet", report(twice, monday + 4))
        assertNull(report(twice, monday - 1)) // before the first tick
        assertEquals("Not due", report(care(days = 1), monday + 1))
        assertNull(report(twice.copy(active = false), monday + 1)) // removed: only its real entries show
        assertEquals("Done at 485", report(care().copy(active = false), monday))
    }

    @Test fun nudgesRepeatEveryHalfHourUntilTheWindowEnds() {
        fun at(h: Int, m: Int) = LocalDateTime.of(2026, 12, 22, h, m)
        assertNull(nextNudge(at(7, 59), 480, 30)) // not due yet
        assertEquals(at(8, 30), nextNudge(at(8, 0), 480, 30))
        assertEquals(at(9, 0), nextNudge(at(8, 30), 480, 30))
        assertEquals(at(12, 30), nextNudge(at(12, 10), 480, 30)) // phone was off
        assertEquals(at(23, 30), nextNudge(at(23, 0), 1260, 30))
        assertNull(nextNudge(at(23, 30), 1260, 30)) // never past midnight
        val twice = listOf(480, 1260)
        assertEquals(1080, nudgeEnd(twice, 0)) // the 8:00 dose stops at 18:00, before the 21:00 one
        assertEquals(1440, nudgeEnd(twice, 1))
        assertNull(nextNudge(at(17, 30), 480, 30, nudgeEnd(twice, 0)))
        assertEquals(540, nudgeEnd(listOf(480, 600), 0)) // close times: halfway
        assertEquals(at(10, 0), nextNudge(at(8, 10), 480, 120))
        assertNull(nextNudge(at(8, 10), 480, 0)) // repeats off
    }

    private val monday = LocalDate.of(2026, 12, 21).toEpochDay()
    private val wash = care().copy(id = 2, weekly = 2)

    @Test fun weeklyGoalIsOfferedUntilMetAndUrgentWhenDaysRunOut() {
        fun week(vararg done: Int) = (0L..6L).map { wash.due(monday + it, done.map { d -> monday + d }.toSet()) }
        val n = Due.NO; val o = Due.OPTIONAL; val y = Due.YES
        assertEquals(listOf(o, o, o, o, o, y, y), week())
        assertEquals(listOf(o, o, n, n, o, o, y), week(1)) // back after three days, last chance on Sunday
        assertEquals(listOf(o, n, n, o, n, n, n), week(0, 3))
        assertEquals(listOf(o, o, o, o, o, y, y), week(5)) // washed Saturday: Sunday is still needed, no rest
        // The wait runs on into the next week, whose count starts from zero.
        assertEquals(listOf(n, o), listOf(7L, 8L).map { wash.due(monday + it, setOf(monday + 5)) })
        assertEquals(listOf(n, o), listOf(1L, 2L).map { wash.copy(weekly = 3).due(monday + it, setOf(monday)) })
        assertEquals(o, wash.copy(weekly = 4).due(monday + 1, setOf(monday)))
    }

    @Test fun onceAWeekComesBackSevenDaysLater() {
        val vitamin = care().copy(weekly = 1)
        fun shown(ticks: Set<Long>, days: LongRange) = days.filter { vitamin.due(monday + it, ticks) != Due.NO }
        // Taken on Wednesday: hidden until the next Wednesday, then shown until it is taken.
        assertEquals((9L..13L).toList(), shown(setOf(monday + 2), 3L..13L))
        assertEquals(Due.YES, vitamin.due(monday + 13, setOf(monday + 2)))
        // Taken two days late: the next seven days count from then.
        assertEquals(listOf(18L), shown(setOf(monday + 2, monday + 11), 12L..18L))
        // Missed the whole week: still offered on Monday.
        assertEquals(Due.OPTIONAL, vitamin.due(monday + 14, setOf(monday + 2)))
    }

    @Test fun shortWeekIsOneMissOnSunday() {
        val daily = care().copy(id = 1)
        fun days(vararg washes: Int, today: Int = 14) = careDays(
            listOf(daily, wash), (0L..13L).map { Entry(1, monday + it, 1.0) } + washes.map { Entry(2, monday + it, 1.0) }, monday + today,
        )
        assertEquals(List(14) { CareDay.KEPT }, days(0, 3, 8, 12).take(14)) // any days will do
        val short = days(0, 3, 8)
        assertEquals(listOf(13), short.indices.filter { short[it] == CareDay.MISSED })
        assertEquals(13, careStreak(short).current) // forgiven
        assertEquals(CareDay.OPEN, days(0, 3, 8, today = 13).last()) // Sunday is not over yet
        assertEquals(CareDay.KEPT, days(5, 8, 10)[6]) // the first week began part-way
    }

    @Test fun changingAScheduleNeverRewritesPastDays() {
        val once = care("480")
        val log = (0L..9L).map { Entry(1, monday + it, 1.0) }
        val today = monday + 10
        val twice = once.copy(times = "480,1260", history = once.closed(today))
        assertEquals(10, careStreak(careDays(listOf(twice), log, today)).current)
        assertEquals(CareDay.OPEN, careDays(listOf(twice), log + Entry(1, today, 1.0), today).last()) // both are needed from today
        assertEquals("Done", dayReport(twice, log, monday, today) { "" })
        assertEquals(twice.history, twice.closed(today)) // a second change on one day keeps the first record
        // A missed day stays missed, whatever the schedule becomes.
        val rare = once.copy(days = 1, history = once.closed(today))
        assertEquals(CareDay.MISSED, careDays(listOf(rare), log.filter { it.day != monday + 3 }, today)[3])
        // Away from day 5 to day 10: nothing was due.
        val away = once.copy(history = once.copy(history = once.closed(monday + 5)).copy(days = 0, times = "").closed(today))
        assertEquals(List(5) { CareDay.KEPT } + List(5) { CareDay.FREE } + CareDay.OPEN, careDays(listOf(away), log.take(5), today))
        // Raising a weekly goal does not break the week it happens in.
        val more = wash.copy(weekly = 4, history = wash.closed(monday + 4))
        assertEquals(CareDay.FREE, careDays(listOf(more), listOf(0L, 2L).map { Entry(2, monday + it, 1.0) }, monday + 7)[6])
    }

    @Test fun aCourseEndsWithoutTouchingPastDays() {
        val daily = care()
        val vitamin = care("480").copy(id = 2, endsOn = monday + 9)
        val log = (0L..14L).map { Entry(1, monday + it, 1.0) } + (0L..9L).filter { it != 4L }.map { Entry(2, monday + it, 1.0) }
        val days = careDays(listOf(daily, vitamin), log, monday + 14)
        assertEquals(listOf(4), days.indices.filter { days[it] == CareDay.MISSED }) // the miss stays, the days after the end are clean
        assertEquals(CareDay.KEPT, days.last())
        assertEquals(Due.YES, vitamin.due(monday + 9, emptySet()))
        assertEquals(Due.NO, vitamin.due(monday + 10, emptySet()))
        assertNull(dayReport(vitamin, log, monday + 10, monday + 14) { "" })
        // Started again on day 12: the days in between were not due.
        val again = vitamin.copy(endsOn = null, history = vitamin.copy(history = vitamin.closed(vitamin.runEnd(monday + 12))).paused(monday + 12))
        assertEquals(listOf(4, 12, 13), careDays(listOf(daily, again), log, monday + 14).let { d -> d.indices.filter { d[it] == CareDay.MISSED } })
        // A weekly goal is not judged in the week its course ends.
        val short = wash.copy(endsOn = monday + 9)
        assertEquals(CareDay.KEPT, careDays(listOf(daily, short), log.filter { it.itemId == 1L } + listOf(0L, 2L).map { Entry(2, monday + it, 1.0) }, monday + 14)[13])
    }

    @Test fun aRemovedTaskKeepsItsOldMisses() {
        val daily = care()
        val pill = care().copy(id = 2)
        val log = (0L..9L).map { Entry(1, monday + it, 1.0) } + listOf(0L, 1L, 3L).map { Entry(2, monday + it, 1.0) }
        val gone = pill.copy(active = false, history = pill.closed(monday + 5))
        val days = careDays(listOf(daily, gone), log, monday + 9)
        assertEquals(listOf(2, 4), days.indices.filter { days[it] == CareDay.MISSED })
        assertEquals("Missed", dayReport(gone, log, monday + 2, monday + 9) { "" })
        assertNull(dayReport(gone, log, monday + 6, monday + 9) { "" })
        // A weekly goal is not judged in the week it is removed.
        val soap = wash.copy(active = false, history = wash.closed(monday + 9))
        val washed = careDays(listOf(daily, soap), (0L..14L).map { Entry(1, monday + it, 1.0) } + Entry(2, monday, 1.0), monday + 14)
        assertEquals(listOf(6), washed.indices.filter { washed[it] == CareDay.MISSED })
    }

    @Test fun intervalsAndMonthsFollowTheirFirstDay() {
        fun day(m: Int, d: Int) = LocalDate.of(2027, m, d).toEpochDay()
        fun dueDays(item: Item, from: Long, days: Int) = (0L until days).filter { item.due(from + it, emptySet()) == Due.YES }
        val other = care().copy(every = 2, anchor = monday)
        assertEquals(listOf(0L, 2L, 4L, 6L), dueDays(other, monday, 7))
        assertEquals(emptyList<Long>(), dueDays(other, monday - 7, 7)) // not before its first day
        val monthly = care().copy(every = MONTHLY, anchor = day(1, 31))
        assertEquals(listOf(day(1, 31), day(2, 28), day(3, 31), day(4, 30)), dueDays(monthly, day(1, 1), 120).map { it + day(1, 1) })
        assertEquals(LocalDateTime.of(2027, 2, 28, 8, 0), monthly.nextDose(LocalDateTime.of(2027, 1, 31, 9, 0), 480))
        assertEquals(day(2, 28), monthly.nextDue(day(1, 31)))
        // Days off neither break nor extend the streak, and the past keeps the older daily plan.
        val changed = other.copy(anchor = monday + 4, history = care().closed(monday + 4))
        val log = listOf(0L, 1L, 2L, 3L, 4L, 6L).map { Entry(1, monday + it, 1.0) }
        assertEquals(6, careStreak(careDays(listOf(changed), log, monday + 7)).current)
        assertEquals(changed.history, changed.closed(monday + 4))
        // A record written by 2.6 has no interval.
        assertEquals(EVERY_DAY, other.copy(history = "$monday|127|0|;").byDay()(monday - 1).days)
        assertEquals(Due.YES, other.copy(history = "$monday|127|0|;").byDay()(monday - 1).due(monday - 1, emptySet()))
        assertEquals("Every 2 weeks at 480", scheduleText(care("480").copy(every = 14)) { "$it" })
    }

    @Test fun careStatCountsDosesFairly() {
        val twice = care("480,1260")
        val log = listOf(Entry(1, monday, 3.0), Entry(1, monday + 1, 1.0), Entry(1, monday + 3, 1.0), Entry(1, monday + 4, 1.0))
        val stat = careStat(twice, log, monday - 30, monday + 4)!!
        assertEquals(5 to 9, stat.done to stat.due) // nothing before the first tick, and today's open dose is not a miss
        assertEquals(55, stat.percent)
        assertEquals(1, stat.missedMost)
        assertNull(careStat(twice, emptyList(), monday, monday + 4))
        val weeks = careStat(wash, listOf(0L, 1L, 2L, 8L).map { Entry(2, monday + it, 1.0) }, monday, monday + 15)!!
        assertEquals(3 to 4, weeks.done to weeks.due) // extra washes do not make up for another week
    }

    @Test fun supplyLastsUntilTheDosesRunOut() {
        assertEquals(5, care("480,1260").copy(stock = 11).supplyDays(monday))
        assertEquals(0, care().copy(stock = 0).supplyDays(monday))
        assertEquals(7, wash.copy(stock = 2).supplyDays(monday))
        assertNull(care().supplyDays(monday))
        assertNull(care().copy(stock = 5, endsOn = monday + 5).supplyDays(monday)) // enough for the course
        assertEquals(4, care().copy(stock = 4, endsOn = monday + 5).supplyDays(monday))
    }

    @Test fun reportListsCareSymptomsAndNotes() {
        val pill = care("480").copy(name = "Pill", endsOn = monday + 90)
        val journey = Journey(
            Tracker(1, "Hair", monday, Kind.HAIR), emptyList(), emptyList(), listOf(pill), listOf(Entry(1, monday, 1.0), Entry(1, monday + 2, 1.0)),
            listOf(Note(1, monday + 2, "Slept badly", "Itching,Shedding"), Note(1, monday, "", "Shedding"), Note(1, monday - 9, "Too old", "Redness")), emptySet(), emptyList(),
        )
        fun lines(notes: Boolean) = reportLines(journey, monday - 30, monday + 2, notes) { "$it" }.map { it.second }
        val all = lines(true)
        assertTrue("Pill: 66%, 2 of 3 done" in all)
        assertTrue(all.any { it.startsWith("Every day at 480. Until ") })
        assertTrue(all.any { it.startsWith("Shedding: 2 days") } && all.none { "Redness" in it || "Too old" in it })
        assertTrue(all.any { "Slept badly" in it } && lines(false).none { "Slept badly" in it })
    }

    @Test fun visitLineNamesTheNextOne() {
        val visits = listOf(Visit(1, 1, "Blood test", monday + 1, 600), Visit(2, 1, "Doctor", monday + 5))
        assertEquals("Blood test tomorrow at 600.", visitLine(visits, monday) { "$it" })
        assertNull(visitLine(visits, monday + 2) { "$it" })
        assertEquals("Doctor today.", visitLine(visits, monday + 5) { "$it" })
    }

    @Test fun courseCountsFromTheFirstDose() {
        fun day(m: Int, d: Int) = LocalDate.of(2026, m, d).toEpochDay()
        assertEquals(day(9, 23), courseEnd(day(6, 23), day(7, 1), 3))
        assertEquals(day(9, 23), courseEnd(null, day(6, 23), 3))
        assertEquals(day(12, 1), courseEnd(day(1, 1), day(9, 1), 3)) // already over: a new one from today
        assertEquals(day(2, 28), courseEnd(null, day(1, 31), 1))
    }

    @Test fun ticksFollowTheirTimes() {
        val morning = Entry(1, 1, 1.0, "485")
        fun moved(entry: Entry, old: List<Int>, new: List<Int>) = entry.moved(old, new).let { it.value.toInt() to it.doneAt }
        assertEquals(2 to ",485", moved(morning, listOf(480, 1260), listOf(360, 480, 1260))) // an earlier time was added
        assertEquals(1 to "485", moved(morning, listOf(480, 1260), listOf(510, 1260))) // the time itself moved
        assertEquals(2 to ",485", moved(morning, listOf(480, 1260), listOf(1260, 1320))) // the new time, not the old evening dose
        assertEquals(1 to "485", moved(morning, listOf(480), emptyList()))
        assertEquals(1 to "485", moved(morning, emptyList(), listOf(480, 1260)))
        assertEquals(1 to "1265", moved(Entry(1, 1, 2.0, ",1265"), listOf(480, 1260), listOf(480))) // still counts as taken
        assertEquals(3 to "485,1265", moved(Entry(1, 1, 3.0, "485,1265"), listOf(480, 1260), listOf(480, 1260)))
    }

    @Test fun weeklyReportShowsTheWeekTotal() {
        val entries = listOf(Entry(2, monday, 1.0, "485"))
        fun report(day: Long) = dayReport(wash, entries, monday + day, monday + 6) { "$it" }
        assertEquals("Done at 485. 1 of 2 this week", report(0))
        assertEquals("1 of 2 this week", report(3))
    }

    private fun gym(vararg weeks: Int, goal: Int = 3) =
        weeks.flatMapIndexed { w, n -> (0 until n).map { Entry(1, monday + w * 7 + it, 1.0, goal = goal) } }

    @Test fun fullWeeksInARowIgnoreRestDaysAndKeepTheBest() {
        val log = gym(3, 4, 1, 3)
        assertEquals(1, gymWeeks(log, monday + 27).current)
        assertEquals(2, gymWeeks(log, monday + 27).best)
        assertEquals(setOf(Unlock.SHOES), gymWeeks(log, monday + 27).unlocks) // the short week took nothing away
        assertEquals(1, gymWeeks(log, monday + 28).current) // a new empty week does not break the run
        assertEquals(1, gymWeeks(log, monday + 34).current)
        assertEquals(0, gymWeeks(log, monday + 35).current) // but a skipped one does
        assertEquals(0, gymWeeks(emptyList(), monday).best)
        assertEquals(2, gymWeeks(gym(3, 3) + Entry(1, monday + 14, 1.0, goal = 5), monday + 14).current) // a higher goal never rewrites past weeks
        assertEquals(1, gymWeeks(gym(3) + Entry(1, monday + 4, 1.0, goal = 5), monday + 4).current) // nor a week already full
    }

    @Test fun bodyChangesWithEveryWorkoutAndNeverGoesBack() {
        val steps = (0..210).map { body(Goal.FIT, it, emptyList(), null, monday) }
        assertEquals(1.3f, steps[0].size, 0.001f)
        assertEquals(0f, steps[200].size, 0.001f)
        assertTrue((1..200).all { steps[it].fit > steps[it - 1].fit && steps[it].size < steps[it - 1].size })
        assertEquals(1f, steps[210].fit, 0f)
        assertTrue(body(Goal.BUILD, 0, emptyList(), null, monday).size < 0f)
        assertEquals(listOf("Starter", "Mover", "Mover", "Legend"), listOf(4, 5, 19, 900).map { level(it).label })
    }

    @Test fun losingWeightFollowsTheAverage() {
        fun size(vararg weekly: Double, target: Double? = 70.0): Float {
            val log = weekly.mapIndexed { i, w -> Entry(2, monday + i * 7, w) }.reversed()
            return body(Goal.LOSE, 0, log, target, monday + 100).size
        }
        assertEquals(1.3f, size(90.0), 0.001f)
        assertEquals(0.65f, size(90.0, 80.0, 80.0, 80.0), 0.001f)
        assertEquals(0f, size(90.0, 69.0, 69.0, 69.0), 0.001f)
        assertEquals(1.3f, size(90.0, 95.0, 95.0, 95.0), 0.001f) // never beyond the start
        assertTrue(size(90.0, 70.0, 70.0, 70.0, 72.0) < 0.1f) // one high reading barely shows
        assertEquals(0f, size(60.0), 0f) // already below the goal
        assertEquals(1.3f, size(90.0, 80.0, target = null), 0.001f) // no goal weight: workouts decide
    }

    @Test fun weightTrendUsesFourWeeks() {
        fun trend(vararg weekly: Double) = weightTrend(weekly.mapIndexed { i, w -> Entry(2, monday + i * 7, w) }.reversed(), monday + (weekly.size - 1) * 7, "kg")
        assertNull(trend(80.0, 79.0))
        assertEquals("steady", trend(80.0, 80.2, 79.8, 80.1, 80.0))
        assertEquals("down 3 kg in 4 weeks", trend(80.0, 80.0, 77.0, 77.0, 77.0))
    }

    @Test fun gridLinesAreRoundAndCoverTheData() {
        for ((low, high) in listOf(71.4 to 71.4, 70.0 to 90.0, 68.3 to 74.9, 0.0 to 1.0, 40.0 to 142.5, 5.0 to 5000.0)) {
            val lines = gridLines(low, high)
            assertTrue("$low $high $lines", lines.first() <= low && lines.last() >= high && lines.size in 2..5)
        }
    }

    @Test fun widgetRedrawsWhenDayOrSkyChanges() {
        val night = LocalDateTime.of(2027, 1, 4, 19, 0)
        assertEquals(LocalDateTime.of(2027, 1, 5, 0, 0), nextRedraw(night))
        // The hours where skyAt changes.
        assertEquals(listOf(5, 5, 8, 17, 19), listOf(0, 4, 5, 8, 18).map { nextRedraw(night.withHour(it)).hour })
    }

    @Test fun widgetNeedsASecondTapOnTheSameButton() {
        val taps = TapTwice(5000)
        assertEquals(listOf(false, true, false), listOf(0L, 1000L, 1500L).map { taps.tap("a", it) }) // a third tap starts over
        assertEquals(false, taps.tap("b", 2000))
        assertEquals(false, taps.tap("a", 2500))
        assertEquals(false, taps.tap("a", 7500)) // too late
        assertTrue(taps.isWaiting("a", 8000) && !taps.isWaiting("b", 8000) && !taps.isWaiting("a", 12500))
    }

    @Test fun eachWidgetGetsItsOwnJourney() {
        assertEquals(mapOf(7 to 1L, 8 to 2L), widgetJourneys(listOf(7, 8), emptyMap(), listOf(1, 2)))
        assertEquals(mapOf(7 to 2L, 8 to 1L), widgetJourneys(listOf(7, 8), mapOf(7 to 2L, 5 to 1L), listOf(1, 2))) // widget 5 was removed
        assertEquals(mapOf(7 to 1L), widgetJourneys(listOf(7), mapOf(7 to 9L), listOf(1))) // journey 9 was removed
        assertEquals(emptyMap<Int, Long>(), widgetJourneys(listOf(7), emptyMap(), emptyList()))
    }

    @Test fun widgetCountsAndOffersTodaysTasks() {
        fun journey(kind: Kind, items: List<Item>, entries: List<Entry>) =
            Journey(Tracker(1, "Mine", monday, kind), listOf(Angle(1, 1, "Top")), emptyList(), items, entries, emptyList(), emptySet(), emptyList())
        val pill = care().copy(id = 1, name = "Finasteride")
        assertEquals("1 task, 1 photo left", widgetLine(journey(Kind.HAIR, listOf(pill), emptyList()), monday).status)
        assertEquals("1 photo left", widgetLine(journey(Kind.HAIR, listOf(pill), listOf(Entry(1, monday, 1.0))), monday).status)
        val twice = pill.copy(times = "480,1260")
        assertEquals("2 tasks, 1 photo left", widgetLine(journey(Kind.HAIR, listOf(twice), emptyList()), monday).status) // counted like the home buttons
        assertEquals("Workout done, 1 of 3 this week", widgetLine(journey(Kind.EXERCISE, listOf(workoutItem.copy(id = 1)), gym(1)), monday).status)
        val water = care().copy(id = 2, name = "Water")
        val tasks = widgetLine(journey(Kind.HAIR, listOf(twice, water), listOf(Entry(1, monday, 1.0))), monday).tasks
        fun names(room: Int) = widgetTasks(tasks, room).map { "${it.task.item.name} ${it.task.slot} ${it.done}" }
        assertEquals(3, names(3).size)
        assertEquals(tasks.filter { !it.done }.map { "${it.task.item.name} ${it.task.slot} false" }, names(2)) // the ticked dose makes room
        assertEquals(emptyList<String>(), names(0))
    }

    private fun run(cup: Cup, wins: Set<Long>, today: Long) = cupRun(cup, 1, wins, today) // season day n is day n

    @Test fun cupsFollowTheSeasonInOrder() {
        assertEquals(Cup.entries.map { it.last }.sorted(), Cup.entries.map { it.last })
        assertTrue(Cup.entries.all { it.firstDay >= 1 && it.last <= SEASON_DAYS })
    }

    @Test fun singleCupIsWonOnTheDecidingDayOrLostOnceOutOfReach() {
        assertEquals(10L, run(Cup.GAMPER, (1L..10L).toSet(), 10).wonOn)
        assertEquals(CupState.OPEN, run(Cup.GAMPER, (1L..9L).toSet(), 9).state)
        // Four misses still leave ten chances; the fifth ends it.
        assertEquals(CupState.OPEN, run(Cup.GAMPER, emptySet(), 5).state)
        assertEquals(CupState.LOST, run(Cup.GAMPER, emptySet(), 6).state)
        assertEquals(CupState.AHEAD, run(Cup.SUPERCOPA, emptySet(), 66).state)
    }

    @Test fun knockoutCupNeedsEveryRound() {
        val all = (83L..127L).toSet()
        assertEquals(CupState.WON, run(Cup.COPA, all, 127).state)
        assertEquals(1, run(Cup.COPA, all, 95).round)
        // Three misses in the second round put the player out, whatever follows.
        assertEquals(CupState.LOST, run(Cup.COPA, all - (92L..94L).toSet(), 127).state)
    }

    @Test fun superCupNeedsLastSeasonsChampionsLeague() {
        val wins = (1L..800L).toSet()
        val seasons = seasons(1, wins, 217)
        assertEquals(listOf(1, 2), seasons.map { it.number })
        assertEquals(CupState.CLOSED, seasons[0].runs.first { it.cup == Cup.SUPER_CUP }.state)
        assertEquals(CupState.WON, seasons[1].runs.first { it.cup == Cup.SUPER_CUP }.state)
        assertTrue(seasons[0].runs.any { it.cup == Cup.CLUB_WORLD } && seasons[1].runs.any { it.cup == Cup.WORLD })
        assertEquals(35, seasons[1].day)
        assertEquals(setOf("1:GAMPER"), trophyKeys(seasons, before = 11))
        assertEquals(1, trophyCount(trophyKeys(seasons), Cup.LIGA))
    }

    @Test fun matchIsWonByAllCareOrByAPhotoWhenNoneIsDue() {
        val monday = LocalDate.of(2026, 12, 21).toEpochDay()
        val pill = Item(1, 1, "Tablet", ItemKind.CHECK, days = 1) // Mondays only
        fun journey(items: List<Item>, entries: List<Entry>, photos: Set<Long>) =
            Journey(Tracker(1, "Hair", monday - 30, Kind.HAIR), emptyList(), emptyList(), items, entries, emptyList(), photos, emptyList())
        val done = listOf(Entry(1, monday - 7, 1.0))
        val j = journey(listOf(pill), done, setOf(monday - 9, monday - 5, monday))
        // The photo on this Monday does not win it while the tablet is open.
        assertEquals(setOf(monday - 9, monday - 7, monday - 5), j.matchWins(monday))
        assertEquals(monday - 9, j.firstMatch(monday))
        // Removing the tablet later keeps the match it won.
        assertTrue(monday - 7 in journey(listOf(pill.copy(active = false)), done, emptySet()).matchWins(monday))
    }

    @Test fun zoomKeepsTheSpotUnderTheFingersAndStopsAtTheEdge() {
        val window = IntSize(300, 400)
        fun at(x: Float, y: Float, zoom: Zoom) = assertEquals(0f, (zoom.pan - Offset(x, y)).getDistance(), 0.01f)
        val zoom = Zoom()
        zoom.to(window, Offset(200f, 200f), Offset.Zero, 2f)
        at(-50f, 0f, zoom) // the point 50 right of the middle is now 100 away, moved back by 50
        zoom.to(window, Offset(150f, 200f), Offset(-900f, 0f), 2f)
        at(-150f, 0f, zoom)
        zoom.to(window, Offset(150f, 200f), Offset.Zero, 0.5f)
        assertEquals(1f, zoom.scale, 0f)
        at(0f, 0f, zoom)
        // A photo as wide as a low window can be moved up and down without zooming.
        val both = Zoom(cover = true)
        both.to(IntSize(300, 200), Offset(150f, 100f), Offset(40f, 500f), 1f)
        at(0f, 100f, both)
    }
}
