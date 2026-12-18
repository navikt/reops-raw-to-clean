package no.nav.reops.filter

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FilterServicePhoneVariantsTest {

    private fun filterService(): FilterService = FilterService(SimpleMeterRegistry())

    private fun redact(input: String): String {
        val service = filterService()
        return service.filterEvent(TestEventFactory.eventWithData(input)).payload.data!!.get("text").asString()
    }

    @Test
    fun `redacts phone basic`() {
        assertEquals("Call me at [PROXY-PHONE]", redact("Call me at 98765432"))
    }

    // ── separated phone variants ─────────────────────────────────────
    //
    // Norwegian phone numbers are canonically written with spaces:
    // "987 65 432" (3+2+3) or "98 76 54 32" (2+2+2+2), and often prefixed
    // with "+47" or "0047". The bare [2-9]\d{7} pattern misses all of these,
    // leaking the full number — including in URL query params, where UrlPolicy
    // decodes %20 before redaction.

    @Test
    fun `redacts phone with 3-2-3 spacing`() {
        assertEquals("Ring [PROXY-PHONE]", redact("Ring 987 65 432"))
    }

    @Test
    fun `redacts phone with 2-2-2-2 spacing`() {
        assertEquals("Ring [PROXY-PHONE]", redact("Ring 98 76 54 32"))
    }

    @Test
    fun `redacts phone with +47 prefix`() {
        assertEquals("Ring [PROXY-PHONE]", redact("Ring +47 98765432"))
    }

    @Test
    fun `redacts phone with +47 prefix and spacing`() {
        assertEquals("Ring [PROXY-PHONE]", redact("Ring +47 987 65 432"))
    }

    @Test
    fun `redacts phone with 0047 prefix`() {
        assertEquals("Ring [PROXY-PHONE]", redact("Ring 004798765432"))
    }

    @Test
    fun `does not redact a year`() {
        assertEquals("i 2024 skjedde det", redact("i 2024 skjedde det"))
    }

    @Test
    fun `does not redact two unrelated short numbers`() {
        assertEquals("hylle 42 boks 987", redact("hylle 42 boks 987"))
    }

    @Test
    fun `redacts uuid containing phone-like start`() {
        val input = "Do not call me at AD748BD6-484B-416C-B444-84EE98765432 that's not a phone number, but a UUID"
        assertEquals("Do not call me at [PROXY-UUID] that's not a phone number, but a UUID", redact(input))
    }

    @Test
    fun `redacts uuid starting with phone-like digits`() {
        val input = "Nor should you call me at 98765432-484B-416C-B444-84EE98765432 that's also not a phone number, still a UUID"
        assertEquals("Nor should you call me at [PROXY-UUID] that's also not a phone number, still a UUID", redact(input))
    }

    @Test
    fun `redacts phone after underscore delimiter`() {
        assertEquals("my_phone_[PROXY-PHONE]", redact("my_phone_98765432"))
    }

    @Test
    fun `redacts phone after colon delimiter`() {
        assertEquals("my-phone:[PROXY-PHONE] it's nice", redact("my-phone:98765432 it's nice"))
    }

    @Test
    fun `redacts phone after hyphen delimiter`() {
        assertEquals("my-phone-[PROXY-PHONE]", redact("my-phone-98765432"))
    }

    @Test
    fun `redacts phone after dot delimiter`() {
        assertEquals("phone.[PROXY-PHONE]", redact("phone.98765432"))
    }

    @Test
    fun `redacts phone after slash delimiter`() {
        assertEquals("phone/[PROXY-PHONE]", redact("phone/98765432"))
    }

    @Test
    fun `redacts phone after space delimiter`() {
        assertEquals("phone [PROXY-PHONE]", redact("phone 98765432"))
    }

    @Test
    fun `redacts phone after pipe delimiter`() {
        assertEquals("phone|[PROXY-PHONE]", redact("phone|98765432"))
    }

    @Test
    fun `redacts phone after plus delimiter`() {
        assertEquals("phone+[PROXY-PHONE]", redact("phone+98765432"))
    }

    @Test
    fun `redacts phone after hash delimiter`() {
        assertEquals("phone#[PROXY-PHONE]", redact("phone#98765432"))
    }

    @Test
    fun `redacts phone inside parentheses`() {
        assertEquals("([PROXY-PHONE])", redact("(98765432)"))
    }

    // ── number plan, dates, formats and foreign numbers ─────────────

    @Test
    fun `keeps 8-digit numbers starting with 0 or 1`() {
        assertEquals("ref 08656353 og 19329975", redact("ref 08656353 og 19329975"))
    }

    @Test
    fun `keeps amounts grouped 2-3-3`() {
        assertEquals("sum 74 982 884", redact("sum 74 982 884"))
    }

    @Test
    fun `redacts dash separated phone numbers`() {
        assertEquals("Ring [PROXY-PHONE]", redact("Ring 67-92-62-96"))
        assertEquals("Ring [PROXY-PHONE]", redact("Ring +47-750-60-685"))
    }

    @Test
    fun `includes the parentheses of (+47)`() {
        assertEquals("Ring [PROXY-PHONE] nå", redact("Ring (+47) 401 07 698 nå"))
    }

    @Test
    fun `redacts foreign numbers with explicit prefix`() {
        assertEquals("[PROXY-PHONE]", redact("+46 70 824 22 53"))
        assertEquals("[PROXY-PHONE]", redact("0046 70 245 65 06"))
        assertEquals("[PROXY-PHONE]", redact("+45 54 97 33 48"))
        assertEquals("[PROXY-PHONE]", redact("+44 20 0453 0174"))
    }

    @Test
    fun `keeps long leading-zero ids that are not phone numbers`() {
        assertEquals("id 000123456789012", redact("id 000123456789012"))
    }

    @Test
    fun `keeps compact dates without phone context`() {
        assertEquals("dato 20201222 og 22122020", redact("dato 20201222 og 22122020"))
        assertEquals("fra 20201222", redact("fra 20201222"))
    }

    @Test
    fun `masks compact dates after a phone word`() {
        assertEquals("tlf: [PROXY-PHONE]", redact("tlf: 20201222"))
        assertEquals("ring meg på [PROXY-PHONE]", redact("ring meg på 20201222"))
        assertEquals("mobil=[PROXY-PHONE]", redact("mobil=22122020"))
    }

    @Test
    fun `does not chop a longer dash separated number`() {
        assertEquals("kode 12-92-10-23-01", redact("kode 12-92-10-23-01"))
    }

    @Test
    fun `json numbers follow the key`() {
        val service = filterService()
        val data = TestEventFactory.jsonNode(
            mapOf(
                "telefon" to 92102301L, "tlf" to 20201222L, "antall" to 92102301L,
                "verdi" to 92102301L, "dato" to 20201222L, "ukjent" to 20201222L, "liste" to listOf(92102301L)
            )
        )
        val event = TestEventFactory.minimalEvent().let { it.copy(payload = it.payload.copy(data = data)) }
        val out = service.filterEvent(event).payload.data!!
        assertEquals("[PROXY-PHONE]", out.get("telefon").asString())
        assertEquals("[PROXY-PHONE]", out.get("tlf").asString())
        assertEquals(92102301L, out.get("antall").asLong())
        assertEquals("[PROXY-PHONE]", out.get("verdi").asString())
        assertEquals(20201222L, out.get("dato").asLong())
        assertEquals(20201222L, out.get("ukjent").asLong())
        assertEquals("[PROXY-PHONE]", out.get("liste").get(0).asString())
    }
}

