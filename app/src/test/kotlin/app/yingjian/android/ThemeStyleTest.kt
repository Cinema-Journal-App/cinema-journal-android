package app.yingjian.android

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ThemeStyleTest {
    @Test fun localPreferenceDefaultsToPaper() {
        for (key in listOf(null, "", "unknown", "paper")) assertEquals(ThemeStyle.Paper, ThemeStyle.parse(key))
        assertEquals(ThemeStyle.Cinema, ThemeStyle.parse("cinema"))
        assertEquals(ThemeStyle.Paper, JournalState(Appearance.System, false, PosterColumns(0, 0)).themeStyle)
    }

    @Test fun cinemaPaperAndActionBar() {
        assertEquals(6.dp, segmentThumbRadius)
        val day = CinemaPalette(false)
        val night = CinemaPalette(true)
        assertEquals(Color(0xffeae8e2), day.paper)
        assertEquals(Color(0xff131416), night.paper)
        assertEquals(Color(0xfff8f8f6), day.chromeBar.top)
        assertEquals(Color(0xffe8e7e2), day.chromeBar.bottom)
        assertEquals(Color(0xff202226), night.chromeBar.top)
        assertEquals(Color(0xff181a1e), night.chromeBar.bottom)
        assertEquals(Color(0xff1e1f22), day.chromeBar.content)
        assertEquals(Color(0xff46484e), day.chromeIcon)
        assertEquals(Color(0xfff2f3f6), night.chromeBar.content)
        assertEquals(Color(0xffed6f00), day.accentControl.top)
        assertEquals(Color(0xffce4a09), day.accentControl.bottom)
        assertEquals(Color(0xffed6f00), night.accentControl.top)
        assertEquals(Color(0xffce4a09), night.accentControl.bottom)
        assertEquals(Color(0xfff5f4f0), day.surface.bottom)
        assertEquals(Color(0xffc8c7c1), day.surface.border)
        assertEquals(Color(0xffeaeae6), day.control.bottom)
        assertEquals(Color(0xffe1e0db), day.well.top)
        assertEquals(Color(0xffecebe7), day.well.bottom)
        for (c in listOf(day, night)) {
            assertTrue(contrast(c.ink, c.paper) >= 7f)
            assertTrue(contrast(c.control.content, c.control.pressedTop) >= 7f)
            for (background in listOf(c.chromeBar.top, c.chromeBar.bottom)) {
                assertTrue(contrast(c.chromeBar.content, background) >= 7f)
                assertTrue(contrast(c.chromeIcon, background) >= 7f)
            }
            val orange = c.accentControl
            assertEquals(Color.White, orange.content)
            assertTrue(contrast(orange.content, orange.top) >= 3f)
            assertTrue(contrast(orange.content, orange.bottom) >= 4.5f)
            assertTrue(contrast(c.ink, c.well.top) >= 7f)
            assertTrue(contrast(c.ink, c.surface.bottom) >= 7f)
            assertTrue(contrast(c.ink, c.tabs.last()) >= 7f)
        }
    }

    @Test fun fanFollowsTheNearestNodeOutsideTheDeadZone() {
        for (radius in listOf(108f, 324f)) {
            fun hit(x: Float, y: Float) = radialHit(Offset(x, y) * radius, radius)
            assertNull(hit(-.44f, 0f))
            assertEquals(Shortcut.Album, hit(-.45f, 0f))
            assertEquals(Shortcut.Album, hit(-1f, .1f))
            assertEquals(Shortcut.Album, hit(-1f, -.45f))
            assertEquals(Shortcut.Camera, hit(-1f, -.55f))
            assertEquals(Shortcut.Camera, hit(-.55f, -1f))
            assertEquals(Shortcut.Manual, hit(-.45f, -1f))
            assertEquals(Shortcut.Manual, hit(0f, -1f))
            assertNull(hit(.5f, -1f))
            assertNull(hit(-1f, .5f))
            assertNull(hit(0f, 1f))
        }
    }

    @Test fun cinemaTicketHasSquareCutCornersAndOnlyOneSerratedEdge() {
        val size = Size(120f, 60f)
        for (pitch in listOf(3f, 6f)) {
            val depth = pitch / 3f
            for (side in listOf(true, false)) {
                val points = mutableListOf(Offset.Zero)
                ticketOutline(size, side, pitch, depth) { points.add(it) }
                assertEquals(Offset(120f, 0f), points[1])
                assertEquals(Offset(0f, 60f), points.last())
                if (side) assertEquals(Offset(120f, 60f), points[points.lastIndex - 1])
                else assertEquals(Offset(120f, 60f), points[2])
                val teeth = if (side) points.drop(2).dropLast(1) else points.drop(3)
                teeth.chunked(2).forEach { (valley, tip) ->
                    assertEquals(if (side) 120f - depth else 60f - depth, if (side) valley.x else valley.y)
                    assertEquals(if (side) 120f else 60f, if (side) tip.x else tip.y)
                }
            }
        }
    }

    @Test fun ticketTeethFitAcrossDensities() {
        for (density in listOf(1f, 2.75f, 3.5f)) {
            assertEquals(31, toothCount(188f * density, 6f * density))
            assertEquals(58, toothCount(350f * density, 6f * density))
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance()
        val y = b.luminance()
        return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
    }

    @Test fun palettesKeepTextLegible() {
        val tokens = JSONObject(File("build/generated/yingjian/assets/tokens.json").readText())
        for (dark in listOf(false, true)) {
            val original = Palette(tokens, dark)
            assertEquals(ThemeStyle.Paper, original.style)
            assertEquals(if (dark) Color(0xff0d0c0b) else Color(0xfff3eee5), original.paper)
            for (style in ThemeStyle.entries) {
                val p = Palette(tokens, dark, style)
                assertEquals(if (p.isCinema) 12.dp else 18.dp, p.card)
                assertEquals(if (p.isCinema) 0.dp else 20.dp, p.ticket)
                assertEquals(if (p.isCinema) 0.dp else 16.dp, p.sideTicket)
                assertEquals(if (p.isCinema) 8.dp else 12.dp, p.controlRadius)
                assertEquals(if (p.isCinema) 0.dp else 10.dp, p.posterRadius)
                for (color in listOf(p.paper, p.surface, p.accent, p.ink, p.muted, p.amber, p.line)) {
                    assertTrue(color.isSpecified && color.alpha > 0f)
                }
                for (background in listOf(p.paper, p.surface)) {
                    assertTrue(contrast(p.ink, background) >= 7f)
                    assertTrue(contrast(p.muted, background) >= 3f)
                    assertTrue(contrast(p.accent, background) >= 3f)
                }
                if (style == ThemeStyle.Cinema) {
                    val c = p.cinema
                    assertTrue(contrast(p.ink, c.stub) >= 7f)
                    for (spec in listOf(c.control, c.surface, c.chromeBar, c.well, c.accentControl, c.stage)) {
                        assertTrue(spec.innerLit.alpha > 0f && spec.border.alpha > 0f && spec.shadow.alpha > 0f)
                        if (spec != c.accentControl) {
                            assertTrue(contrast(spec.content, spec.top) >= 4.5f)
                            assertTrue(contrast(spec.content, spec.bottom) >= 4.5f)
                        }
                    }
                }
            }
        }
    }
}
