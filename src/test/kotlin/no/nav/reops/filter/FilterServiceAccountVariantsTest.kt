package no.nav.reops.filter

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FilterServiceAccountVariantsTest {

    private fun filterService(): FilterService = FilterService(SimpleMeterRegistry())

    private fun redact(input: String): String {
        val service = filterService()
        return service.filterEvent(TestEventFactory.eventWithData(input)).payload.data!!.get("text").asString()
    }

    @Test
    fun `redacts bank account basic`() {
        assertEquals("Account: [PROXY-ACCOUNT]", redact("Account: 1234.56.78903"))
    }

    @Test
    fun `redacts bank account after underscore delimiter`() {
        assertEquals("my_account_[PROXY-ACCOUNT]", redact("my_account_1234.56.78903"))
    }

    @Test
    fun `redacts bank account after colon delimiter`() {
        assertEquals("my-account:[PROXY-ACCOUNT] it's nice", redact("my-account:1234.56.78903 it's nice"))
    }

    @Test
    fun `redacts bank account after hyphen delimiter`() {
        assertEquals("my-account-[PROXY-ACCOUNT]", redact("my-account-1234.56.78903"))
    }

    @Test
    fun `redacts bank account after slash delimiter`() {
        assertEquals("account/[PROXY-ACCOUNT]", redact("account/1234.56.78903"))
    }

    @Test
    fun `redacts bank account after space delimiter`() {
        assertEquals("account [PROXY-ACCOUNT]", redact("account 1234.56.78903"))
    }

    @Test
    fun `redacts bank account after pipe delimiter`() {
        assertEquals("account|[PROXY-ACCOUNT]", redact("account|1234.56.78903"))
    }

    @Test
    fun `redacts bank account after equals delimiter`() {
        assertEquals("account=[PROXY-ACCOUNT]", redact("account=1234.56.78903"))
    }

    @Test
    fun `redacts bank account after hash delimiter`() {
        assertEquals("account#[PROXY-ACCOUNT]", redact("account#1234.56.78903"))
    }

    @Test
    fun `redacts 11 digit account without dots as fnr or account`() {
        val result = redact("account:12345678901")
        assertTrue(result == "account:[PROXY-ACCOUNT]" || result == "account:[PROXY-FNR]")
    }

    // ── validation ───────────────────────────────────────────────────

    @Test
    fun `redacts valid account number in all formats`() {
        assertEquals(
            "[PROXY-ACCOUNT], [PROXY-ACCOUNT], [PROXY-ACCOUNT], [PROXY-ACCOUNT]",
            redact("12345678903, 1234.56.78903, 1234 56 78903, 123456.78903")
        )
    }

    @Test
    fun `account with 0 as check digit from remainder 11 is redacted`() {
        assertEquals("[PROXY-ACCOUNT]", redact("15000012340"))
    }

    @Test
    fun `number with invalid check digit is left unchanged`() {
        assertEquals("ordre 12345678901", redact("ordre 12345678901"))
        assertEquals("ordre 1234 56 78901", redact("ordre 1234 56 78901"))
        assertEquals("ordre 060131.73109", redact("ordre 060131.73109"))
    }

    @Test
    fun `valid account glued to letters is not redacted`() {
        val hex = "e8db5d7ae1786860140111111cda54091e60e01d"
        assertEquals(hex, redact(hex))
        assertEquals("abc12345678903", redact("abc12345678903"))
        assertEquals("12345678903abc", redact("12345678903abc"))
    }

    @Test
    fun `valid account inside longer digit run is not redacted`() {
        assertEquals("123456789030", redact("123456789030"))
    }

    @Test
    fun `context word masks invalid account numbers`() {
        assertEquals("konto: [PROXY-ACCOUNT]", redact("konto: 1234.56.78901"))
        assertEquals("Kontonr [PROXY-ACCOUNT]", redact("Kontonr 1234 56 78901"))
        assertEquals("bankkonto=[PROXY-ACCOUNT]", redact("bankkonto=12345678901"))
        assertEquals("kontonummer:[PROXY-ACCOUNT]", redact("kontonummer:1234.56.78901"))
        assertEquals("account_number=[PROXY-ACCOUNT]", redact("account_number=12345678901"))
    }

    @Test
    fun `context word inside another word does not count`() {
        assertEquals("kontonr2 12345678901", redact("kontonr2 12345678901"))
        assertEquals("ukonto 12345678901", redact("ukonto 12345678901"))
    }

    @Test
    fun `context word does not mask longer digit runs`() {
        assertEquals("konto 123456789012", redact("konto 123456789012"))
    }

    @Test
    fun `valid account is redacted in url query`() {
        val service = filterService()
        val base = TestEventFactory.minimalEvent()
        val event = base.copy(payload = base.payload.copy(url = "/betal?konto=1234%2056%2078903"))
        assertEquals("/betal?konto=[PROXY-ACCOUNT]", service.filterEvent(event).payload.url)
    }

    @Test
    fun `redacts valid account integers in fields and arrays`() {
        val base = TestEventFactory.minimalEvent()
        val input = TestEventFactory.jsonNode(mapOf(
            "kontonummer" to 12345678903L,
            "verdier" to listOf(12345678903L)
        ))
        val event = base.copy(payload = base.payload.copy(data = input))
        val expected = TestEventFactory.jsonNode(mapOf(
            "kontonummer" to "[PROXY-ACCOUNT]",
            "verdier" to listOf("[PROXY-ACCOUNT]")
        ))

        assertEquals(expected, filterService().filterEvent(event).payload.data)
    }

    @Test
    fun `keeps account integers with an invalid check digit and decimal values`() {
        val base = TestEventFactory.minimalEvent()
        val input = TestEventFactory.jsonNode(mapOf(
            "kontonummer" to 12345678901L,
            "belop" to 12345678903.0
        ))
        val event = base.copy(payload = base.payload.copy(data = input))

        assertEquals(input, filterService().filterEvent(event).payload.data)
    }

    @Test
    fun `account counter only counts matches`() {
        val registry = SimpleMeterRegistry()
        val service = FilterService(registry)
        val base = TestEventFactory.minimalEvent()
        fun event(text: String) = base.copy(
            payload = base.payload.copy(
                screen = "1920x1080", url = "https://kake.no/", data = TestEventFactory.jsonNode(mapOf("text" to text))
            )
        )
        fun count(rule: String) = registry.find("redactions_total").tag("rule", rule).counter()?.count() ?: 0.0

        service.filterEvent(event("ordre 12345678901"))
        assertEquals(0.0, count("account"))
        service.filterEvent(event("12345678903"))
        assertEquals(1.0, count("account"))
        service.filterEvent(event("konto: 12345678901"))
        assertEquals(1.0, count("account_context"))
        assertEquals(1.0, count("account"))
    }
}
