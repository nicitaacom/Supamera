package com.nicitaacom.supamera

import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    @Test
    fun switchedCameraKeepsTakeOrientation() {
        assertEquals(180, recordingRotation(270, 90))
        assertEquals(180, recordingRotation(90, 270))
        assertEquals(0, recordingRotation(0, 0))
        for (take in listOf(0, 90, 180, 270)) for (lens in listOf(0, 90, 180, 270)) {
            assertEquals(lens, (take + recordingRotation(lens, take)) % 360)
        }
    }

    @Test
    fun recorderClockSurvivesSleep() {
        val now = 15_000_000_000L
        val elapsed = now + 23_366_000_000_000L
        val latency = 28_000_000L
        assertEquals(now - latency, recorderTimestamp(now - latency, now, elapsed))
        assertEquals(now - latency, recorderTimestamp(elapsed - latency, now, elapsed))
        assertEquals(now, recorderTimestamp(0, now, elapsed))
    }

    @Test
    fun producerRotationAndCrop() {
        // Values observed on the SHARK 9, then equivalent mirrored and cropped transforms.
        for (m in
            listOf(
                floatArrayOf(0f, -1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f),
                floatArrayOf(-1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f),
                floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f),
            )) {
            normalizeCameraCrop(m)
            assertArrayEquals(
                floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f),
                m,
                .00001f,
            )
        }
        val m = floatArrayOf(0f, -.8f, 0f, 0f, -.6f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, .7f, .85f, 0f, 1f)
        normalizeCameraCrop(m)
        assertEquals(.6f, m[0], .00001f)
        assertEquals(-.8f, m[5], .00001f)
        assertEquals(.1f, m[12], .00001f)
        assertEquals(.85f, m[13], .00001f)
    }

    @Test
    fun seasonEdges() {
        listOf(
                "2026-10-31" to Season.STANDARD,
                "2026-11-01" to Season.HALLOWEEN,
                "2026-11-30" to Season.HALLOWEEN,
                "2026-12-01" to Season.NEW_YEAR,
                "2027-01-14" to Season.NEW_YEAR,
                "2027-01-15" to Season.STANDARD,
            )
            .forEach { (d, expected) -> assertEquals(expected, season(LocalDate.parse(d))) }
    }

    private val t = LocalDateTime.of(2026, 1, 7, 9, 55, 2)

    @Test
    fun template() {
        assertEquals("07.01.2026", baseName("DD.MM.YYYY", t, "Food", 60, "1080p"))
        assertEquals("2026-01-07_09-55-02", baseName("", t, "Food", 60, "1080p"))
        assertEquals(
            "YYYY-60-1080p",
            baseName("{preset}-{fps}-{resolution}", t, "YYYY", 60, "1080p"),
        )
        assertEquals("Food (1).mp4", numbered("Food", "mp4", 1, "({n})", false))
        assertEquals("#34 Food.jpg", numbered("Food", "jpg", 34, "#{n}", true))
        assertEquals("Food.jpg", numbered("Food", "jpg", 0, "#{n}", true))
        assertFalse(safePart("../../folder").contains("/"))
        val unicode = baseName("空".repeat(71) + "🌆", t, "Life", 60, "1080p")
        assertTrue(unicode.toByteArray().size <= 136)
        assertFalse(unicode.last().isHighSurrogate())
    }

    @Test
    fun screenRateDefaults() {
        for (hz in listOf(60, 90, 120, 144, 165, 240)) assertEquals(hz, fpsForDisplay(hz.toFloat()))
        assertEquals(60, fpsForDisplay(59.94f))
        assertEquals(90, fpsForDisplay(89.98f))
        assertEquals(60, fpsForDisplay(Float.NaN))
        val lower =
            choosePlan(
                listOf(Format(1080, 24), Format(1080, 30)),
                listOf(Format(1080, 24)),
                Format(1080, 24),
                false,
            )
        assertEquals(30, lower.input.fps)
        assertEquals(24, lower.output.fps)
    }

    @Test
    fun explainsFrameRates() {
        fun plan(filmed: Int, saved: Int) =
            Plan(Format(1080, filmed), Format(1080, saved), Format(1080, saved))
        val calculated = frameRateNote(90, plan(30, 240))
        assertTrue("up to 90 fps" in calculated)
        assertTrue("240 Hz PC monitor" in calculated)
        assertTrue("films 30 fps" in calculated)
        assertFalse("calculates" in frameRateNote(90, plan(30, 30)))
        assertFalse("PC monitor" in frameRateNote(240, plan(30, 240)))
    }

    @Test
    fun filmsWithTheFinestSize() {
        val lens = listOf(Format(720, 30), Format(1080, 30), Format(2160, 30), Format(2160, 24))
        val saved = listOf(Format(1080, 30), Format(1080, 60))
        val plan = choosePlan(lens, saved, Format(1080, 60), false)
        assertEquals(Format(2160, 30), plan.input)
        assertEquals(Format(1080, 60), plan.output)
        val quick = listOf(Format(1080, 60), Format(2160, 30))
        assertEquals(Format(1080, 60), choosePlan(quick, saved, Format(1080, 60), false).input)
    }

    @Test
    fun encoders() {
        val native = listOf(Format(1080, 30), Format(720, 120, true))
        val out = listOf(Format(1080, 60), Format(720, 120))
        val target = Format(1080, 240)
        assertEquals(out[1], choosePlan(native, out, target, true).output)
        assertEquals(out[0], choosePlan(native, out, target, false).output)
        assertEquals(native[0], choosePlan(native, out, target, false).input)
        assertTrue(choosePlan(native, out, target, true).input.fast)
        assertEquals(60, choosePlan(native, out, Format(1080, 60), false).output.fps)
    }

    @Test
    fun cutsOnlyAtExplicitPauses() {
        val clip = PauseTimeline(listOf(1_200_000L, 2_400_000L), 30, 3_667_000L, 3_254_000L)
        assertFalse(clip.atCut(500_000L, 770_000L))
        assertFalse(clip.atCut(1_085_500L, 1_124_500L))
        assertEquals(0, clip.removedUs)
        assertTrue(clip.atCut(1_124_500L, 1_376_755L))
        assertTrue(clip.atCut(2_410_044L, 2_634_533L))
        assertTrue(clip.removedUs in 390_000L..413_000L)
        val clean = PauseTimeline(emptyList(), 30, 4_000_000L, 3_000_000L)
        assertFalse(clean.atCut(800_000L, 1_400_000L))
        assertEquals(0, clean.removedUs)
        val audio = PauseTimeline(listOf(1_000_000L), 30, 4_000_000L, 4_000_000L)
        assertTrue(audio.atCut(970_000L, 1_180_000L))
        assertEquals(0, audio.removedUs)
    }

    @Test
    fun recordingStorageBudget() {
        assertEquals(80_000_000L + 61 * 1_200_000L, recordingReserve(60, 8_000_000))
        assertTrue(recordingReserve(3600, 180_256_000L) > 81_000_000_000L)
        assertTrue(recordingReserve(300, 8_000_000L) > recordingReserve(60, 8_000_000L))
        assertTrue(recordingReserve(60, 8_000_000L) > recordingReserve(60, 2_000_000L))
    }

    @Test
    fun stampsUseCaptureClock() {
        val style = StampStyle(enabled = true)
        val stamp =
            CaptureStamp(
                style,
                java.time.Instant.parse("2026-12-31T22:59:59.600Z").toEpochMilli(),
                java.time.ZoneId.of("Europe/Berlin"),
            )
        assertEquals("31.12.2026 23:59:59", stamp.textAt(0))
        assertEquals("01.01.2027 00:00:00", stamp.textAt(420))
        val resumed = stamp.resumed(1500, 65_000).resumed(4000, 3000)
        assertEquals(stamp.wallMs(1000), resumed.wallMs(1000))
        assertEquals(stamp.wallMs(67_000), resumed.wallMs(2000))
        assertEquals(stamp.wallMs(72_000), resumed.wallMs(4000))
        assertEquals("07 Jan 26 09:55 AM", style.copy(pattern = "DD MMM YY hh:mm AP").text(t))
        assertTrue(validStampPattern("YYYY / MM / DD"))
        assertFalse(validStampPattern("0000"))
        assertNull(StampStyle().capture())
    }

    @Test
    fun bitrate() {
        val f = Format(1080, 60)
        val high = targetBitrate(f, 0, 0, true)
        val half = targetBitrate(f, 50, 0, true)
        assertTrue(kotlin.math.abs(half * 2 - high) <= 1)
        assertTrue(targetBitrate(f, 50, 0, false) > half)
        assertEquals(4_000_000, targetBitrate(f, 95, 4, false))
    }

    @Test
    fun nightKeepsAutomaticExposure() {
        val night = STOCK.single { it.name == "Night" }
        assertTrue(night.night)
        assertEquals(0, night.iso)
        assertEquals(0, night.ev)
        assertEquals(0, night.grain)
        assertEquals(night, suggest("people at night"))
        assertEquals(night, suggest("low light city"))
        assertFalse(Look(name = "Night").night)
        assertEquals("Food", suggest("food on a dark table by a sunny window").name)
    }

    @Test
    fun existingNightProfilesKeepTheirNames() {
        val names = setOf("Night", "Night (app)")
        val stocks = availableStocks(names)
        assertTrue(stocks.none { it.name in names })
        assertEquals("Night (app 2)", stocks.single { it.night }.name)
        assertEquals(STOCK.filterNot { it.night }, stocks.filterNot { it.night })
    }

    @Test
    fun offlineSuggestions() {
        assertEquals("Food", suggest("Italian FOOD").name)
        assertTrue(suggest("white text on blue").highlights > 20)
        assertTrue(suggest("people at night").shadows > 20)
    }
}
