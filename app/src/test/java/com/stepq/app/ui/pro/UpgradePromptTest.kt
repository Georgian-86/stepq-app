package com.stepq.app.ui.pro

import com.stepq.app.data.MyPlan
import com.stepq.app.data.PlanFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class UpgradePromptTest {
    private fun plan(days: Int?, pro: Boolean = false) = MyPlan.FREE_DEFAULTS.copy(
        isPro = pro,
        features = MyPlan.FREE_DEFAULTS.features + PlanFeature(MyPlan.F.UPGRADE_POPUP_DAYS, "Pop-up", "limit", "days", days, 0, if (pro) 0 else days),
    )

    @Test fun popsUpOnEveryOpenForFreeMembers() {
        assertTrue("free member", UpgradePrompt.dueOnOpen(plan(3)))
        assertTrue("no admin value", UpgradePrompt.dueOnOpen(MyPlan.FREE_DEFAULTS))
    }

    @Test fun neverForProOrWhenSwitchedOff() {
        assertFalse(UpgradePrompt.dueOnOpen(plan(3, pro = true)))
        assertFalse(UpgradePrompt.dueOnOpen(plan(0)))
    }

    @Test fun perksFollowTheAdminValues() {
        val titles = upgradePerks(MyPlan.FREE_DEFAULTS).map { it.title }
        assertTrue("Streak saves" in titles)
        assertEquals("8 a month", upgradePerks(MyPlan.FREE_DEFAULTS).first { it.title == "Streak saves" }.pro)
        val same = MyPlan.FREE_DEFAULTS.copy(features = MyPlan.FREE_DEFAULTS.features.map { if (it.key == MyPlan.F.STREAK_RESTORES) it.copy(pro = it.free) else it })
        assertFalse("Streak saves" in upgradePerks(same).map { it.title })
    }
}
