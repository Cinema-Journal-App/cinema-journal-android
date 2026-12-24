package app.yingjian.android

import android.graphics.Rect
import android.os.Build
import android.view.WindowInsets
import android.view.WindowMetrics
import android.window.BackEvent
import androidx.test.filters.SdkSuppress
import org.junit.Assert.*
import org.junit.Test

@SdkSuppress(minSdkVersion = 34)
class XiaomiBackTest {
    @Test fun matchesManufacturerOrBrand() {
        assertTrue(isXiaomiDevice("Xiaomi", "Redmi"))
        assertTrue(isXiaomiDevice("XIAOMI", "unknown"))
        assertTrue(isXiaomiDevice("unknown", "REDMI"))
        assertTrue(isXiaomiDevice("unknown", "POCO"))
        assertFalse(isXiaomiDevice("OPPO", "OPPO"))
        assertFalse(isXiaomiDevice("Google", "google"))
    }

    @Test fun tabletUsesWindowWidthAndSlowsPastTheLinearRange() {
        val tablet = WindowMetrics(Rect(0, 0, 2400, 1500), WindowInsets.CONSUMED, 2f)
        val split = WindowMetrics(Rect(1600, 0, 2400, 1500), WindowInsets.CONSUMED, 2f)
        fun move(px: Float, window: WindowMetrics) =
            BackEvent(2360f - px, 500f, 1f, BackEvent.EDGE_RIGHT).limitToTouch(2360f, window).progress
        assertEquals(.21067f, move(240f, tablet), .0001f)
        assertEquals(.3f, move(240f, split), .0001f)
        assertEquals(.83333f, move(1200f, tablet), .0001f)
        assertEquals(0f, move(-10f, tablet), 0f)
    }

    @Test fun preservesSystemReboundCoverAndEventMetadata() {
        val phone = WindowMetrics(Rect(0, 0, 1224, 2912), WindowInsets.CONSUMED, 3.25f)
        val rebound = BackEvent(158f, 600f, .04f, BackEvent.EDGE_LEFT)
        assertSame(rebound, rebound.limitToTouch(38f, phone))
        val full = if (Build.VERSION.SDK_INT >= 36) BackEvent(158f, 600f, 1f, BackEvent.EDGE_LEFT, 456L)
            else BackEvent(158f, 600f, 1f, BackEvent.EDGE_LEFT)
        assertSame(full, full.limitToTouch(38f, null))
        val clamped = full.limitToTouch(38f, phone)
        assertEquals(120f / 1224f, clamped.progress, .00001f)
        assertEquals(full.touchX, clamped.touchX, 0f)
        assertEquals(full.touchY, clamped.touchY, 0f)
        assertEquals(full.swipeEdge, clamped.swipeEdge)
        if (Build.VERSION.SDK_INT >= 36) {
            assertEquals(456L, clamped.frameTimeMillis)
            val button = BackEvent(Float.NaN, Float.NaN, .7f, BackEvent.EDGE_NONE)
            assertSame(button, button.limitToTouch(0f, phone))
        }
    }
}
