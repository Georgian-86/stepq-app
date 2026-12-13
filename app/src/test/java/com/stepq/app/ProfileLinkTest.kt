package com.stepq.app

import com.stepq.app.ui.friends.ProfileLink
import com.stepq.app.ui.friends.Relation
import com.stepq.app.ui.friends.profileShareText
import com.stepq.app.ui.friends.sharedProfileAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileLinkTest {
    @Test
    fun linkIsOnTheSite() {
        assertEquals("https://stepq.in/u/riya.walks", ProfileLink.url("riya.walks"))
    }

    @Test
    fun shareTextCarriesTheLinkNotJustTheUsername() {
        val text = profileShareText("riya.walks")
        assertTrue(text.contains("https://stepq.in/u/riya.walks"))
        assertEquals("Walk with me on StepQ. Get the app at https://stepq.in", profileShareText(null))
    }

    @Test
    fun readsTheUsernameFromEveryFormOfTheLink() {
        listOf(
            "https://stepq.in/u/riya.walks",
            "https://www.stepq.in/u/riya.walks",
            "http://stepq.in/u/riya.walks/",
            "https://stepq.in/u/Riya.Walks?utm_source=whatsapp",
            "https://stepq.in/u/riya.walks#top",
            "stepq://u/riya.walks",
        ).forEach { assertEquals(it, "riya.walks", ProfileLink.usernameFrom(it)) }
    }

    @Test
    fun ignoresOtherLinks() {
        listOf(
            null,
            "",
            "stepq://auth-callback#access_token=x",
            "https://stepq.in/",
            "https://stepq.in/u/",
            "https://stepq.in/u/ab",
            "https://stepq.in/u/has space",
            "https://stepq.in/u/riya/extra",
            "https://evil.example/u/riya.walks",
            "https://stepq.in.evil.example/u/riya.walks",
        ).forEach { assertNull(it, ProfileLink.usernameFrom(it)) }
    }

    @Test
    fun buttonSaysWhatTappingDoes() {
        assertEquals("Add friend", sharedProfileAction(Relation.None, "Riya"))
        assertEquals("Accept Riya's request", sharedProfileAction(Relation.AsksYou, "Riya"))
        assertEquals("Request sent", sharedProfileAction(Relation.Requested, "Riya"))
        assertEquals("You're friends", sharedProfileAction(Relation.Friend, "Riya"))
        assertEquals("This is your profile", sharedProfileAction(Relation.Me, "Riya"))
    }
}
