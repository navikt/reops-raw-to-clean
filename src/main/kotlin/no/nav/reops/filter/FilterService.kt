package no.nav.reops.filter

import io.micrometer.core.instrument.MeterRegistry
import no.nav.reops.event.Event
import no.nav.reops.event.OptOutFilter
import org.springframework.stereotype.Service
import io.micrometer.core.instrument.Counter

@Service
class FilterService(meterRegistry: MeterRegistry) {
    private val rules: List<RedactionRule> = RuleSetFactory.create(meterRegistry)
    private val keyPolicy: KeyPolicy = DefaultPolicies.keyPolicy()
    private val urlPolicy: UrlPolicy = DefaultPolicies.urlPolicy()

    fun filterEvent(event: Event, optOutFilters: List<OptOutFilter>? = null): Event {
        val excludedLabels = optOutFilters.toExcludedLabels()

        val redactor = Redactor(rules, excludedLabels)
        val p = event.payload
        val traverser = Traverser(
            keyPolicy = keyPolicy, urlPolicy = urlPolicy, redactor = redactor
        )

        val sanitized = p.copy(
            website = p.website,
            id = p.id?.let { Fnr.redact(it) },
            hostname = p.hostname?.let { urlPolicy.redactUrl(it, redactor) },
            screen = p.screen?.let { urlPolicy.redactUrl(it, redactor) },
            language = p.language?.let { urlPolicy.redactUrl(it, redactor) },
            title = p.title?.let { urlPolicy.redactUrl(it, redactor) },
            url = p.url?.let { urlPolicy.redactUrl(it, redactor) },
            referrer = p.referrer?.let { urlPolicy.redactUrl(it, redactor) },
            name = p.name?.let { urlPolicy.redactUrl(it, redactor) },
            data = p.data?.let { traverser.transform(it) })

        return event.copy(payload = sanitized)
    }

    private companion object {
        private val OPT_OUT_LABEL_MAP: Map<OptOutFilter, String> = mapOf(
            OptOutFilter.UUID to "PROXY-UUID",
            OptOutFilter.NAME to "PROXY-NAME"
        )

        private fun List<OptOutFilter>?.toExcludedLabels(): Set<String> =
            this?.mapNotNull { OPT_OUT_LABEL_MAP[it] }?.toSet() ?: emptySet()
    }
}

internal object DefaultPolicies {
    fun keyPolicy(): KeyPolicy = KeyPolicy(
        preservedKeys = setOf("api_key", "device_id", "website"),
        droppedKeys = setOf("ip_address"),
        forcedValues = mapOf("ip" to "\$remote"),
        advertisingIdKeys = FilterPatterns.ADVERTISING_ID_KEYS
    )

    fun urlPolicy(): UrlPolicy = UrlPolicy(
        isNestedUrlField = { ctx ->
            ctx.depth == 2 && ctx.containerKey == "payload" && (ctx.key == "url" || ctx.key == "referrer")
        }, urlLikeKeys = setOf(
            "path",
            "href",
            "destinasjon",
            "url",
            "link",
            "pathname",
            "linkText",
            "destination",
            "url_path",
            "fra",
            "lenketekst",
            "lenkesti",
            "newLocation",
            "prevLocation"
        ), pathExcludedLabels = setOf("PROXY-FILEPATH")
    )

}

internal data class RedactionRule(
    val name: String,
    val label: String,
    val regex: Regex,
    val counter: Counter,
    val preserve: Boolean = false,
    val sanctioned: Boolean = false,
    // When true, this rule always runs, even if its label is in the caller's
    // excludedLabels set (e.g. UrlPolicy's pathExcludedLabels). Reserved for rules
    // whose pattern cannot occur in a legitimate URL path/query by construction —
    // see FilterPatterns.FILEPATH_HIGH_CONFIDENCE_REGEX.
    val alwaysEnforced: Boolean = false,
    // When set, a match is only replaced if the validator accepts it; rejected matches are left
    // for later rules and are not counted.
    val validator: ((String) -> Boolean)? = null,
    // When set, only this named group of a match is replaced; the rest of the match is kept.
    val maskGroup: String? = null,
    // When true, the rule matches on a percent-decoded copy of the text (%2F, %20, %C3%B8 count as the
    // characters they stand for) and replaces the matching span of the original.
    val encodingAware: Boolean = false,
    // When set, the rule is skipped unless the text contains this character. Only use it for a
    // character every match must contain; it saves the regex scan on the common text without it.
    val requiredChar: Char? = null,
    // Like requiredChar, for rules where no single character is required; the rule is skipped when it returns false.
    val precheck: ((String) -> Boolean)? = null
)

