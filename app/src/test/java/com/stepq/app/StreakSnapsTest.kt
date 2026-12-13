package com.stepq.app

import com.stepq.app.data.AvatarConfig
import com.stepq.app.data.Snap
import com.stepq.app.data.StepShare
import com.stepq.app.ui.home.chatDays
import com.stepq.app.ui.home.snapStatus
import com.stepq.app.ui.selfie.SnapFriend
import com.stepq.app.ui.selfie.namesLine
import com.stepq.app.ui.selfie.sendToOrder
import com.stepq.app.ui.selfie.snapErrorMessage
import org.junit.Assert.assertEquals
import org.junit.Test

class StreakSnapsTest {
    private fun snap(id: String, from: String, to: String, day: String, at: String, opened: String? = null) =
        Snap(id, from, to, "$from/snap-$id.jpg", day, 100, at, opened)

    @Test fun snapsJoinTheirDayInTheChat() {
        val shares = listOf(StepShare("me", "a", "2026-12-10", 5000))
        val snaps = listOf(
            snap("2", "a", "me", "2026-12-12", "2026-12-12T09:00:00+00:00"),
            snap("1", "a", "me", "2026-12-12", "2026-12-12T08:00:00+00:00"),
            snap("3", "me", "a", "2026-12-10", "2026-12-10T08:00:00+00:00"),
            snap("4", "me", "z", "2026-12-11", "2026-12-11T08:00:00+00:00"),
        )
        val days = chatDays(shares, "a", snaps.filter { it.fromUser == "a" || it.toUser == "a" })
        assertEquals(listOf("2026-12-12", "2026-12-10"), days.map { it.day.toString() })
        assertEquals(listOf("1", "2"), days[0].theirSnaps.map { it.id })
        assertEquals(null, days[0].mine)
        assertEquals(listOf("3"), days[1].mySnaps.map { it.id })
        assertEquals(5000, days[1].mine)
    }

    @Test fun snapStatusReadsLikeSnapchat() {
        assertEquals("Tap to view", snapStatus(snap("1", "a", "me", "2026-12-12", "2026-12-12T08:00:00+00:00"), mine = false))
        assertEquals(true, snapStatus(snap("1", "me", "a", "2026-12-12", "2026-12-12T08:00:00+00:00"), mine = true).startsWith("Delivered"))
        assertEquals(true, snapStatus(snap("1", "me", "a", "2026-12-12", "2026-12-12T08:00:00+00:00", "2026-12-12T09:00:00+00:00"), mine = true).startsWith("Opened · "))
    }

    @Test fun sendToPutsThisChatFirstThenEndingTonight() {
        fun f(id: String, name: String, streak: Int, ends: Boolean) = SnapFriend(id, name, AvatarConfig(), streak, ends)
        val order = sendToOrder(
            listOf(f("k", "Kabir", 41, false), f("r", "Riya", 3, true), f("a", "Aman", 10, true), f("z", "Arjun", 0, false), f("m", "Meera", 12, true)),
            chatFriendId = "a",
        )
        assertEquals(listOf("a", "m", "r", "k", "z"), order.map { it.id })
    }

    @Test fun namesLineIsShort() {
        assertEquals("Aman", namesLine(listOf("Aman Gupta")))
        assertEquals("Aman and Meera", namesLine(listOf("Aman", "Meera Iyer")))
        assertEquals("Aman, Meera and Dev", namesLine(listOf("Aman", "Meera", "Dev")))
        assertEquals("Aman, Meera and 3 others", namesLine(listOf("Aman", "Meera", "Dev", "Riya", "Kabir")))
    }

    @Test fun snapErrorsSayWhy() {
        assertEquals(true, snapErrorMessage(RuntimeException("Bucket not found")).startsWith("Snaps aren't switched on"))
        assertEquals(true, snapErrorMessage(RuntimeException("Could not find the function app.send_snap")).startsWith("Snaps aren't switched on"))
        assertEquals(true, snapErrorMessage(java.io.IOException("timeout")).startsWith("Couldn't send the snap"))
    }
}
