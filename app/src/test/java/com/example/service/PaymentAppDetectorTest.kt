package com.example.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentAppDetectorTest {

    @Test
    fun detectsInstalledAndCommonUpiAndBankApps() {
        val paymentApps = listOf(
            "com.google.android.apps.nbu.paisa.user",
            "com.google.android.apps.walletnfcrel",
            "net.one97.paytm",
            "in.org.npci.upiapp",
            "in.jfs.jiofinance",
            "com.mobikwik_new",
            "com.naviapp",
            "com.fampay.in",
            "com.phonepe.app",
            "com.dreamplug.androidapp",
            "com.snapwork.hdfc",
            "com.csam.icici.bank.imobile",
            "com.sbi.lotusintouch",
            "com.axis.mobile",
            "com.example.regional.netbanking"
        )
        for (pkg in paymentApps) {
            assertTrue("Expected payment/bank detection for $pkg", PaymentAppDetector.isPaymentOrBankApp(pkg))
        }
    }

    @Test
    fun excludesSocialSystemBrowsersAndFinanceNews() {
        val nonPaymentApps = listOf(
            "com.instagram.android",
            "com.google.android.youtube",
            "com.zhiliaoapp.musically",
            "com.facebook.katana",
            "com.snapchat.android",
            "com.twitter.android",
            "com.reddit.frontpage",
            "com.whatsapp",
            "com.android.chrome",
            "com.android.settings",
            "com.android.vending",
            "com.aistudio.access.krmvqx",
            "com.google.android.apps.finance",
            "com.google.android.apps.nexuslauncher",
            ""
        )
        for (pkg in nonPaymentApps) {
            assertFalse("Did not expect payment detection for $pkg", PaymentAppDetector.isPaymentOrBankApp(pkg))
        }
    }

    @Test
    fun returnsFriendlyNamesForKnownApps() {
        assertEquals("Google Pay", PaymentAppDetector.friendlyNameFor("com.google.android.apps.nbu.paisa.user"))
        assertEquals("Paytm", PaymentAppDetector.friendlyNameFor("net.one97.paytm"))
        assertEquals("BHIM", PaymentAppDetector.friendlyNameFor("in.org.npci.upiapp"))
        assertEquals("payment app", PaymentAppDetector.friendlyNameFor("com.unknown.bank.app"))
    }
}
