package com.stepq.app.ui.inapp

import com.stepq.app.data.HelpTopic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InAppLinksTest {
    @Test fun legalPagesOpenInTheirAppVersion() {
        assertEquals("https://stepq.in/in-app/privacy#health-and-step-data", InAppLinks.inAppUrl("https://stepq.in/privacy#health-and-step-data"))
        assertEquals("https://stepq.in/in-app/terms#community-rules", InAppLinks.inAppUrl("https://www.stepq.in/terms/#community-rules"))
        assertEquals("https://stepq.in/in-app/grievance", InAppLinks.inAppUrl("https://stepq.in/grievance"))
        assertEquals("https://stepq.in/in-app/delete-account", InAppLinks.inAppUrl("https://stepq.in/delete-account"))
    }

    @Test fun otherPagesStayAsTheyAre() {
        assertEquals("https://stepq.in/", InAppLinks.inAppUrl("https://stepq.in/"))
        assertEquals("https://gac.gov.in", InAppLinks.inAppUrl("https://gac.gov.in"))
        assertEquals("https://evil.example/privacy", InAppLinks.inAppUrl("https://evil.example/privacy"))
        assertEquals("https://stepq.in/in-app/terms", InAppLinks.inAppUrl("https://stepq.in/in-app/terms"))
    }

    @Test fun fallsBackToTheFullPage() {
        assertEquals("https://stepq.in/terms#community-rules", InAppLinks.siteUrl("https://stepq.in/in-app/terms#community-rules"))
        assertNull(InAppLinks.siteUrl("https://stepq.in/terms"))
        assertNull(InAppLinks.siteUrl("https://gac.gov.in/in-app/x"))
    }

    @Test fun emailsAndTheContactFormOpenHelp() {
        assertEquals(HelpTopic.Privacy, InAppLinks.topicForEmail("mailto:connect@stepq.in?subject=My%20StepQ%20data"))
        assertEquals(HelpTopic.Grievance, InAppLinks.topicForEmail("mailto:connect@stepq.in?subject=Grievance"))
        assertEquals(HelpTopic.Help, InAppLinks.topicForEmail("mailto:connect@stepq.in"))
        assertTrue(InAppLinks.isContactForm("https://stepq.in/?modal=founder&topic=privacy"))
        assertFalse(InAppLinks.isContactForm("https://stepq.in/privacy"))
        assertEquals(InApp.Page.Help(HelpTopic.Privacy), InApp.pageFor("mailto:connect@stepq.in?subject=My%20StepQ%20data"))
        assertEquals(InApp.Page.Web("https://stepq.in/terms"), InApp.pageFor("https://stepq.in/terms"))
        assertNull(InApp.pageFor("tel:+911234"))
    }

    @Test fun titlesDropTheSiteName() {
        assertEquals("Privacy policy", InAppLinks.cleanTitle("Privacy policy · StepQ"))
        assertNull(InAppLinks.cleanTitle("https://stepq.in/in-app/privacy"))
        assertNull(InAppLinks.cleanTitle(""))
    }
}
