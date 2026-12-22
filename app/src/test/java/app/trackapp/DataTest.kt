package app.trackapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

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
        assertEquals(LocalDateTime.of(2026, 12, 24, 8, 0), nextDose(tuesday, 480, monThu))
        assertEquals(LocalDateTime.of(2026, 12, 23, 8, 0), nextDose(tuesday, 480, EVERY_DAY))
        // Only Tuesday, already past: a full week later.
        assertEquals(LocalDateTime.of(2026, 12, 29, 8, 0), nextDose(tuesday, 480, 0b0000010))
        assertNull(nextDose(tuesday, 480, 0))
    }

    @Test fun gardenNeverOffersTwoDosesOfOneMedicine() {
        val twice = care("480,1260") // 8:00 and 21:00
        fun slots(mask: Int, minute: Int) = openTasks(listOf(twice), mapOf(1L to mask), minute).map { it.slot }
        assertEquals(emptyList<Int>(), slots(0, 299)) // more than three hours early
        assertEquals(listOf(0), slots(0, 480))
        assertEquals(emptyList<Int>(), slots(1, 600)) // morning done, evening not offered yet
        assertEquals(listOf(1), slots(0, 1200)) // morning missed: only the evening dose
        assertEquals(emptyList<Int>(), slots(2, 1300))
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
        assertEquals(listOf(o, o, n, o, o, o, y), week(1)) // rests the day after, last chance on Sunday
        assertEquals(listOf(o, n, o, n, n, n, n), week(0, 2))
        assertEquals(listOf(o, o, o, o, o, y, y), week(5)) // washed Saturday: Sunday is still needed, no rest
        assertEquals(Due.OPTIONAL, wash.due(monday + 7, setOf(monday + 5))) // a new week starts from zero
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

    @Test fun widgetNamesNoMedicine() {
        fun journey(kind: Kind, items: List<Item>, entries: List<Entry>) =
            Journey(Tracker(1, "Mine", monday, kind), listOf(Angle(1, 1, "Top")), emptyList(), items, entries, emptyList(), emptySet(), emptyList())
        val pill = care().copy(id = 1, name = "Finasteride")
        assertEquals("1 task, 1 photo left", widgetLine(journey(Kind.HAIR, listOf(pill), emptyList()), monday).status)
        assertEquals("1 photo left", widgetLine(journey(Kind.HAIR, listOf(pill), listOf(Entry(1, monday, 1.0))), monday).status)
        assertEquals("Workout done, 1 of 3 this week", widgetLine(journey(Kind.EXERCISE, listOf(workoutItem.copy(id = 1)), gym(1)), monday).status)
    }
}
