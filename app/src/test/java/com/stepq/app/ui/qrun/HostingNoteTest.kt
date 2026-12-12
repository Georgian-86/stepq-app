package com.stepq.app.ui.qrun

import com.stepq.app.data.Credits
import com.stepq.app.data.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HostingNoteTest {
    @Test
    fun saysWhatThisQRunCosts() {
        assertNull(hostingNote(null))
        assertEquals("This is your free QRun this month.", hostingNote(Wallet()))
        assertEquals("Uses 1 of your 2 paid hostings.", hostingNote(Wallet(qrunsHostedFree = 1, credits = Credits(qrunHosting = 2))))
        assertEquals("You've hosted your free QRun this month. This one is ₹99.", hostingNote(Wallet(qrunsHostedFree = 1), paymentsOpen = true))
        assertEquals("You've hosted your free QRun this month.", hostingNote(Wallet(qrunsHostedFree = 1), paymentsOpen = false))
        assertNull(hostingNote(Wallet(freeQruns = null)))
    }
}
