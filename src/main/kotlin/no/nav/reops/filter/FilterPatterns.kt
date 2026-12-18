package no.nav.reops.filter

internal object FilterPatterns {
    val KEEP_REGEX = Regex("((nav|test)[0-9]{6})")

    // 11 digits with up to three space, NBSP, dot or dash characters between the groups:
    // DDMMYYxxxxx, DDMMYY xxxxx, DD.MM.YY xxxxx or DD MM YY xxxxx. Validated by Fnr.isValid afterwards.
    private const val FNR_SEP = "[ \\u00A0.-]"
    private const val FNR_DIGITS =
        "(?:\\d{2}$FNR_SEP{1,3}\\d{2}$FNR_SEP{1,3}\\d{2}$FNR_SEP{1,3}\\d{5}|\\d{6}$FNR_SEP{0,3}\\d{5})"
    private const val FNR_CONTEXT_WORDS =
        "fnr|f\\.nr|fødselsnr|fødselsnummer|fødselsnummeret|fodselsnr|fodselsnummer|d-?nr|d-?nummer|d-?nummeret" +
            "|personnr|personnummer|personnummeret|ssn"

    // No letters or digits directly around the number, so digit runs inside hex strings and IDs are left alone.
    // Matches are only masked if Fnr.isValid accepts them.
    val FNR_REGEX = Regex("(?<![\\p{L}\\d])$FNR_DIGITS(?![\\p{L}\\d])")

