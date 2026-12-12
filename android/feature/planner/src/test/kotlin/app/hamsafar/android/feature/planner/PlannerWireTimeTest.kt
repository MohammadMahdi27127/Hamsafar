package app.hamsafar.android.feature.planner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for [PlannerWireTime]: RFC 3339 UTC instants <-> epoch-ms.
 * The wire format carries UTC instants only (the IANA zone travels in
 * its own field), so conversions are timezone-independent; offset-form
 * inputs around DST transitions must still resolve to the same instant.
 */
class PlannerWireTimeTest {

    @Test
    fun epochMsToWire_formatsUtcInstant() {
        assertEquals("1970-01-01T00:00:00Z", PlannerWireTime.epochMsToWire(0L))
        assertEquals("2023-11-14T22:13:20Z", PlannerWireTime.epochMsToWire(1_700_000_000_000L))
    }

    @Test
    fun wireToEpochMs_parsesUtcInstant() {
        assertEquals(0L, PlannerWireTime.wireToEpochMs("1970-01-01T00:00:00Z"))
        assertEquals(1_700_000_000_000L, PlannerWireTime.wireToEpochMs("2023-11-14T22:13:20Z"))
    }

    @Test
    fun roundTrip_preservesInstantToSecondPrecision() {
        val wire = PlannerWireTime.epochMsToWire(1_774_744_200_000L)
        assertEquals("2026-03-29T00:30:00Z", wire)
        assertEquals(1_774_744_200_000L, PlannerWireTime.wireToEpochMs(wire))
    }

    @Test
    fun wireToEpochMs_parsesFractionalSeconds() {
        assertEquals(1_700_000_000_500L, PlannerWireTime.wireToEpochMs("2023-11-14T22:13:20.500Z"))
        assertEquals(1_700_000_000_500L, PlannerWireTime.wireToEpochMs("2023-11-14T22:13:20.5Z"))
    }

    @Test
    fun wireToEpochMs_parsesOffsets() {
        // 22:13:20 at +00:00 is the reference instant.
        assertEquals(1_700_000_000_000L, PlannerWireTime.wireToEpochMs("2023-11-15T00:13:20+02:00"))
        assertEquals(1_700_000_000_000L, PlannerWireTime.wireToEpochMs("2023-11-14T17:13:20-05:00"))
    }

    @Test
    fun wireToEpochMs_dstTransitionOffsetsResolveToSameInstant() {
        // Europe/Berlin springs forward on 2026-03-29 (02:00 -> 03:00,
        // +01:00 -> +02:00). Both offset representations below denote
        // the instant 2026-03-29T00:30:00Z (1774744200000 ms).
        val before = PlannerWireTime.wireToEpochMs("2026-03-29T01:30:00+01:00")
        val after = PlannerWireTime.wireToEpochMs("2026-03-29T02:30:00+02:00")
        assertEquals(1_774_744_200_000L, before)
        assertEquals(before, after)
    }

    @Test
    fun nullAndInvalidInputs_returnNull() {
        assertNull(PlannerWireTime.epochMsToWire(null))
        assertNull(PlannerWireTime.wireToEpochMs(null))
        assertNull(PlannerWireTime.wireToEpochMs(""))
        assertNull(PlannerWireTime.wireToEpochMs("   "))
        assertNull(PlannerWireTime.wireToEpochMs("not-a-date"))
        assertNull(PlannerWireTime.wireToEpochMs("2023-11-14 22:13:20Z"))
    }
}
