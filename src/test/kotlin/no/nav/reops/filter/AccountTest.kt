package no.nav.reops.filter

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

// Synthetic account numbers with computed mod-11 check digits.
class AccountTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "12345678903",
            "68601401111",
            "86011174258",
            "15000012340", // remainder 11 gives check digit 0
            "1234.56.78903",
            "1234 56 78903",
            "123456.78903"
        ]
    )
    fun `accepts valid account numbers`(candidate: String) {
        assertTrue(Account.isValid(candidate), candidate)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "12345678901", // wrong check digit
            "12345678904",
            "1234.56.78901",
            "123456789", // 9 digits
            "123456789030" // 12 digits
        ]
    )
    fun `rejects invalid account numbers`(candidate: String) {
        assertFalse(Account.isValid(candidate), candidate)
    }
}
