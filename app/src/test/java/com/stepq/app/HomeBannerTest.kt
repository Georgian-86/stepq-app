package com.stepq.app

import com.stepq.app.data.BannerLink
import com.stepq.app.data.HomeBanner
import com.stepq.app.ui.home.lookOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeBannerTest {
    @Test fun appScreenLinks() {
        assertEquals("challenges", BannerLink.screen("stepq://challenges"))
        assertNull(BannerLink.screen("https://stepq.in"))
        assertNull(BannerLink.screen(null))
    }

    @Test fun onlyHttpsOpensInTheBrowser() {
        assertEquals("https://stepq.in/x", BannerLink.web("https://stepq.in/x"))
        assertNull(BannerLink.web("http://stepq.in"))
        assertNull(BannerLink.web("stepq://friends"))
    }

    @Test fun unknownColourAndIconFallBack() {
        val known = lookOf(HomeBanner("a", title = "A", color = "blue", icon = "walk"))
        val unknown = lookOf(HomeBanner("b", title = "B", color = "pink", icon = "rocket"))
        assertEquals(known, unknown)
    }
}
