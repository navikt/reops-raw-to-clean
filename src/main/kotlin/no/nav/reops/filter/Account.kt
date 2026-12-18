package no.nav.reops.filter

/** Validation of Norwegian bank account numbers (11 digits, last digit is a mod-11 check digit). */
internal object Account {
    private val WEIGHTS = intArrayOf(5, 4, 3, 2, 7, 6, 5, 4, 3, 2)

    /** [candidate] may contain dots and spaces; only the digits are validated. */
    fun isValid(candidate: String): Boolean {
        val d = IntArray(11)
        var n = 0
        for (c in candidate) {
            if (c !in '0'..'9') continue
            if (n == 11) return false
            d[n++] = c - '0'
        }
        if (n != 11) return false
        var sum = 0
        for (i in WEIGHTS.indices) sum += WEIGHTS[i] * d[i]
        val k = 11 - sum % 11
        return k != 10 && (if (k == 11) 0 else k) == d[10]
    }
}
