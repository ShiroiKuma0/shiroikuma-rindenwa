package org.linphone.shiroikuma

/**
 * shiroikuma-rindenwa fork — how a phone number is written, wherever one shows.
 *
 * The house reading groups a number by its country: Czech as `+420-601-123-456`, North American
 * as `+1-808-555-0123`, any other country in threes after its code. A provider rarely hands the number over that way. Odorik delivers a Czech
 * caller as nine bare digits — `601123456` — and names him `601123456>456`, the number followed by
 * the tail of the line it rang; neither is how 白い熊 reads a number, and the second is not a
 * name at all.
 */
object SkNumbers {
    /**
     * The country a number written without one belongs to. Every line 白い熊 has is Czech, and a
     * Czech national number is exactly [NATIONAL_DIGITS] long, which is what keeps a short code or
     * an internal extension from being dressed up as one.
     */
    private const val HOME_PREFIX = "420"
    private const val NATIONAL_DIGITS = 9

    /**
     * Country code → how its national number is grouped, most specific first. A candidate only
     * applies when the digits after the code match the grouping's total length exactly, which is
     * what keeps "1" from swallowing unrelated numbers.
     */
    private val GROUPINGS = listOf(
        "420" to listOf(3, 3, 3),
        "1" to listOf(3, 3, 4),
    )

    /**
     * [raw] in the house reading, or exactly as it arrived when it is not a number of a country
     * we group: an extension, a short code, a SIP user name.
     */
    fun format(raw: String): String {
        val trimmed = raw.trim()
        val digits = trimmed.filter(Char::isDigit)
        if (digits.isEmpty() || trimmed.any { it.isLetter() }) return raw

        val international = when {
            trimmed.startsWith("+") -> digits
            trimmed.startsWith("00") -> digits.removePrefix("00")
            digits.length == NATIONAL_DIGITS -> HOME_PREFIX + digits
            else -> digits
        }

        for ((countryCode, groups) in GROUPINGS) {
            if (!international.startsWith(countryCode)) continue
            val national = international.removePrefix(countryCode)
            if (national.length != groups.sum()) continue

            val parts = ArrayList<String>(groups.size + 1)
            parts.add("+$countryCode")
            var offset = 0
            for (group in groups) {
                parts.add(national.substring(offset, offset + group))
                offset += group
            }
            return parts.joinToString("-")
        }

        // Any other country: its code, then the national number in threes (白い熊, 2026-12-30: a
        // French caller stood on the call screen twice, once with "+33" and once with "0033").
        // Only a number written as an international one: bare digits may be anything.
        if (SkCountry.isInternational(trimmed)) {
            val code = SkCountry.callingCodeOf(international)
            if (code.isNotEmpty()) return "+$code-" + inThrees(international.removePrefix(code))
            return "+$international"
        }
        return raw
    }

    /** `601234567` → `601-234-567`; a single digit left over joins the last group. */
    private fun inThrees(national: String): String {
        val groups = national.chunked(3).toMutableList()
        if (groups.size > 1 && groups.last().length == 1) {
            val last = groups.removeAt(groups.lastIndex)
            groups[groups.lastIndex] += last
        }
        return groups.joinToString("-")
    }

    /**
     * [raw]'s digits with their country code and no `+` — what two spellings of one number have in
     * common — or null when it is not a phone number at all (a SIP user name, a short code of one
     * or two digits). A bare national number is read as Czech, as in [format].
     */
    fun international(raw: String): String? {
        val trimmed = raw.trim()
        if (!NUMBER.matches(trimmed)) return null
        val digits = trimmed.filter(Char::isDigit)
        return when {
            digits.length < 3 -> null
            trimmed.startsWith("+") -> digits
            trimmed.startsWith("00") -> digits.removePrefix("00")
            digits.length == NATIONAL_DIGITS -> HOME_PREFIX + digits
            else -> digits
        }
    }

    private val NUMBER = Regex("^\\+?[0-9 ()-]+$")

    /**
     * What to call a caller who is in no address book. A display name that is only the number over
     * again — bare, or with Odorik's `>456` tail — is replaced by the number in the house reading;
     * a real name the other end sent is kept.
     */
    fun unknownCallerName(displayName: String?, username: String?): String {
        val name = displayName.orEmpty().trim()
        val head = name.substringBefore('>').substringBefore('›').trim()
        val isNumber = head.isNotEmpty() && head.all { it.isDigit() || it in "+ -()" } && head.any(Char::isDigit)
        return when {
            isNumber -> format(head)
            name.isEmpty() -> format(username.orEmpty())
            else -> name
        }
    }

    /**
     * The digits of a dial-pad filter, or empty when [filter] is not a number being dialled (a
     * name, a SIP address). A leading `+` or `00` is dropped: what is matched is the run of
     * digits, whatever international prefix it was typed with.
     */
    fun typedDigits(filter: String?): String {
        val text = filter.orEmpty().trim()
        if (!TYPED.matches(text)) return ""
        val digits = text.filter(Char::isDigit)
        return if (text.startsWith("00")) digits.removePrefix("00") else digits
    }

    private val TYPED = Regex("^\\+?[0-9]+$")

    /**
     * Whether a stored number [raw] holds the typed [digits] — as written, or in its
     * international form, so that "736" and "420736" both find a number kept as "736 123 456".
     */
    fun holds(raw: String, digits: String): Boolean {
        if (digits.isEmpty()) return false
        if (raw.filter(Char::isDigit).contains(digits)) return true
        return international(raw)?.contains(digits) == true
    }

    /**
     * [text] with the typed [digits] marked where they stand in it (白い熊, 2026-12-20: it must
     * be apparent why a row was found). The digits are looked for in [text]'s own digits, the
     * dashes and spaces between them skipped, and the mark runs from the first found digit to
     * the last — roles `dial_match_ground` / `dial_match_text`, bold. [text] unchanged when the
     * digits are not in it.
     */
    fun highlight(context: android.content.Context, text: CharSequence, digits: String): CharSequence {
        if (digits.isEmpty() || text.isEmpty()) return text
        val positions = ArrayList<Int>(text.length)
        val onlyDigits = StringBuilder()
        text.forEachIndexed { index, c ->
            if (c.isDigit()) {
                positions.add(index)
                onlyDigits.append(c)
            }
        }
        val at = onlyDigits.indexOf(digits)
        if (at < 0) return text
        val start = positions[at]
        val end = positions[at + digits.length - 1] + 1
        val marked = android.text.SpannableString(text)
        val flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        marked.setSpan(android.text.style.BackgroundColorSpan(SkRoles.color(context, "dial_match_ground")), start, end, flags)
        marked.setSpan(android.text.style.ForegroundColorSpan(SkRoles.color(context, "dial_match_text")), start, end, flags)
        marked.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, end, flags)
        return marked
    }
}
