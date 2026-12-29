package com.example.service

import java.util.Locale

/**
 * Pure-Kotlin detector identifying UPI, wallet, and banking apps that commonly refuse to open
 * while any third-party Accessibility Service is enabled.
 *
 * Used strictly on-device with UsageStats foreground package names (no screen content read).
 */
object PaymentAppDetector {

    val KNOWN_PAYMENT_AND_BANK_PACKAGES: Set<String> = setOf(
        // UPI & digital wallets (India + Global)
        "com.google.android.apps.nbu.paisa.user", // Google Pay (GPay)
        "com.google.android.apps.walletnfcrel",   // Google Wallet
        "com.phonepe.app",                        // PhonePe
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp",                     // BHIM
        "in.jfs.jiofinance",                      // JioFinance
        "com.mobikwik_new",                       // MobiKwik
        "com.freecharge.android",                 // Freecharge
        "com.dreamplug.androidapp",               // CRED
        "com.naviapp",                            // Navi
        "com.fampay.in",                          // FamPay / FamApp
        "money.jupiter",                          // Jupiter
        "com.epifi.paisa",                        // Fi Money
        "com.bharatpe.app",                       // BharatPe
        "indwin.c3.shareapp",                     // Slice
        "com.slice.pay",                          // Slice Pay
        "com.enstage.wibmo.hdfc",                 // PayZapp
        "com.payzapp",                            // PayZapp (alt)
        "com.paypal.android.p2pmobile",           // PayPal
        "com.revolut.revolut",                    // Revolut
        // Major Indian & global banks
        "com.csam.icici.bank.imobile",            // ICICI iMobile Pay
        "com.snapwork.hdfc",                      // HDFC Bank
        "com.sbi.lotusintouch",                   // YONO SBI
        "com.sbi.SBIFreedomPlus",                 // YONO Lite SBI
        "com.axis.mobile",                        // Axis Mobile
        "com.msf.kbank.mobile",                   // Kotak 811 / Mobile Banking
        "com.Version1",                           // PNB ONE
        "com.bankofbaroda.mconnect",              // bob World
        "com.canarabank.mobility",                // Canara ai1
        "com.unionbank.ecommerce.mobile.android", // Union Vyom
        "com.infrasoft.uboi",                     // Union Bank legacy
        "com.idfcfirstbank.optimus",              // IDFC FIRST Bank
        "com.rblbank.mobank",                     // RBL MyBank
        "com.indusind.indie",                     // IndusInd INDIE
        "com.fss.indus",                          // IndusInd legacy
        "com.yesbank",                            // YES Bank
        "com.yesbank.iris",                       // YES iris
        "com.fedmobile",                          // Federal Bank
        "com.dbs.in.digitalbank"                  // digibank by DBS
    )

    private val EXCLUDED_PACKAGES: Set<String> = setOf(
        "com.aistudio.access.krmvqx",
        "com.instagram.android",
        "com.google.android.youtube",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.facebook.katana",
        "com.snapchat.android",
        "com.twitter.android",
        "com.reddit.frontpage",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.android.chrome",
        "com.android.settings",
        "com.android.vending",
        "com.google.android.apps.finance" // market news, not UPI payments
    )

    private val HEURISTIC_KEYWORDS = listOf(
        ".upiapp",
        ".paisa.",
        ".phonepe.",
        ".paytm",
        ".bhim",
        "jiofinance",
        "payzapp",
        "netbanking",
        "mobank",
        ".bank.",
        "banking",
        "hdfc",
        "icici",
        "kotak",
        "axis.mobile",
        "canarabank",
        "bankofbaroda",
        "idfcfirstbank",
        "indusind",
        "yesbank",
        "fedmobile",
        "unionbank",
        "fampay"
    )

    private val FRIENDLY_LABELS: Map<String, String> = mapOf(
        "com.google.android.apps.nbu.paisa.user" to "Google Pay",
        "com.google.android.apps.walletnfcrel" to "Google Wallet",
        "com.phonepe.app" to "PhonePe",
        "net.one97.paytm" to "Paytm",
        "in.org.npci.upiapp" to "BHIM",
        "in.jfs.jiofinance" to "JioFinance",
        "com.mobikwik_new" to "MobiKwik",
        "com.freecharge.android" to "Freecharge",
        "com.dreamplug.androidapp" to "CRED",
        "com.naviapp" to "Navi",
        "com.fampay.in" to "FamPay",
        "money.jupiter" to "Jupiter",
        "com.epifi.paisa" to "Fi Money",
        "com.bharatpe.app" to "BharatPe",
        "indwin.c3.shareapp" to "Slice",
        "com.slice.pay" to "Slice",
        "com.enstage.wibmo.hdfc" to "PayZapp",
        "com.csam.icici.bank.imobile" to "iMobile Pay",
        "com.snapwork.hdfc" to "HDFC Bank",
        "com.sbi.lotusintouch" to "YONO SBI",
        "com.axis.mobile" to "Axis Mobile",
        "com.msf.kbank.mobile" to "Kotak Bank",
        "com.paypal.android.p2pmobile" to "PayPal",
        "com.revolut.revolut" to "Revolut"
    )

    fun isPaymentOrBankApp(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val pkg = packageName.trim()
        if (pkg in EXCLUDED_PACKAGES) return false
        if (pkg in KNOWN_PAYMENT_AND_BANK_PACKAGES) return true

        val lower = pkg.lowercase(Locale.US)
        if (lower.startsWith("com.android.") || lower.contains("launcher") || lower.contains("systemui")) {
            return false
        }
        return HEURISTIC_KEYWORDS.any { keyword -> lower.contains(keyword) }
    }

    fun friendlyNameFor(packageName: String?): String {
        if (packageName.isNullOrBlank()) return "payment app"
        return FRIENDLY_LABELS[packageName] ?: "payment app"
    }
}