    // After a context word (e.g. "fnr: ", "fødselsnummer=", "fnr01019012345") everything that looks like the
    // number is masked, even if it is glued to the word, fails validation or is longer than 11 digits.
    // The match runs from the first digit to the last digit before the first letter or line break;
    // group "num" is the span that is replaced, so the word and its separators are kept.
    val FNR_CONTEXT_REGEX = Regex(
        "(?<![\\p{L}\\d])(?iu:$FNR_CONTEXT_WORDS)(?:[ \\t\\u00A0]*[:=#._/|+@()\\[\\]{}\"'-]){0,3}[ \\t\\u00A0]*" +
            "(?<num>\\d(?:[^\\p{L}\\r\\n&#?\"']*\\d)?)"
    )
    // A JSON key that ends in a context word (fnr, userFnr, fødselsnummer) works as the context word for its value.
    val FNR_KEY_REGEX = Regex("(?<![\\p{L}])(?iu:$FNR_CONTEXT_WORDS)[^\\p{L}]*$")
    val NAVIDENT_REGEX = Regex("(?<![a-zA-Z0-9])[a-zA-Z]\\d{6}(?!\\d)")
    val EMAIL_REGEX = Regex("(?:mailto:)?[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    // Obfuscated addresses: navn(at)eksempel.no, navn[at]eksempel.no, navn (a) eksempel.no, navn＠eksempel.no
    // and navn at eksempel dot no. A bare " at " is common prose, so the word form needs " dot " (or (dot)) too.
    private const val OBF_LABEL = "[A-Za-z0-9-]+"
    private const val OBF_DOT_WORD = "(?:[ ]?[(\\[{](?i:dot)[)\\]}][ ]?|[ ](?i:dot)[ ])"
    private const val OBF_DOT = "(?:\\.|$OBF_DOT_WORD)"
    private const val OBF_AT_SYMBOL = "[ ]?(?:[(\\[{](?i:at|a)[)\\]}]|\uFF20|&#64;|&commat;)[ ]?"
    val EMAIL_OBFUSCATED_REGEX = Regex(
        "[A-Za-z0-9._%+-]+(?:$OBF_AT_SYMBOL$OBF_LABEL(?:$OBF_DOT$OBF_LABEL)*$OBF_DOT[A-Za-z]{2,}" +
            "|[ ](?i:at)[ ]$OBF_LABEL(?:$OBF_DOT_WORD$OBF_LABEL)*$OBF_DOT_WORD[A-Za-z]{2,})"
    )

    // Cheap check before the regex above runs; most text has none of these.
    fun mayContainObfuscatedEmail(text: String): Boolean =
        text.contains("at)", true) || text.contains("at]", true) || text.contains("at}", true) ||
            text.contains("(a)") || text.contains("[a]") || text.contains("{a}") ||
            text.contains('\uFF20') || text.contains("&#64;") || text.contains("&commat;") ||
            (text.contains(" at ", true) && text.contains("dot", true))

    val IP_REGEX = Regex("(?<!\\d)\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}(?!\\d)")
    // Norwegian IBAN: NO + 2 check digits + the 11-digit account number, compact or in groups of four.
    // Masked as a whole, otherwise the account number inside would stay visible.
    val IBAN_REGEX = Regex("(?<![\\p{L}\\d])(?i:NO)\\d{2}(?:[ \\u00A0]?\\d{4}){2}[ \\u00A0]?\\d{3}(?![\\p{L}\\d])")
    // Norwegian numbers (8 digits starting with 2-9) in plain, 2-2-2-2, 3-2-3 and 4-4 groupings with space or dash,
    // optionally with +47/0047/(+47). Other countries need an explicit + or 00 and are checked by Phone.isValid.
    // Dotted groupings are left out on purpose: they collide with IPv4 addresses and version numbers.
    // Never span lines.
    private const val PHONE_SEP = "(?:[ \\u00A0]{1,2}|-)"
    private const val PHONE_PREFIX = "(?:\\(\\+47\\)|(?:\\+|00)47)[ \\u00A0-]?"
    private const val PHONE_FOUR_FOUR = "[2-9]\\d{3}$PHONE_SEP\\d{4}(?![ \\u00A0-]\\d)"
    // 4-4 without a prefix must not be preceded by a digit group, or it would match inside card numbers and the like.
    private const val PHONE_NATIONAL =
        "[2-9]\\d{7}|[2-9]\\d{2}$PHONE_SEP\\d{2}$PHONE_SEP\\d{3}|[2-9]\\d(?:$PHONE_SEP\\d{2}){3}" +
            "|(?<!\\d[ \\u00A0-])$PHONE_FOUR_FOUR"
    // The prefix ends in a digit, so 4-4 after a prefix has its own branch without that guard.
    val PHONE_REGEX = Regex(
        "(?=[2-9+(0])(?<!\\d)(?<!\\d-)(?:(?:$PHONE_PREFIX)?(?:$PHONE_NATIONAL)|$PHONE_PREFIX$PHONE_FOUR_FOUR" +
            "|(?:\\+|00)(?!47)\\d(?:[ -]?\\d){7,14})" +
            "(?!\\d)(?!-\\d)"
    )

    // Directly after a phone word the number is masked even if it looks like a date (20201222), and 2-3-3
    // groupings (91 234 567) are accepted here but not in general, where they look like amounts.
    private const val PHONE_CONTEXT_WORDS =
        "tlf|tel(?:efon)?(?:nr|nummer)?|mob(?:il)?(?:nr|nummer)?|phone(?:[ _-]?(?:nr|no|number))?|ring(?: meg)?(?: på)?"
    val PHONE_CONTEXT_REGEX = Regex(
        "(?<!\\d)(?=\\d{2})(?<=(?<![\\p{L}\\d])(?iu:$PHONE_CONTEXT_WORDS)[\\s:=#._/|+@()\\[\\]{}-]{0,3})" +
            "(?:(?<!\\+)47[ \\u00A0]?)?(?:[2-9]\\d{7}|[2-9]\\d(?:[ \\u00A0]\\d{3}){2})(?!\\d)"
    )

    // Words that should never be treated as (parts of) a person's name.
    private val NAME_EXCLUSIONS = setOf(
        "Norge",
        "Bosatt",
    )

    private val NOT_EXCLUDED_WORD: String = run {
        val alt = NAME_EXCLUSIONS.joinToString("|") { Regex.escape(it) }
        // Capitalized word that is NOT one of the excluded words
        "(?!(?:$alt)\\b)[A-ZÆØÅ][a-zæøå]{1,20}"
    }

    val NAME_REGEX = Regex(
        "\\b$NOT_EXCLUDED_WORD[\\s.]$NOT_EXCLUDED_WORD(?:[\\s.]$NOT_EXCLUDED_WORD)*\\b"
    )

    private const val ADDRESS_WORD = "[\\p{Lu}][\\p{L}\\p{M}'’.-]*"
    private const val STREET_TYPE = "(?:gate|gata|gaten|vei|veien|veg|vegen|sti|stien|allé|alle|alléen|alleen|plass|plassen|torg|torget|bakken|svingen|lia|tunet)"
    private const val HOUSE_NUMBER = "\\d{1,4}(?:[ ]?[A-Za-z])?"
    private const val POSTAL_PLACE = "\\d{4}[ \\t]+$ADDRESS_WORD(?:[ \\t]+$ADDRESS_WORD)*"
    private const val STREET_NAME = "$ADDRESS_WORD(?:[ \\t]+(?:$ADDRESS_WORD|(?i:$STREET_TYPE)))*"
    private const val ADDRESS_LINE_BREAK = "(?:[ \\t]*,[ \\t]*|[ \\t]*\\r?\\n[ \\t]*|[ \\t]+)"

    // Full addresses need a postcode/place to distinguish them from product
    // names and numbers. Partial streets need a recognizable street suffix.
    // Run before NAME_REGEX: otherwise multiword streets/places are destroyed
    // before their address context can be recognized.
    val ADDRESS_REGEX = Regex(
        "\\b(?:" +
            "(?i:postboks|p\\.?o\\.?[ ]?box)[ \\t]+\\d+(?:[ \\t]+$ADDRESS_WORD)*" +
            "(?:$ADDRESS_LINE_BREAK$POSTAL_PLACE)?" +
            "|$STREET_NAME[ \\t]+$HOUSE_NUMBER$ADDRESS_LINE_BREAK$POSTAL_PLACE" +
            // Compound streets are case-insensitive, but stay within one word:
            // matching arbitrary lowercase words before a suffix swallows prose.
            "|(?:(?iu:[\\p{L}][\\p{L}\\p{M}'’.-]*$STREET_TYPE)|$STREET_NAME[ \\t]+(?i:$STREET_TYPE))" +
            "[ \\t]+$HOUSE_NUMBER" +
            "|$POSTAL_PLACE)\\b"
    )

    val SECRET_ADDRESS_REGEX = Regex("(?i)hemmelig(?:%20|\\s+)(?:20\\s*%(?:%20|\\s+))?adresse")
    // Optional dot, space, NBSP or hyphen between the groups of account and organization numbers
    private const val DIGIT_SEP = "[. \\u00A0-]?"
    // 11 digits: 4+2+5, optionally separated by dots, spaces, NBSP or hyphens
    private const val ACCOUNT_DIGITS = "\\d{4}$DIGIT_SEP\\d{2}$DIGIT_SEP\\d{5}"
    private const val ACCOUNT_CONTEXT_WORDS =
        "(?:bank)?konto(?:nr|nummer)?|account(?:[ _-]?(?:nr|no|number))?"

    // Matches are only masked if Account.isValid accepts them (mod-11).
    val ACCOUNT_REGEX = Regex("(?<![\\p{L}\\d])$ACCOUNT_DIGITS(?![\\p{L}\\d])")

    // Directly after a context word the number is masked even if the check digit is wrong.
    val ACCOUNT_CONTEXT_REGEX = Regex(
        "(?<!\\d)(?=\\d{2})(?<=(?<![\\p{L}\\d])(?iu:$ACCOUNT_CONTEXT_WORDS)[\\s:=#._/|+@()\\[\\]{}-]{0,3})$ACCOUNT_DIGITS(?!\\d)"
    )
    // 9 digits: plain or 3+3+3 separated by dots, spaces, NBSP or hyphens
    private const val ORG_NUMBER_DIGITS = "\\d{3}$DIGIT_SEP\\d{3}$DIGIT_SEP\\d{3}"
    private const val ORG_NUMBER_CONTEXT_WORDS =
        "org(?:\\.|[ -])?(?:nr|nummer|no)|organisasjons(?:nr|nummer)|foretaks(?:nr|nummer)|enhets(?:nr|nummer)"

    // Matches are only masked if OrgNumber.isValid accepts them (first digit 8 or 9, mod-11).
    val ORG_NUMBER_REGEX = Regex("(?<![\\p{L}\\d])$ORG_NUMBER_DIGITS(?![\\p{L}\\d])")

    // Directly after a context word the number is masked even if the check digit is wrong.
    val ORG_NUMBER_CONTEXT_REGEX = Regex(
        "(?<!\\d)(?=\\d{3})(?<=(?<![\\p{L}\\d])(?iu:$ORG_NUMBER_CONTEXT_WORDS)[\\s:=#._/|+@()\\[\\]{}-]{0,3})$ORG_NUMBER_DIGITS(?!\\d)"
    )
    val LICENSE_PLATE_REGEX = Regex("(?<![a-zA-Z])[A-Z]{2}\\s?\\d{5}(?!\\d)")
    // The value runs until the next '&' (next param), a '#' fragment marker, or
    // end of string. Spaces are part of the value: raw-to-clean URL-decodes the
    // query before matching (UrlPolicy), and raw spaces appear in tracked urls
    // when a SPA pushes unencoded prose into location.href. Stopping at the
    // first space leaked every word after the first downstream.
    val SEARCH_REGEX = Regex("[?&](?:q|query|search|k|ord)=[^&#]+")

    val UUID_REGEX = Regex("(?i)(?<![0-9a-f])[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(?![0-9a-f])")

    // Used only to preserve URL-like substrings in free-text (not for payload.url/referrer).
    // IMPORTANT: Preserve only path-part (up to ? or #). Query strings/fragments may contain PII.
    val URL_REGEX = Regex(
        pattern = """(?x)
            (?:
                https?://[A-Za-z0-9._\-]+(?:\.[A-Za-z0-9._\-]+)*(?::[0-9]+)?(?:/[\p{L}\p{M}A-Za-z0-9._\-/@%&=:]*)?
                |
                (?<![A-Za-z0-9._%+\-@])[A-Za-z0-9._\-]+\.[A-Za-z]{2,}/[\p{L}\p{M}A-Za-z0-9._\-/@%&=:]+
            )
        """.trimIndent(), options = setOf(RegexOption.COMMENTS)
    )

    // Characters allowed inside a single path segment / filename. Widened beyond plain
    // ASCII to also cover Norwegian letters and the punctuation that shows up in real
    // Windows/OneDrive filenames and document titles (commas, parens, apostrophes,
    // en/em dashes) — without this, a match stops at the first non-ASCII character and
    // everything after it (often the most sensitive part, e.g. a case document title)
    // is left unredacted next to the placeholder.
    private const val SEGMENT_CHARS = "A-Za-z0-9ÆØÅæøå._\\-\\s%,()'\u2013\u2014"

    // High-confidence: patterns that cannot occur in a legitimate web URL path or query
    // string, by construction of the URL/URI spec (no valid http(s) URL contains a raw
    // drive letter root, a raw UNC path, or the file: scheme). Safe to redact everywhere,
    // including inside fields otherwise treated as URLs (see UrlPolicy/RedactionRule.alwaysEnforced).
    val FILEPATH_HIGH_CONFIDENCE_REGEX = Regex(
        """(?x)
            (?:
                [A-Za-z]:[/\\]
                (?:[$SEGMENT_CHARS]+[/\\])*
                [$SEGMENT_CHARS]+
                (?:\.[A-Za-z0-9]{1,10})?
                |
                \\\\[$SEGMENT_CHARS]+\\[$SEGMENT_CHARS]+
                (?:\\[$SEGMENT_CHARS]+)*
                (?:\\[$SEGMENT_CHARS]+(?:\.[A-Za-z0-9]{1,10})?)?
                |
                file:///
                [$SEGMENT_CHARS/%:]+
                (?:\.[A-Za-z0-9]{1,10})?
            )
        """.trimIndent(), options = setOf(RegexOption.COMMENTS)
    )

    // Low-confidence: generic absolute/relative multi-segment paths. Structurally
    // indistinguishable from a real URL route (e.g. "/soknad/behandling/123.html"), so
    // this is excluded from the path-part of fields classified as URLs (UrlPolicy) to
    // avoid false-positiving legitimate, publicly-routable page paths.
    val FILEPATH_LOW_CONFIDENCE_REGEX = Regex(
        """(?x)
            (?:
                (?:(?:/[A-Za-z0-9._\-]+(?:/[A-Za-z0-9._\-]+)+(?:\.[A-Za-z0-9]{1,10})?)
                |
                (?:/(?=.*[A-Za-z])[A-Za-z0-9._\-]+\.[A-Za-z0-9]{1,10}))
                |
                (?:\./|\.\./|~/)
                (?:[A-Za-z0-9._\-]+/)*
                [A-Za-z0-9._\-]+
                (?:\.[A-Za-z0-9]{1,10})?
            )
        """.trimIndent(), options = setOf(RegexOption.COMMENTS)
    )

    val ADVERTISING_ID_KEYS: Set<String> = setOf(
        "idfa", "idfv", "adid", "gaid", "android_id", "aaid", "msai", "advertising_id"
    )
}
