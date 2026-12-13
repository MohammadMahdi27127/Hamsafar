package app.hamsafar.android.core.network

import org.junit.Assert.assertEquals
import org.junit.Test

class ArvanSseParserTest {

    @Test
    fun `parses content delta`() {
        val result = ArvanSseParser.parseLine(
            """data: {"choices":[{"delta":{"content":"سلام"}}]}""",
        )
        assertEquals(ArvanSseParse.Delta("سلام"), result)
    }

    @Test
    fun `parses done sentinel`() {
        assertEquals(ArvanSseParse.Done, ArvanSseParser.parseLine("data: [DONE]"))
    }

    @Test
    fun `treats comment and blank lines as ignore`() {
        assertEquals(ArvanSseParse.Ignore, ArvanSseParser.parseLine(": keep-alive"))
        assertEquals(ArvanSseParse.Ignore, ArvanSseParser.parseLine("   "))
    }

    @Test
    fun `ignores non-data lines`() {
        assertEquals(ArvanSseParse.Ignore, ArvanSseParser.parseLine("event: message"))
    }

    @Test
    fun `ignores empty payload`() {
        assertEquals(ArvanSseParse.Ignore, ArvanSseParser.parseLine("data:"))
    }

    @Test
    fun `detects provider error event`() {
        assertEquals(
            ArvanSseParse.ErrorEvent,
            ArvanSseParser.parseLine("""data: {"error":{"message":"boom"}}"""),
        )
    }

    @Test
    fun `malformed json is ignored so a later event can complete`() {
        assertEquals(ArvanSseParse.Ignore, ArvanSseParser.parseLine("data: {not-json"))
    }

    @Test
    fun `delta with blank content is ignored`() {
        assertEquals(
            ArvanSseParse.Ignore,
            ArvanSseParser.parseLine("""data: {"choices":[{"delta":{"content":""}}]}"""),
        )
    }

    @Test
    fun `delta without choices is ignored`() {
        assertEquals(
            ArvanSseParse.Ignore,
            ArvanSseParser.parseLine("""data: {"id":"x"}"""),
        )
    }
}
