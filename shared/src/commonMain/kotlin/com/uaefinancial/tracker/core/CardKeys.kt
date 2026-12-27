package com.uaefinancial.tracker.core

/**
 * 2.9.1: the card or account key a reading is filed under, and how two keys relate. Pure logic, the same on both apps.
 *
 * Forms of a key "<bank> ·<suffix>":
 *  - digits: the suffix is the card or account number as read ("1234", "789", or a masked account form such as "6XXX789");
 *  - not named: the suffix is "????" (the message names no card or account);
 *  - product: the suffix is a product the message names instead of digits ("Tabby ·Tabby Card"), set by a rules-file rule's
 *    `productName`. A bank with two products that name no digits (Tabby Card, Tabby Cash) gets two keys, never one shared one.
 * Keys of banks that have one not-named product are unchanged ("Tabby ·????" stays as it is for rules without a product).
 */
object CardKeys {
    const val NOT_NAMED = "????"
    private const val SEP = " ·"

    /** The key of a card or account (same text as the app's `cardKeyOf`). */
    fun of(bank: String, last4: String?): String = "$bank$SEP${last4 ?: NOT_NAMED}"

    /**
     * The key a reading is filed under (Android Repository, 2.9.1): the card or account digits when read; else the product the
     * rule names; else the bank's not-named key for bank-account money ([notNamedAccount]); else no key (no card).
     */
    fun forReading(bank: String, last4: String?, product: String?, notNamedAccount: Boolean): String? = when {
        last4 != null -> of(bank, last4)
        product != null -> ofProduct(bank, product)
        notNamedAccount -> of(bank, null)
        else -> null
    }

    /** The key of a product the message names instead of digits; [product] must pass [cleanProduct]. */
    fun ofProduct(bank: String, product: String): String = "$bank$SEP${product.trim()}"

    /**
     * A product name a rule may carry: letters, spaces and a few marks only (2 to 40 characters, at least two letters that are
     * not X), so it can never look like a card number, a masked number or the not-named mark. Null when it does not pass.
     */
    fun cleanProduct(raw: String?): String? {
        val p = raw?.trim()?.replace(Regex("\\s+"), " ") ?: return null
        if (p.length !in 2..40) return null
        if (!p.all { it.isLetter() || it == ' ' || it == '&' || it == '-' || it == '.' || it == '\'' }) return null
        if (p.count { it.isLetter() && it != 'X' && it != 'x' } < 2) return null
        return p
    }

    enum class Form { BLANK, NOT_NAMED, PRODUCT, DIGITS }

    /** The part after " ·", or null when the key is blank or has no separator. */
    fun suffixOf(key: String?): String? {
        if (key.isNullOrBlank()) return null
        val i = key.lastIndexOf(SEP)
        return if (i < 0) null else key.substring(i + SEP.length)
    }

    /** The bank part of a key ("" when blank). */
    fun bankOf(key: String?): String {
        if (key.isNullOrBlank()) return ""
        val i = key.lastIndexOf(SEP)
        return if (i < 0) key else key.substring(0, i)
    }

    private fun isDigitForm(s: String): Boolean =
        s.isNotEmpty() && s.all { it.isDigit() || it == 'X' || it == 'x' } && s.any { it.isDigit() }

    fun formOf(key: String?): Form {
        val s = suffixOf(key) ?: return if (key.isNullOrBlank()) Form.BLANK else Form.PRODUCT
        return when {
            s == NOT_NAMED -> Form.NOT_NAMED
            isDigitForm(s) -> Form.DIGITS
            else -> Form.PRODUCT
        }
    }

    /** The digits stored on the card for a key (null for not-named and product keys). */
    fun last4Of(key: String?): String? = suffixOf(key)?.takeIf { formOf(key) == Form.DIGITS }

    /**
     * The key's form with every digit replaced by `d` (`6XXX789` -> `dXXXddd`), or `blank`, `not-named`, `product`.
     * Carries no digit, so it may go into a report.
     */
    fun maskedForm(key: String?): String = when (formOf(key)) {
        Form.BLANK -> "blank"
        Form.NOT_NAMED -> "not-named"
        Form.PRODUCT -> "product"
        Form.DIGITS -> suffixOf(key)!!.map { if (it.isDigit()) 'd' else 'X' }.joinToString("").take(20)
    }

    /**
     * Two digit forms of ONE account as banks print it: aligned from the right, every place where both show a digit agrees, at
     * least three digits are compared, and the two differ ("789" and "6XXX789"; "1234" and "XX1234"). Never true for two
     * equal forms or when either side is not a digit form.
     */
    fun digitsAgree(a: String?, b: String?): Boolean {
        if (a == null || b == null || a == b) return false
        if (!isDigitForm(a) || !isDigitForm(b)) return false
        val x = a.uppercase(); val y = b.uppercase()
        var compared = 0
        var i = x.length - 1; var j = y.length - 1
        while (i >= 0 && j >= 0) {
            val c = x[i]; val d = y[j]
            if (c.isDigit() && d.isDigit()) { if (c != d) return false; compared++ }
            i--; j--
        }
        // The last character of each must be a digit (a number is never printed with its last digit hidden).
        return compared >= 3 && x.last().isDigit() && y.last().isDigit()
    }

    /**
     * 3.0: the one number in [existing] that is the same account as [last4], where one bank message prints only the last three
     * digits ("789") and another the masked form ("6XXX789"). Null when none fits or more than one could: never a guess.
     */
    fun sameAccount(last4: String, existing: List<String>): String? {
        fun short(s: String) = s.length == 3 && s.all { it.isDigit() }
        fun masked(s: String) = s.length > 3 && isDigitForm(s) && s.any { it == 'X' || it == 'x' }
        return existing.distinct().filter { ((short(last4) && masked(it)) || (masked(last4) && short(it))) && it.takeLast(3) == last4.takeLast(3) }.singleOrNull()
    }
}
