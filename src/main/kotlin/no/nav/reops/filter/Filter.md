# Privacy Filter – Design and Rules

This privacy filter is implemented as a small pipeline of independent components.
Each component has exactly one responsibility, making the system easy to understand,
extend, and maintain.

---

## Architecture Overview

```
Event
 └─ FilterService
      ├─ KeyPolicy   → structural decisions (drop / preserve / force)
      ├─ UrlPolicy   → context decisions (what is a URL, path vs query behavior)
      ├─ Redactor    → regex-based value redaction (+ preservation placeholders)
      └─ Traverser   → recursive traversal + orchestration
```

| Component       | Responsibility                                                                       |
|-----------------|--------------------------------------------------------------------------------------|
| `FilterService` | Composition root. Wires everything together and applies policies to an event.        |
| `KeyPolicy`     | Key-based business rules: drop fields, preserve trusted values, force anonymization. |
| `UrlPolicy`     | Defines what is a URL field and how URLs are sanitized (path vs query).              |
| `Redactor`      | Applies regex rules and preservation/restoration (URL-like substrings).              |
| `Traverser`     | Walks nested data structures and delegates decisions to the policies.                |

Responsibilities are isolated:
- Structural rules do not know about regexes.
- Regex rules do not know about traversal.
- URL behavior is contained in one place.

---

## Data Flow

1. `FilterService` receives an `Event`
2. Payload header fields are copied, with redaction applied to every field:
   - `payload.hostname`, `payload.screen`, `payload.language`,
     `payload.title`, `payload.url`, `payload.referrer`, `payload.name`
   - `payload.id` has FNR-only redaction (context word or valid FNR, no other rules)
3. `UrlPolicy` sanitizes URL-like values (path vs query handling)
4. `Traverser` walks `payload.data` recursively:
   - Applies `KeyPolicy` for structural decisions
   - Uses `UrlPolicy` to detect URL contexts / URL-like keys
   - Uses `Redactor` to sanitize string values
   - All keys are redacted — there are no exclusions
5. The sanitized event is returned

All behavior is deterministic and enforced by the test suite.

---

## Filter Model

The filter is built around **three independent layers**:

1. Structural transforms (key-based behavior)
2. URL policy (context-based handling)
3. Redaction rules (value-based detection)

Each layer solves a different problem and does not depend on the others.

---

## 1. Structural Transforms (Key-based rules)

These rules are applied based on the **field name**, before any regex-based redaction.

| Key / Condition                                                                                    | Behavior                   | Output              |
|----------------------------------------------------------------------------------------------------|----------------------------|---------------------|
| `ip_address`                                                                                       | Remove field completely    | *(key is dropped)*  |
| `ip`                                                                                               | Replace with remote marker | `"$remote"`         |
| `api_key`                                                                                          | Always preserved           | unchanged           |
| `device_id`                                                                                        | Always preserved           | unchanged           |
| `website`                                                                                          | Always preserved           | unchanged           |
| Advertising IDs:<br>`idfa`, `idfv`, `gaid`, `adid`, `android_id`, `aaid`, `msai`, `advertising_id` | Force anonymization        | `"[PROXY-ADVERTISING-ID]"`         |
| Any map / list / set / array                                                                       | Traversed recursively      | structure preserved |

**Purpose:**  
Structural rules express business decisions about what is trusted, dropped, or forced
to anonymized values. No regex is involved here.

---

## 2. URL Policy (Context-based handling)

The filter distinguishes between:

- **Strict URL fields** (known URL semantics): handled as URLs.
- **URL-like keys** (navigation/link fields): handled as URLs when the value is a string.

| Location / Key (string values)                                                                                                                              | URL handling                                                        |
|-------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------|
| `payload.url`                                                                                                                                               | Treated as URL                                                      |
| `payload.referrer`                                                                                                                                          | Treated as URL                                                      |
| `payload.data.payload.url`                                                                                                                                  | Treated as URL *(nested inside `payload.data`)*                     |
| `payload.data.payload.referrer`                                                                                                                             | Treated as URL *(nested inside `payload.data`)*                     |
| URL-like keys anywhere in `payload.data`, such as `url`, `href`, `path`, `pathname`, `link`, `destination`, `lenkesti`, `newLocation`, `prevLocation`, etc. | Treated as URL (path vs query handling; filepath exclusion on path) |
| Any other field                                                                                                                                             | Treated as a normal string                                          |

For URL handling:

1. The value is split into:
   - **Path-part** (before `?`)
   - **Query string** (from `?` and onward)
