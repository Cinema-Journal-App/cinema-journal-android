package app.yingjian.android

import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal data class TicketMotion(
    val page: Page, val destination: Browsing?, val initialId: String?, val progress: State<Float>?
)
internal val LocalTicketMotion = compositionLocalOf<TicketMotion?> { null }

internal fun ticketMotion(page: Page, motion: DetailMotion?, detail: Browsing?, tickets: Boolean): TicketMotion {
    val preview = motion?.gesture != null
    val opening = motion?.takeIf { tickets && !preview && it.opening && detail != null && detail.featured == null }
    return TicketMotion(page, detail.takeIf { preview }, opening?.last?.initialId, opening?.entry)
}

@Composable
internal fun Modifier.posterFlight(
    id: String,
    featured: Boolean = false,
    sourceCorner: Dp = colors.posterRadius,
    endCorner: Dp = sourceCorner,
    ticket: Boolean = false
): Modifier {
    val motion = LocalTicketMotion.current ?: return this
    val key = sourcePosterWindowKey(motion.page, id, featured)
    return with(LocalDensity.current) {
        this@posterFlight.sourcePosterSlot(key, sourceCorner.toPx(), endCorner.toPx(), ticket)
    }
}

@Composable
internal fun Modifier.tearStub(id: String, stub: Dp): Modifier {
    val motion = LocalTicketMotion.current ?: return this
    if (motion.initialId != id) return this
    val progress = motion.progress ?: return this
    return drawWithContent {
        val split = size.width - stub.toPx()
        val p = FastOutSlowInEasing.transform(progress.value)
        if (p == 0f) drawContent() else {
            translate(-18.dp.toPx() * p, 8.dp.toPx() * p) {
                rotate(-3.5f * p, Offset(split, 0f)) {
                    clipRect(right = split) { this@drawWithContent.drawContent() }
                }
            }
            translate(90.dp.toPx() * p, 46.dp.toPx() * p) {
                rotate(21f * p, Offset(split, size.height)) {
                    clipRect(left = split) { this@drawWithContent.drawContent() }
                }
            }
        }
    }
}

@Composable
internal fun Modifier.unfoldTicket(id: String): Modifier {
    val motion = LocalTicketMotion.current ?: return this
    if (motion.initialId != id) return this
    val progress = motion.progress ?: return this
    return graphicsLayer {
        val fold = 1f - LinearOutSlowInEasing.transform(progress.value.segment(.35f, 1f))
        transformOrigin = TransformOrigin(.5f, 0f)
        rotationX = -62f * fold
        scaleY = 1f - .68f * fold
        alpha = 1 - fold
        cameraDistance = 14f
    }
}
