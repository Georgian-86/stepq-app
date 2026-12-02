package com.stepq.app.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HelpTest {
    @Test fun shortMessagesAreRefused() {
        assertNotNull(helpMessageProblem("   hi      "))
        assertNull(helpMessageProblem("The ring didn't fill today"))
        assertNotNull(helpMessageProblem("x".repeat(HELP_MAX_CHARS + 1)))
    }

    @Test fun unknownTopicsFallBackToHelp() {
        assertEquals(HelpTopic.Grievance, HelpTopic.of("grievance"))
        assertEquals(HelpTopic.Help, HelpTopic.of("nope"))
        assertEquals(HelpTopic.Help, HelpTopic.of(null))
    }
}