internal object RuleSetFactory {
    fun create(meterRegistry: MeterRegistry): List<RedactionRule> = listOf(
        keepRule(meterRegistry),
        rule("uuid", "PROXY-UUID", FilterPatterns.UUID_REGEX, meterRegistry, sanctioned = true),
        // Same output label ("PROXY-FILEPATH") for both — downstream consumers see one
        // placeholder value regardless of which branch matched. Only "low_confidence"
        // is ever excluded (see UrlPolicy.pathExcludedLabels); "high_confidence" is
        // alwaysEnforced so it still fires inside URL path-parts.
        rule(
            "filepath_high_confidence", "PROXY-FILEPATH", FilterPatterns.FILEPATH_HIGH_CONFIDENCE_REGEX,
            meterRegistry, alwaysEnforced = true
        ),
        rule("filepath_low_confidence", "PROXY-FILEPATH", FilterPatterns.FILEPATH_LOW_CONFIDENCE_REGEX, meterRegistry),
        // Context first: after e.g. "fnr:" the number is masked even if it fails validation.
        rule("fnr_context", "PROXY-FNR", FilterPatterns.FNR_CONTEXT_REGEX, meterRegistry, maskGroup = "num", encodingAware = true),
        rule("fnr", "PROXY-FNR", FilterPatterns.FNR_REGEX, meterRegistry, validator = Fnr::isValid, encodingAware = true),
        rule("navident", "PROXY-NAVIDENT", FilterPatterns.NAVIDENT_REGEX, meterRegistry),
        rule("email", "PROXY-EMAIL", FilterPatterns.EMAIL_REGEX, meterRegistry, requiredChar = '@'),
        rule(
            "email_obfuscated", "PROXY-EMAIL", FilterPatterns.EMAIL_OBFUSCATED_REGEX, meterRegistry,
            precheck = FilterPatterns::mayContainObfuscatedEmail
        ),
        rule("ip", "PROXY-IP", FilterPatterns.IP_REGEX, meterRegistry),
        rule("iban", "PROXY-ACCOUNT", FilterPatterns.IBAN_REGEX, meterRegistry),
        rule("phone_context", "PROXY-PHONE", FilterPatterns.PHONE_CONTEXT_REGEX, meterRegistry),
        rule("phone", "PROXY-PHONE", FilterPatterns.PHONE_REGEX, meterRegistry, validator = Phone::isValid),
        rule("address", "PROXY-ADDRESS", FilterPatterns.ADDRESS_REGEX, meterRegistry),
        rule("name", "PROXY-NAME", FilterPatterns.NAME_REGEX, meterRegistry),
        rule("secret_address", "PROXY-SECRET-ADDRESS", FilterPatterns.SECRET_ADDRESS_REGEX, meterRegistry),
        rule("account_context", "PROXY-ACCOUNT", FilterPatterns.ACCOUNT_CONTEXT_REGEX, meterRegistry),
        rule("account", "PROXY-ACCOUNT", FilterPatterns.ACCOUNT_REGEX, meterRegistry, validator = Account::isValid),
        rule("org_number_context", "PROXY-ORG-NUMBER", FilterPatterns.ORG_NUMBER_CONTEXT_REGEX, meterRegistry),
        rule(
            "org_number", "PROXY-ORG-NUMBER", FilterPatterns.ORG_NUMBER_REGEX, meterRegistry,
            validator = OrgNumber::isValid
        ),
        rule("license_plate", "PROXY-LICENSE-PLATE", FilterPatterns.LICENSE_PLATE_REGEX, meterRegistry),
        rule("search", "PROXY-SEARCH", FilterPatterns.SEARCH_REGEX, meterRegistry)
    )

    private fun keepRule(meterRegistry: MeterRegistry): RedactionRule = RedactionRule(
        name = "keep",
        label = "PROXY-KEEP",
        regex = FilterPatterns.KEEP_REGEX,
        counter = counter(meterRegistry, "keep"),
        preserve = true
    )

    private fun rule(
        name: String,
        label: String,
        regex: Regex,
        meterRegistry: MeterRegistry,
        sanctioned: Boolean = false,
        alwaysEnforced: Boolean = false,
        validator: ((String) -> Boolean)? = null,
        maskGroup: String? = null,
        encodingAware: Boolean = false,
        requiredChar: Char? = null,
        precheck: ((String) -> Boolean)? = null
    ): RedactionRule = RedactionRule(
        name = name,
        label = label,
        regex = regex,
        counter = counter(meterRegistry, name),
        preserve = false,
        sanctioned = sanctioned,
        alwaysEnforced = alwaysEnforced,
        validator = validator,
        maskGroup = maskGroup,
        encodingAware = encodingAware,
        requiredChar = requiredChar,
        precheck = precheck
    )

    private fun counter(meterRegistry: MeterRegistry, ruleName: String): Counter =
        Counter.builder("redactions_total").tag("rule", ruleName).register(meterRegistry)
}
