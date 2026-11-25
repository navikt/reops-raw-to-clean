package no.nav.reops.filter

/** Validation of phone numbers found by [FilterPatterns.PHONE_REGEX] and handling of 8-digit JSON numbers. */
internal object Phone {
    private val COUNTRY_CODES: Set<String> = buildSet {
        addAll(listOf("1", "7"))
        addAll(
            ("20 27 30 31 32 33 34 36 39 40 41 43 44 45 46 48 49 51 52 53 54 55 56 57 58 60 61 62 63 64 65 66 " +
                "81 82 84 86 90 91 92 93 94 95 98").split(' ')
        )
        // Three-digit codes, grouped by the ITU ranges that are assigned
        for (c in 210..299) add(c.toString())
        for (c in 350..399) add(c.toString())
        for (c in 420..429) add(c.toString())
        for (c in 500..599) add(c.toString())
        for (c in 670..699) add(c.toString())
        for (c in 850..899) add(c.toString())
        for (c in 960..979) add(c.toString())
        for (c in 990..999) add(c.toString())
    }

    /** True if [match] is a phone number: Norwegian with a valid number plan and no date shape, or international. */
    fun isValid(match: String): Boolean {
        var digits = 0
        val d = IntArray(16)
        var plus = false
        for (c in match) {
            if (c == '+') plus = true
            if (c in '0'..'9') {
                if (digits == d.size) return false
                d[digits++] = c - '0'
            }
        }
        val international = plus || (digits >= 2 && d[0] == 0 && d[1] == 0)
        if (!international) {
            if (digits != 8) return false
            if (match.length == 8) return !isCompactDate(d, 0)
            // 4-4 grouping also looks like year ranges ("2023 2024") and dates ("2024 1231")
            if (match.length == 9 && match[4] !in '0'..'9') {
                val first = d[0] * 1000 + d[1] * 100 + d[2] * 10 + d[3]
                val second = d[4] * 1000 + d[5] * 100 + d[6] * 10 + d[7]
                if (first in 2000..2099 && second in 2000..2099) return false
                return !isCompactDate(d, 0)
            }
            return true
        }
        val i = if (plus) 0 else 2
        if (d[i] == 4 && d[i + 1] == 7) return digits - i - 2 == 8
        if (digits - i !in 9..15) return false
        for (len in 1..3) {
            var cc = 0
            for (k in 0 until len) cc = cc * 10 + d[i + k]
            // NANP (+1) and Russia/Kazakhstan (+7) numbers always have 10 digits after the country code
            if (cc.toString() in COUNTRY_CODES) return (cc != 1 && cc != 7) || digits - i - len == 10
        }
        return false
    }

    /** yyyymmdd or ddmmyyyy with a year in 1900-2099 and an existing calendar day. */
    fun isCompactDate(d: IntArray, from: Int): Boolean {
        fun num(a: Int, n: Int): Int {
            var r = 0
            for (k in a until a + n) r = r * 10 + d[from + k]
            return r
        }
        return validDate(num(0, 4), num(4, 2), num(6, 2)) || validDate(num(4, 4), num(2, 2), num(0, 2))
    }

    fun isCompactDate(number: String): Boolean {
        if (number.length != 8) return false
        val d = IntArray(8) { number[it] - '0' }
        return isCompactDate(d, 0)
    }

    private fun validDate(year: Int, month: Int, day: Int): Boolean {
        if (year !in 1900..2099 || month !in 1..12 || day < 1) return false
        val max = when (month) {
            2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
        return day <= max
    }

    private val PHONE_KEY = Regex("tlf|telefon|mobil|phone|cellphone|(?:^|[_.-])(?:tel|mob|cell)$", RegexOption.IGNORE_CASE)
    private val KEEP_KEY = Regex(
        "dato|date|time|tid|fom|tom|created|updated|count|antall|belop|beløp|amount|sum|total|size|length|" +
            "duration|(?:^|[_.-])id$|(?-i:[a-z]Id$)",
        RegexOption.IGNORE_CASE
    )

    /**
     * 8-digit JSON numbers are driven by the key: phone-like keys mask, date/count/id keys keep, and
     * unknown keys mask when the number fits the number plan and is not a date.
     */
    fun redactJsonNumber(value: Long, key: String?): Boolean {
        if (value !in 20_000_000..99_999_999) return false
        if (key != null) {
            if (PHONE_KEY.containsMatchIn(key)) return true
            if (KEEP_KEY.containsMatchIn(key)) return false
        }
        return !isCompactDate(value.toString())
    }
}