2. Redaction is applied to both parts, but with different rule sets.

### URL rule exclusions

| URL section  | Disabled rules              | Why                                                                                                    |
|--------------|------------------------------|----------------------------------------------------------------------------------------------------------|
| Path-part    | `filepath_low_confidence`   | Prevent false positives where URL paths resemble filesystem paths (generic multi-segment paths)         |
| Query string | *(none)*                     | Query strings often contain real PII and must be fully sanitized                                         |

`filepath_high_confidence` (Windows drive-letter roots, UNC paths, `file://` scheme) is
**never** excluded, even in a URL path-part — none of those can occur in a legitimate
http(s) URL by construction of the URL spec, so there's no ambiguity to protect against.
Both rules emit the same `[PROXY-FILEPATH]` placeholder.

**Purpose:**  
URL paths are treated as identifiers and routing data.  
Query strings are treated as user input and are fully sanitized.

---

## 3. Redaction Rules (Value-based, Regex)

These rules apply to all string values unless explicitly excluded (e.g. URL path-part excludes `PROXY-FILEPATH`).

For a single event, the Kafka `x-opt-out-filters` header can disable the `name` or
`uuid` rule, or both. Values are case-insensitive and can be comma-separated or
in a JSON-style array; unknown values are ignored and the header is limited to 50
characters. Name redaction is enabled by default. Unlike UUID opt-out, name opt-out
does not shield matching spans from other rules: an overlapping email, address or
search query can still be redacted. Structural and URL policies remain in effect.
URL query strings are decoded before filtering, including when names are opted out.

