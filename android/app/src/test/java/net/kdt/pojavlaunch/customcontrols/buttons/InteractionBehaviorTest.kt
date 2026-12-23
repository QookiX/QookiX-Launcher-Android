package net.kdt.pojavlaunch.customcontrols.buttons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InteractionBehaviorTest {
    @Test fun toggleTakesPrecedenceOverSwipeable() {
        val behavior = InteractionBehavior.of(true, true)
        assertEquals(InteractionBehavior.TOGGLE, behavior)
        assertFalse(behavior.releaseOnOutOfBounds)
        assertFalse(behavior.canBeSwipedTo)
        assertTrue(behavior.blocksSwipeChain)
    }

    @Test fun swipeableAndPressFlagsMatchModel() {
        val swipable = InteractionBehavior.of(false, true)
        assertEquals(InteractionBehavior.SWIPABLE, swipable)
        assertTrue(swipable.releaseOnOutOfBounds)
        assertTrue(swipable.canBeSwipedTo)
        assertFalse(swipable.blocksSwipeChain)

        val press = InteractionBehavior.of(false, false)
        assertEquals(InteractionBehavior.PRESS, press)
        assertFalse(press.releaseOnOutOfBounds)
        assertFalse(press.canBeSwipedTo)
        assertFalse(press.blocksSwipeChain)
        assertEquals(InteractionBehavior.PRESS, InteractionBehavior.of(null))
    }
}
