package no.nav.reops.filter

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

// Synthetic organization numbers with computed mod-11 check digits.
class OrgNumberTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "987654325",
            "888888888",
            "922939985",
            "963033540", // remainder 11 gives check digit 0
            "800000009",
            "922 939 985",
            "922.939.985"
        ]
    )
    fun `accepts valid organization numbers`(candidate: String) {
        assertTrue(OrgNumber.isValid(candidate), candidate)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "987654321", // wrong check digit
            "912345670", // remainder gives check digit 10
            "123456789",
            "337197834", // valid mod-11 shape but must start with 8 or 9
            "98765432", // 8 digits
            "9876543250" // 10 digits
        ]
    )
    fun `rejects invalid organization numbers`(candidate: String) {
        assertFalse(OrgNumber.isValid(candidate), candidate)
    }
}
