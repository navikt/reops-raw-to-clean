package no.nav.reops.filter

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FilterServiceObfuscatedEmailTest {
    private val service = FilterService(SimpleMeterRegistry())

    private fun redact(input: String): String =
        service.filterEvent(TestEventFactory.eventWithData(input)).payload.data!!.get("text").asString()

    @Test
    fun `masks at in brackets`() {
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn(at)eksempel.no takk"))
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn[at]eksempel.no takk"))
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn{at}eksempel.no takk"))
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail ola.nordmann(AT)eksempel.no takk"))
    }

    @Test
    fun `masks a in parentheses with spaces`() {
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn (a) eksempel.no takk"))
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn(a)eksempel.no takk"))
    }

    @Test
    fun `masks at and dot written as words`() {
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn at eksempel dot no takk"))
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail ola.nordmann AT eksempel DOT no takk"))
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn at mail dot eksempel dot no takk"))
    }

    @Test
    fun `masks bracketed dot and at`() {
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn(at)eksempel(dot)no takk"))
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn [at] eksempel [dot] no takk"))
    }

    @Test
    fun `masks fullwidth at and html entity`() {
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn\uFF20eksempel.no takk"))
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn&#64;eksempel.no takk"))
    }

    @Test
    fun `still masks normal email`() {
        assertEquals("mail [PROXY-EMAIL] takk", redact("mail navn@eksempel.no takk"))
    }

    @Test
    fun `keeps ordinary text with the word at`() {
        assertEquals("han sa at nav.no virker", redact("han sa at nav.no virker"))
        assertEquals("sjekk at det går bra", redact("sjekk at det går bra"))
        assertEquals("vi møtes at noon", redact("vi møtes at noon"))
        assertEquals("pris (a) og (b) i avtalen", redact("pris (a) og (b) i avtalen"))
    }
}
