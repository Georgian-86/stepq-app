package com.stepq.app.data

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaymentsTest {
    @Test
    fun rupeesTheIndianWay() {
        assertEquals("₹10", rupees(1000))
        assertEquals("₹99", rupees(9900))
        assertEquals("₹899", rupees(89900))
        assertEquals("₹1,188", rupees(118800))
        assertEquals("₹1,00,000", rupees(10000000))
        assertEquals("₹12,34,567", rupees(123456700))
        assertEquals("₹9.50", rupees(950))
    }

    @Test
    fun yearlyProIs24PercentOff() {
        val yearly = Wallet().price(Products.PRO_YEARLY)
        assertEquals("₹899", yearly.text)
        assertEquals("₹1,188", yearly.compareText)
        assertEquals(24, yearly.percentOff)
        assertEquals("₹75", yearly.perMonthText)
        assertNull(Wallet().price(Products.PRO_MONTHLY).perMonthText)
    }

    @Test
    fun decodesMyWallet() {
        val w = Json { ignoreUnknownKeys = true }.decodeFromString(
            Wallet.serializer(),
            """
            {"prices":[{"product":"streak_restore","label":"Restore one streak","amount_paise":1500,"compare_at_paise":null,"kind":"one_time","period_months":null}],
             "credits":{"qrun_hosting":2,"streak_restore":0},"free_qruns":1,"qruns_hosted_free":1,"unlimited_host":false,
             "pro_source":"razorpay","subscription":{"product":"pro_yearly","status":"active","current_end":"2027-12-03T10:00:00+00:00","cancel_at_period_end":false}}
            """.trimIndent(),
        )
        assertEquals("₹15", w.price(Products.STREAK_RESTORE).text)
        // Not in the list: falls back to the launch price.
        assertEquals("₹99", w.price(Products.QRUN_HOSTING).text)
        assertEquals(0, w.freeQrunsLeft)
        assertTrue(w.canHostFree, "a paid hosting is waiting")
        assertTrue(w.subscription!!.renews)
    }

    @Test
    fun qrunHosting() {
        assertEquals(1, Wallet().freeQrunsLeft)
        assertFalse(Wallet(qrunsHostedFree = 1).canHostFree)
        assertNull(Wallet(qrunsHostedFree = 5, unlimitedHost = true).freeQrunsLeft)
        assertNull(Wallet(freeQruns = null).freeQrunsLeft)
        assertFalse(ProSubscription("pro_monthly", "active", cancelAtPeriodEnd = true).renews)
    }
}
