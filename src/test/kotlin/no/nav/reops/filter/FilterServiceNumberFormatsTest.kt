package no.nav.reops.filter

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FilterServiceNumberFormatsTest {
    private val service = FilterService(SimpleMeterRegistry())

    private fun redact(input: String): String =
        service.filterEvent(TestEventFactory.eventWithData(input)).payload.data!!.get("text").asString()

    // IBAN contains the bank account number, so it leaks the account if it is not masked as a whole
    @Test
    fun `masks norwegian iban compact and in groups of four`() {
        assertEquals("IBAN [PROXY-ACCOUNT]", redact("IBAN NO9386011117947"))
        assertEquals("IBAN: [PROXY-ACCOUNT]", redact("IBAN: NO93 8601 1117 947"))
        assertEquals("fra [PROXY-ACCOUNT] i dag", redact("fra no9386011117947 i dag"))
    }

    @Test
    fun `keeps text that only looks a little like an iban`() {
        assertEquals("NOK 12345", redact("NOK 12345"))
        assertEquals("NO12 abc", redact("NO12 abc"))
        assertEquals("kode NO93860111179478", redact("kode NO93860111179478"))
    }

    @Test
    fun `masks phone in groups of four and two-three-three`() {
        assertEquals("tlf [PROXY-PHONE]", redact("tlf 9123 4567"))
        assertEquals("mobilnummer: [PROXY-PHONE]", redact("mobilnummer: 9123 4567"))
        assertEquals("tlf [PROXY-PHONE]", redact("tlf 91 234 567"))
        assertEquals("tlf [PROXY-PHONE]", redact("tlf 9123-4567"))
    }

    @Test
    fun `masks phone with nbsp and double spaces`() {
        assertEquals("tlf [PROXY-PHONE]", redact("tlf 91  23  45 67"))
        assertEquals("tlf [PROXY-PHONE]", redact("tlf 91\u00A023\u00A045\u00A067"))
        assertEquals("tlf [PROXY-PHONE]", redact("tlf 912\u00A034\u00A0567"))
    }

    @Test
    fun `masks phone with country code 47 but no plus after a phone word`() {
        assertEquals("Mobil: [PROXY-PHONE]", redact("Mobil: 4791234567"))
        assertEquals("tlf [PROXY-PHONE]", redact("tlf 47 91234567"))
    }

    @Test
    fun `keeps ten digits starting with 47 without a phone word`() {
        assertEquals("ordre 4791234567", redact("ordre 4791234567"))
    }

    @Test
    fun `keeps year ranges and dates in the four-four format`() {
        assertEquals("perioden 2023 2024", redact("perioden 2023 2024"))
        assertEquals("perioden 2023-2024", redact("perioden 2023-2024"))
        assertEquals("dato 2024 1231", redact("dato 2024 1231"))
    }

    @Test
    fun `masks account and orgnr with hyphens and nbsp`() {
        assertEquals("[PROXY-ACCOUNT]", redact("8601-11-17947"))
        assertEquals("[PROXY-ACCOUNT]", redact("8601\u00A011\u00A017947"))
        assertEquals("orgnr [PROXY-ORG-NUMBER]", redact("orgnr 974-760-673"))
        assertEquals("[PROXY-ORG-NUMBER]", redact("974-760-673"))
        assertEquals("[PROXY-ORG-NUMBER]", redact("974\u00A0760\u00A0673"))
    }
}
