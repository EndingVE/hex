package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlatChromeTest {
    @Test fun flatThemesNeverShowTextOnEnterKey() {
        assertFalse(FlatChrome.enterShowsText(flat = true))
        assertTrue(FlatChrome.enterShowsText(flat = false))
    }

    @Test fun flatThemesHideIdleHintUnlessMenuIsOpen() {
        assertFalse(FlatChrome.showIdleHint(flat = true, choosing = false))
        assertTrue(FlatChrome.showIdleHint(flat = true, choosing = true))
        assertTrue(FlatChrome.showIdleHint(flat = false, choosing = false))
        assertTrue(FlatChrome.showIdleHint(flat = false, choosing = true))
    }

    @Test fun spaceLabelStaysVisibleForHoldThenFadesToZero() {
        assertEquals(1f, FlatChrome.spaceLabelAlpha(0L), 1e-6f)
        assertEquals(1f, FlatChrome.spaceLabelAlpha(1200L), 1e-6f)
        val mid = FlatChrome.spaceLabelAlpha(1325L)
        assertTrue("expected mid-fade in (0,1), was $mid", mid > 0.1f && mid < 0.9f)
        assertEquals(0f, FlatChrome.spaceLabelAlpha(1450L), 1e-6f)
        assertEquals(0f, FlatChrome.spaceLabelAlpha(5000L), 1e-6f)
    }
}
