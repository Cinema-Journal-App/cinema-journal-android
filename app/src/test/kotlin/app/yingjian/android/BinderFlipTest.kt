package app.yingjian.android

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.TransformOrigin
import org.junit.Assert.*
import org.junit.Test

class BinderFlipTest {
    @Test fun restingPagePreservesPosterBounds() {
        val page = binderFlipState(0f)
        assertTrue(page.pinToViewport)
        assertEquals(0f, page.translationX(1080f))
        assertEquals(0f, page.rotationY)
        assertEquals(1f, page.scale)
        assertEquals(1f, page.alpha)
        assertEquals(2f, page.zIndex)
        assertEquals(0f, page.sheen)
        assertEquals(0f, page.shadow)
    }

    @Test fun frontTurnsAboveTheRevealedSheet() {
        for (p in listOf(.001f, .25f, .5f, .76f, .96f, .979f)) {
            val front = binderFlipState(p)
            val below = binderFlipState(p - 1f)
            assertTrue(front.pinToViewport && below.pinToViewport)
            assertEquals(p * 1080f, front.translationX(1080f))
            assertEquals((p - 1f) * 1080f, below.translationX(1080f))
            assertEquals(TransformOrigin(0f, .5f), front.origin)
            assertEquals(-98f * FastOutSlowInEasing.transform(p), front.rotationY)
            assertEquals(2f - p, front.zIndex)
            assertTrue(front.zIndex > below.zIndex)
            assertEquals(p, below.zIndex, .00001f)
            assertEquals(0f, below.rotationY)
            assertEquals(.965f + .035f * p, below.scale, .00001f)
            assertEquals(.38f * (1f - p), below.shadow, .00001f)
        }
        assertTrue(binderFlipState(.4f).sheen > 0f)
    }

    @Test fun frontFadesBeforeItLeavesTheViewport() {
        assertEquals(1f, binderFlipState(.76f).alpha)
        assertEquals(.5f, binderFlipState(.86f).alpha, .00001f)
        assertEquals(0f, binderFlipState(.96f).alpha)
    }

    @Test fun offscreenAndOverscrollNeverPinInvisiblePages() {
        for (p in listOf(-3f, -1.01f, -1f, .98f, 1f, 1.01f, 3f)) {
            val page = binderFlipState(p)
            assertFalse(page.pinToViewport)
            assertEquals(0f, page.translationX(1080f))
            assertEquals(0f, page.alpha)
            assertEquals(0f, page.zIndex)
            assertTrue(page.rotationY.isFinite() && page.scale.isFinite())
            assertEquals(0f, page.shadow)
            assertEquals(0f, page.sheen)
        }
    }
}
