package no.nav.reops.filter

/** Validation of Norwegian organization numbers (9 digits, starts with 8 or 9, last digit is a mod-11 check digit). */
internal object OrgNumber {
    private val WEIGHTS = intArrayOf(3, 2, 7, 6, 5, 4, 3, 2)

    /** [candidate] may contain dots and spaces; only the digits are validated. */
    fun isValid(candidate: String): Boolean {
        val d = IntArray(9)
        var n = 0
        for (c in candidate) {
            if (c !in '0'..'9') continue
            if (n == 9) return false
            d[n++] = c - '0'
        }
        if (n != 9 || (d[0] != 8 && d[0] != 9)) return false
        var sum = 0
        for (i in WEIGHTS.indices) sum += WEIGHTS[i] * d[i]
        val k = 11 - sum % 11
        return k != 10 && (if (k == 11) 0 else k) == d[8]
    }
}
