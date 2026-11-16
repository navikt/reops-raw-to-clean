package no.nav.reops.filter

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FilterServiceOrgNumberVariantsTest {

    private fun filterService(): FilterService = FilterService(SimpleMeterRegistry())

    private fun redact(input: String): String {
        val service = filterService()
        return service.filterEvent(TestEventFactory.eventWithData(input)).payload.data!!.get("text").asString()
    }

    @Test
    fun `redacts org number basic`() {
        assertEquals("Org: [PROXY-ORG-NUMBER]", redact("Org: 987654325"))
    }

    @Test
    fun `redacts org number after underscore delimiter`() {
        assertEquals("my_org_[PROXY-ORG-NUMBER]", redact("my_org_987654325"))
    }

    @Test
    fun `redacts org number after colon delimiter`() {
        assertEquals("my-org:[PROXY-ORG-NUMBER] it's nice", redact("my-org:987654325 it's nice"))
    }

    @Test
    fun `redacts org number after hyphen delimiter`() {
        assertEquals("my-org-[PROXY-ORG-NUMBER]", redact("my-org-987654325"))
    }

    @Test
    fun `redacts org number after dot delimiter`() {
        assertEquals("org.[PROXY-ORG-NUMBER]", redact("org.987654325"))
    }

    @Test
    fun `redacts org number after slash delimiter`() {
        assertEquals("org/[PROXY-ORG-NUMBER]", redact("org/987654325"))
    }

    @Test
    fun `redacts org number after space delimiter`() {
        assertEquals("org [PROXY-ORG-NUMBER]", redact("org 987654325"))
    }

    @Test
    fun `redacts org number after pipe delimiter`() {
        assertEquals("org|[PROXY-ORG-NUMBER]", redact("org|987654325"))
    }

    @Test
    fun `redacts org number after equals delimiter`() {
        assertEquals("org=[PROXY-ORG-NUMBER]", redact("org=987654325"))
    }

    @Test
    fun `redacts org number after hash delimiter`() {
        assertEquals("org#[PROXY-ORG-NUMBER]", redact("org#987654325"))
    }

    @Test
    fun `redacts uuid that contains org-number-like suffix`() {
        val input = "AD748BD6-484B-416C-B444-aaa123456789"
        assertEquals("[PROXY-UUID]", redact(input))
    }

    // ── validation ───────────────────────────────────────────────────

    @Test
    fun `redacts valid org number in plain and grouped formats`() {
        assertEquals(
            "[PROXY-ORG-NUMBER], [PROXY-ORG-NUMBER], [PROXY-ORG-NUMBER]",
            redact("922939985, 922 939 985, 922.939.985")
        )
    }

    @Test
    fun `redacts org number in mva format`() {
        assertEquals("NO [PROXY-ORG-NUMBER] MVA", redact("NO 963033540 MVA"))
    }

    @Test
    fun `number with invalid check digit is left unchanged`() {
        assertEquals("ref 987654321", redact("ref 987654321"))
        assertEquals("ref 337197834", redact("ref 337197834"))
        assertEquals("ref 987 654 321", redact("ref 987 654 321"))
    }

    @Test
    fun `valid org number inside longer digit run or glued to letters is not redacted`() {
        assertEquals("9876543250", redact("9876543250"))
        assertEquals("abc987654325", redact("abc987654325"))
        assertEquals("987654325abc", redact("987654325abc"))
    }

    @Test
    fun `context word masks invalid org numbers`() {
        assertEquals("orgnr: [PROXY-ORG-NUMBER]", redact("orgnr: 123456789"))
        assertEquals("Org.nr [PROXY-ORG-NUMBER]", redact("Org.nr 123 456 789"))
        assertEquals("organisasjonsnummer=[PROXY-ORG-NUMBER]", redact("organisasjonsnummer=123456789"))
        assertEquals("foretaksnr:[PROXY-ORG-NUMBER]", redact("foretaksnr:123456789"))
    }

    @Test
    fun `context word does not mask longer digit runs or other words`() {
        assertEquals("orgnr 1234567890", redact("orgnr 1234567890"))
        assertEquals("storgnr 123456789", redact("storgnr 123456789"))
    }

    @Test
    fun `valid org number is redacted in url path and query`() {
        val service = filterService()
        val base = TestEventFactory.minimalEvent()
        val event = base.copy(payload = base.payload.copy(url = "/bedrift/987654325?ref=NO%20963033540%20MVA"))
        assertEquals("/bedrift/[PROXY-ORG-NUMBER]?ref=NO [PROXY-ORG-NUMBER] MVA", service.filterEvent(event).payload.url)
    }

    @Test
    fun `valid 9-digit json number is redacted and invalid is kept`() {
        val service = filterService()
        val base = TestEventFactory.minimalEvent()
        val event = base.copy(
            payload = base.payload.copy(
                data = TestEventFactory.jsonNode(mapOf("orgnr" to 987654325L, "antall" to 987654321L, "liten" to 12345L))
            )
        )
        val data = service.filterEvent(event).payload.data!!
        assertEquals("[PROXY-ORG-NUMBER]", data.get("orgnr").asString())
        assertEquals(987654321L, data.get("antall").asLong())
        assertEquals(12345L, data.get("liten").asLong())
    }

    @Test
    fun `org number counter only counts matches`() {
        val registry = SimpleMeterRegistry()
        val service = FilterService(registry)
        val base = TestEventFactory.minimalEvent()
        fun event(text: String) = base.copy(
            payload = base.payload.copy(
                screen = "1920x1080", url = "https://kake.no/", data = TestEventFactory.jsonNode(mapOf("text" to text))
            )
        )
        fun count(rule: String) = registry.find("redactions_total").tag("rule", rule).counter()?.count() ?: 0.0

        service.filterEvent(event("ref 987654321"))
        assertEquals(0.0, count("org_number"))
        service.filterEvent(event("987654325"))
        assertEquals(1.0, count("org_number"))
        service.filterEvent(event("orgnr: 123456789"))
        assertEquals(1.0, count("org_number_context"))
        assertEquals(1.0, count("org_number"))
    }
}
