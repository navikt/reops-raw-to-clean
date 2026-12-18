package no.nav.reops.filter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class PhoneTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "92102301", "92 10 23 01", "921 02 301", "92-10-23-01", "921-02-301",
            "+47 92102301", "+4792102301", "0047 92 10 23 01", "(+47) 921 02 301", "+47-921-02-301",
            "+46 70 824 22 53", "0046 70 245 65 06", "+45 54 97 33 48", "+44 20 0453 0174", "+1 202 555 0143"
        ]
    )
    fun `accepts phone numbers`(match: String) {
        assertTrue(Phone.isValid(match), match)
    }

    @ParameterizedTest
    @ValueSource(strings = ["20201222", "22122020", "19991231", "000123456789", "+47 9210230", "+012345678", "+1 2345"])
    fun `rejects dates, unknown country codes and wrong lengths`(match: String) {
        assertFalse(Phone.isValid(match), match)
    }

    @Test
    fun `compact dates are recognised`() {
        assertTrue(Phone.isCompactDate("20240229"))
        assertFalse(Phone.isCompactDate("20230229"))
        assertFalse(Phone.isCompactDate("92102301"))
    }

    @Test
    fun `json numbers are driven by the key`() {
        assertTrue(Phone.redactJsonNumber(92102301, "telefon"))
        assertTrue(Phone.redactJsonNumber(20201222, "mobil"))
        assertFalse(Phone.redactJsonNumber(92102301, "antall"))
        assertFalse(Phone.redactJsonNumber(92102301, "userId"))
        assertTrue(Phone.redactJsonNumber(92102301, "verdi"))
        assertFalse(Phone.redactJsonNumber(20201222, "verdi"))
        assertFalse(Phone.redactJsonNumber(12345678, "verdi"))
    }
}
