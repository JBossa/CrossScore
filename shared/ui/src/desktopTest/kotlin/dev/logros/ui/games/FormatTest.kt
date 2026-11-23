package dev.logros.ui.games

import dev.logros.core.metrics.Progress
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class FormatTest {
    private val utc = TimeZone.UTC

    @Test
    fun unlockTimeFormats() {
        assertEquals("17/8/2026 · 12:38 p. m.", formatUnlockTime(Instant.parse("2026-08-17T12:38:00Z"), utc))
        assertEquals("17/8/2026 · 4:48 a. m.", formatUnlockTime(Instant.parse("2026-08-17T04:48:00Z"), utc))
        assertEquals("1/1/2026 · 12:05 a. m.", formatUnlockTime(Instant.parse("2026-01-01T00:05:00Z"), utc))
        assertEquals("Fecha desconocida", formatUnlockTime(UNKNOWN_UNLOCK_TIME, utc))
    }

    @Test
    fun dateFormats() {
        assertEquals("26/7/2026", formatDate(Instant.parse("2026-07-26T10:00:00Z"), utc))
        assertEquals("Fecha desconocida", formatDate(UNKNOWN_UNLOCK_TIME, utc))
    }

    @Test
    fun rarityLabels() {
        assertEquals("4,1% · Ultra raro", rarityLabel(4.1))
        assertEquals("52,8% · Común", rarityLabel(52.83))
        assertEquals("50,0% · Común", rarityLabel(50.0))
        assertEquals("—", rarityLabel(null))
    }

    @Test
    fun thousands() {
        assertEquals("18.611", formatThousands(18611))
        assertEquals("999", formatThousands(999))
        assertEquals("1.234.567", formatThousands(1234567))
    }

    @Test
    fun pointsLabels() {
        assertEquals("10/30 G", pointsLabel(Platform.XBOX, Progress(10, 30)))
        assertEquals("1.200/4.000 pts", pointsLabel(Platform.RETROACHIEVEMENTS, Progress(1200, 4000)))
        assertNull(pointsLabel(Platform.STEAM, Progress(1, 2)))
    }

    @Test
    fun badges() {
        assertEquals("PS", platformBadge(Platform.PSN))
        assertEquals("ST", platformBadge(Platform.STEAM))
        assertEquals("RA", platformBadge(Platform.RETROACHIEVEMENTS))
        assertEquals("XB", platformBadge(Platform.XBOX))
    }

    private val first = Instant.parse("2026-07-26T10:00:00Z")

    @Test
    fun completionPrefersPlatinum() {
        val c = completion(
            Progress(10, 10), Instant.parse("2026-08-17T12:00:00Z"), null, first, Instant.parse("2026-08-18T12:00:00Z"),
        )!!
        assertEquals(CompletionKind.PLATINUM, c.kind)
        assertEquals("Platino en 3 semanas, 1 día", completionText(c))
    }

    @Test
    fun completionFullWithoutPlatinum() {
        val c = completion(Progress(10, 10), null, null, first, Instant.parse("2026-07-27T12:00:00Z"))!!
        assertEquals(CompletionKind.FULL, c.kind)
        assertEquals("100% en 1 día, 2 horas", completionText(c))
        assertNull(completion(Progress(9, 10), null, null, first, Instant.parse("2026-07-27T12:00:00Z")))
        assertNull(completion(Progress(0, 0), null, null, first, Instant.parse("2026-07-27T12:00:00Z")))
    }

    @Test
    fun completionRaBeatenIsNull() {
        val award = RaGameAward(RaAwardKind.BEATEN_HARDCORE, Instant.parse("2026-08-01T00:00:00Z"))
        assertNull(completion(Progress(10, 10), null, award, first, Instant.parse("2026-08-02T00:00:00Z")))
    }

    @Test
    fun completionRaMastered() {
        val at = Instant.parse("2026-07-28T10:00:00Z")
        val m = completion(Progress(5, 10), null, RaGameAward(RaAwardKind.MASTERED, at), first, null)!!
        assertEquals(CompletionKind.RA_MASTERED, m.kind)
        assertEquals("Masterizado en 2 días", completionText(m))
        val c = completion(Progress(5, 10), null, RaGameAward(RaAwardKind.COMPLETED, at), first, null)!!
        assertEquals("Completado en 2 días", completionText(c))
    }

    @Test
    fun completionNullWithoutKnownFirstUnlock() {
        assertNull(completion(Progress(10, 10), Instant.parse("2026-08-17T12:00:00Z"), null, null, null))
    }

    @Test
    fun completionNullWhenDoneBeforeFirst() {
        assertNull(completion(Progress(10, 10), Instant.parse("2026-07-01T12:00:00Z"), null, first, null))
    }
}
