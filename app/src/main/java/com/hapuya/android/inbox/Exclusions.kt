package com.hapuya.android.inbox

/**
 * PRD F3: what Hapuya must never store and never give to any AI. The check runs on
 * each notification before anything is written; an excluded item is dropped whole.
 * Errs on the side of dropping: a missed chat message costs little, a stored code
 * or bank alert costs a lot.
 */
object Exclusions {
    enum class Reason { OTP, BANKING_APP, PAYMENT_APP, AUTHENTICATOR, PASSWORD_MANAGER, HEALTH_APP, USER_EXCLUDED, MONEY_ALERT }

    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    // One-time codes: a code word near a 3-8 digit number (allowing "123-456", "903 117", "G-583920").
    private val CODE_WORD = """(code|otp|one[- ]time|passcode|pass code|password|pin|verification|verify|sign[- ]?in|log[- ]?in|2fa|two[- ]factor|security code|auth)"""
    private val DIGITS = """(?:[A-Z]-)?\d{3,8}(?:[ -]\d{3,4})?"""
    private val OTP = listOf(
        rx("""\b$CODE_WORD\b[^.\n]{0,40}?\b$DIGITS\b"""),
        rx("""\b$DIGITS\b[^.\n]{0,40}?\b$CODE_WORD\b"""),
        rx("""\b(enter|use)\s+$DIGITS\b"""),
    )

    // Package names: known apps, plus name patterns that mark a whole category.
    private val BANK_WORDS = rx("""(^|\.)(bank|banking|chase|wellsfargo|wf\.|bofa|citi|hsbc|barclays|natwest|lloyds|santander|monzo|revolut|starling|capitalone|usaa|tdbank|rbc|scotiabank|gtbank|gtworld|zenith|firstbank|accessbank|uba|ecobank|stanbic|fidelity|union|kuda|wema|alat|sterling|fcmb|polaris|keystone|providus|opay|palmpay|moniepoint|carbon)""")
    private val PAYMENT_WORDS = rx("""(paypal|venmo|cashapp|squareup\.cash|zelle|wise|transferwise|remitly|westernunion|moneygram|chipper|flutterwave|paystack|wallet|\.pay$|\.pay\.|payments?|klarna|afterpay)""")
    private val AUTH_WORDS = rx("""(authenticator|authy|duo|\.auth|okta|2fa|otp)""")
    private val PASSWORD_WORDS = rx("""(password|passwords|vault|1password|bitwarden|lastpass|dashlane|keepass|keeper|proton\.pass)""")
    private val HEALTH_WORDS = rx("""(health|fitness|medical|clinic|hospital|pharmacy|lab|myChart|epic|doctor|nhs|babylon|ada\.|flo\.|clue|samsung\.android\.shealth|apps\.fitness)""")

    // Money alerts can come from any app (SMS from a bank): drop them by their words.
    private val MONEY_ALERT = rx("""\b(debit(ed)? alert|credit(ed)? alert|acct|a/c|account (balance|ending)|card ending|avail(able)? bal(ance)?|txn|transaction)\b|\b(you (received|sent|paid)|was used for)\b[^.\n]{0,30}?(\$|£|€|₦|ngn|usd|gbp|eur|\d)""")

    fun check(pkg: String, title: String, text: String, userExcluded: Set<String> = emptySet()): Reason? {
        val p = pkg.lowercase()
        if (p in userExcluded) return Reason.USER_EXCLUDED
        if (PASSWORD_WORDS.containsMatchIn(p)) return Reason.PASSWORD_MANAGER
        if (AUTH_WORDS.containsMatchIn(p)) return Reason.AUTHENTICATOR
        if (BANK_WORDS.containsMatchIn(p)) return Reason.BANKING_APP
        if (PAYMENT_WORDS.containsMatchIn(p)) return Reason.PAYMENT_APP
        if (HEALTH_WORDS.containsMatchIn(p)) return Reason.HEALTH_APP
        val all = "$title\n$text"
        if (OTP.any { it.containsMatchIn(all) }) return Reason.OTP
        if (MONEY_ALERT.containsMatchIn(all)) return Reason.MONEY_ALERT
        return null
    }
}