| Rule                | Label                  | Detects                                        | Output                   |
|---------------------|------------------------|------------------------------------------------|--------------------------|
| UUID                | `PROXY-UUID`           | UUIDs (`xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx`) | `[PROXY-UUID]`           |
| File path (high-confidence: drive-letter, UNC, `file://`) | `PROXY-FILEPATH` | Filesystem paths that can never be a valid URL path/query | `[PROXY-FILEPATH]` |
| File path (low-confidence: generic multi-segment paths)   | `PROXY-FILEPATH` | Filesystem paths, ambiguous with real URL routes (excluded from URL path-part, see above) | `[PROXY-FILEPATH]` |
| National ID (FNR) after context word | `PROXY-FNR`  | Digits after `fnr`, `f.nr`, `fødselsnr`, `fødselsnummer`, `d-nr`, `d-nummer`, `personnr`, `personnummer`, `ssn`, with any padding (spaces, NBSP, quotes) or up to three separators in between. Masks from the first digit to the last digit before the next letter, line break, `&`, `#`, `?` or quote, whatever the digit count, separators or check digits. Metric tag `fnr_context` | `[PROXY-FNR]` |
| National ID (FNR)   | `PROXY-FNR`            | Valid fødselsnummer, d-nummer (day + 40) and synthetic Dolly (month + 40) / Tenor (month + 80) identities. See [FNR validation](#fnr-validation) | `[PROXY-FNR]`            |
| NAV ident           | `PROXY-NAVIDENT`       | `X123456` format                               | `[PROXY-NAVIDENT]`       |
| Email               | `PROXY-EMAIL`          | Email addresses. Skipped without a regex scan when the text has no `@` | `[PROXY-EMAIL]`          |
| Email (obfuscated)  | `PROXY-EMAIL`          | `navn(at)eksempel.no`, `[at]`, `{at}`, `(a)`, `＠`, `&#64;` and `navn at eksempel dot no`. A bare ` at ` is only masked together with a `dot` word. Skipped by a cheap precheck on most text. Known false positive: `punkt (a) nav.no` | `[PROXY-EMAIL]`          |
| IP address          | `PROXY-IP`             | IPv4 strings                                   | `[PROXY-IP]`             |
| Phone after context word | `PROXY-PHONE`     | 8 digits (2-9 first) directly after `tlf`, `telefon`, `mobil`, `phone`, `ring (meg) (på)`, also when they look like a date, with `47` in front, or grouped 2-3-3 (`91 234 567`). Metric tag `phone_context` | `[PROXY-PHONE]` |
| Phone               | `PROXY-PHONE`          | Norwegian 8-digit numbers (plain, 3-2-3, 2-2-2-2 and 4-4; separators are space, NBSP, up to two spaces, or `-`; 4-4 that looks like a year range or a date is kept unless `+47`, `0047` or `(+47)` comes first) and international numbers with `+`/`00`, see [Phone validation](#phone-validation) | `[PROXY-PHONE]`          |
| Name                | `PROXY-NAME`           | Full-name patterns (space or dot separated)    | `[PROXY-NAME]`           |
| Address             | `PROXY-ADDRESS`        | Postal address-like patterns                   | `[PROXY-ADDRESS]`        |
| Secret address      | `PROXY-SECRET-ADDRESS` | “hemmelig adresse”                             | `[PROXY-SECRET-ADDRESS]` |
| Account number after context word | `PROXY-ACCOUNT` | 11 digits directly after `konto`, `kontonr`, `kontonummer`, `bankkonto`, `account` (also with invalid check digit). Metric tag `account_context` | `[PROXY-ACCOUNT]` |
| IBAN                | `PROXY-ACCOUNT`        | Norwegian IBAN (`NO` + 13 digits, compact or in groups of four), masked as a whole. Metric tag `iban` | `[PROXY-ACCOUNT]`        |
| Account number      | `PROXY-ACCOUNT`        | Valid 11-digit account numbers (mod-11, groups separated by dot, space, NBSP or `-`), see [Account validation](#account-validation) | `[PROXY-ACCOUNT]`        |
| Organization number after context word | `PROXY-ORG-NUMBER` | 9 digits directly after `orgnr`, `org.nr`, `organisasjonsnummer`, `foretaksnr`, `enhetsnr` (also with invalid check digit). Metric tag `org_number_context` | `[PROXY-ORG-NUMBER]` |
| Organization number | `PROXY-ORG-NUMBER`     | Valid 9-digit organization numbers, see [Organization number validation](#organization-number-validation) | `[PROXY-ORG-NUMBER]`     |
| License plate       | `PROXY-LICENSE-PLATE`  | `AB12345` format                               | `[PROXY-LICENSE-PLATE]`  |
| Search query        | `PROXY-SEARCH`         | `?q=`, `?search=` etc                          | `[PROXY-SEARCH]`         |

### Account validation

`Account.isValid` decides whether an 11-digit candidate is masked by the `account` rule:

- Formats: `ddddddddddd`, `dddd.dd.ddddd`, `dddd dd ddddd` (dots and spaces may be mixed or omitted).
- No letter or digit may be directly before or after the number.
- The last digit must be the mod-11 check digit (weights 5,4,3,2,7,6,5,4,3,2). A remainder giving 10 is invalid.
- Invalid candidates are left unchanged for later rules and are not counted in the `account` metric.
- About 1 in 11 random 11-digit numbers passes the check, so some false positives remain.
- In `payload.data`, positive 11-digit JSON integers use the same check digit validation, after FNR validation. The account field name does not override the check, and leading zeros are not restored.
- `payload.id` only has FNR redaction, so account numbers there are not masked.

### Phone validation

`Phone.isValid` decides whether a match of the `phone` rule is masked:

- Norwegian numbers: 8 digits starting with 2-9, written plain, `dd dd dd dd`, `ddd dd ddd` or `dddd dddd` (space or dash), optionally prefixed with `+47`, `0047` or `(+47)`. The prefix is part of the match. Without a prefix, `dddd dddd` is not matched right after another digit group, so it does not match inside card numbers.
- Numbers starting with 0 or 1 are not phone numbers. Dotted groupings are not matched, since they collide with IPv4 addresses (masked as `PROXY-IP`) and version numbers.
- Plain 8-digit numbers that form a valid date (`yyyymmdd` or `ddmmyyyy`, year 1900-2099) are kept, unless a phone word directly precedes them (`phone_context` rule).
- International numbers need an explicit `+` or `00`, a known country code and 9-15 digits (`+1`/`+7` need 10 digits after the code). Zero-padded ids are therefore kept.
- 8-digit JSON numbers (20000000-99999999) are driven by the key: phone keys (`tlf`, `telefon`, `mobil`, `phone`) mask, date/count/id keys (`dato`, `antall`, `id`, `beløp`, ...) keep, other keys mask unless the number is a valid date. Keys are kept for array elements.
- `payload.id` only has FNR redaction, so phone numbers there are not masked.

### Organization number validation

`OrgNumber.isValid` decides whether a 9-digit candidate is masked by the `org_number` rule:

- Formats: `ddddddddd`, `ddd ddd ddd`, `ddd.ddd.ddd`, and `NO ddddddddd MVA` (only the number is replaced).
- No letter or digit may be directly before or after the number.
- The first digit must be 8 or 9, and the last digit must be the mod-11 check digit (weights 3,2,7,6,5,4,3,2).
- Invalid candidates are left unchanged and are not counted in the `org_number` metric.
- 9-digit JSON numbers in `payload.data` are validated the same way.
- About 2 % of random 9-digit numbers pass, so some false positives remain.
- `payload.id` only has FNR redaction, so organization numbers there are not masked.

### FNR validation

`Fnr.isValid` decides whether an 11-digit candidate is masked by the `fnr` rule:

- Formats: 11 digits, or digits in groups of `ddmmyy` + `xxxxx` or `dd` `mm` `yy` + `xxxxx`, with up to three
  spaces, non-breaking spaces, dots or dashes between the groups (`158190  10029`, `15 81 90 10029`, `15-81-90-10029`).
- No letter or digit may be directly before or after the number, so digit runs inside hex strings,
  longer IDs and words are not treated as fnr.
- The date must exist (29 February only when the two-digit year is divisible by 4; year `00` counts as the leap year 2000, as in Skatteetaten's validator) and both mod-11 check digits must match.
- Invalid candidates are left unchanged for later rules (e.g. `account`), and are not counted in the
  `fnr` metric.
- JSON numbers in `payload.data`: only integers with exactly 11 digits are validated. Numbers are never padded
  with a leading `0`, so 10-digit values such as unix timestamps are left alone.
- `payload.id` and URLs in free text use the same logic (context word or valid fnr).
  The fnr rules match on a percent-decoded copy of the text, in free text, free-text URLs and URL fields alike:
  `%2F`, `%20`, `%3A` and UTF-8 sequences such as `f%C3%B8dselsnummer` count as the characters they stand for.
  Only the number is replaced, so the encoding around it is left as it was.
- A JSON key that ends in a context word (`fnr`, `userFnr`, `fødselsnummer`) is context for its value: every
  integer and every string starting with digits is masked, also in arrays under the key.
  Other keys, such as `fnrCount`, are not context.
  A space ends a URL in free text, so a number with a space inside (`nav.no/x/158190 10029`) is split and only
  the part before the space is seen as part of the URL.
- Sources: Skatteetaten's [validator](https://skatteetaten.github.io/folkeregisteret-api-dokumentasjon/dokumenter/foedselsEllerDNummerValidator.js)
  (check digit weights, d-nummer, synthetic month + 80) and [synthetic numbers](https://skatteetaten.github.io/folkeregisteret-api-dokumentasjon/test-for-konsumenter/).
  Dolly (month + 40) is not confirmed against a published source and is kept on purpose.
- Only today's check-digit rule is supported. Numbers issued from 1 January 2032 accept more values for
  the first check digit and must be added before then
  ([Skatteetaten](https://skatteetaten.github.io/folkeregisteret-api-dokumentasjon/nytt-fodselsnummer-fra-2032/)).

---

## 4. Preserved Patterns

Some values are temporarily replaced with placeholders to avoid accidental redaction,
then restored unchanged after rule application.

| Pattern                              | Reason                                                                                            |
|--------------------------------------|---------------------------------------------------------------------------------------------------|
| URL-like substrings (free-text only) | Avoid redacting legitimate routing/link text inside normal strings (not `payload.url`/`referrer`) |
| `nav123456`, `test654321`            | Explicitly allowed identifiers (matched by a "keep" rule and not replaced)                        |
| UUID spans (when UUID rule opted out) | UUID is a **sanctioned** pattern. Even when `OptOutFilter.UUID` is active (UUID rule excluded), UUID-shaped spans are preserved as placeholders before other rules run, then restored — preventing any other rule from partially matching inside a UUID. |

Notes:
- UUIDs are **redacted** (`[PROXY-UUID]`) on all fields. The only exception is the `payload.website` field
  (a typed `UUID`, passed through without redaction) and the `website` key inside `payload.data`
  (structurally preserved via `KeyPolicy`).
- URL-like preservation is **not** used for strict URL fields; URLs are redacted via `UrlPolicy` split (path vs query).
- The "keep" identifiers are detected so other redaction rules don't accidentally proxy them.

---

## How to Extend

| Change you want              | Where to implement              |
|------------------------------|---------------------------------|
| Preserve a new key           | `KeyPolicy`                     |
| Drop a new key               | `KeyPolicy`                     |
| Force-anonymize a key        | `KeyPolicy`                     |
| Change URL behavior          | `UrlPolicy`                     |
| Add a new PII regex          | `FilterService.buildRules()`    |
| Change traversal behavior    | `Traverser`                     |

Most changes should touch exactly one file.
It acts as a deterministic and auditable privacy firewall.
---
