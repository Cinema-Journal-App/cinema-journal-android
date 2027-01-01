package app.yingjian.android

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.layout

internal data class BinderFlipState(
    val pinToViewport: Boolean,
    val zIndex: Float,
    val alpha: Float,
    val offset: Float = 0f,
    val rotationY: Float = 0f,
    val scale: Float = 1f,
    val shadow: Float = 0f,
    val sheen: Float = 0f
) {
    val origin get() = TransformOrigin(0f, .5f)
    fun translationX(width: Float) = if (pinToViewport) offset * width else 0f
}

private val offPage = BinderFlipState(false, 0f, 0f)
private val restingPage = BinderFlipState(true, 2f, 1f)

internal fun binderFlipState(pageOffset: Float): BinderFlipState {
    // 透明图层仍参与命中测试，区间外必须保留 Pager 的原始位置。
    if (pageOffset <= -1f || pageOffset >= .98f) return offPage
    if (pageOffset == 0f) return restingPage
    if (pageOffset < 0f) {
        val reveal = 1f + pageOffset
        return BinderFlipState(true, reveal, 1f, pageOffset, scale = .965f + .035f * reveal,
            shadow = .38f * (1f - reveal))
    }
    val turn = FastOutSlowInEasing.transform(pageOffset)
    val fade = pageOffset.segment(.76f, .96f)
    return BinderFlipState(true, 2f - pageOffset, 1f - fade * fade * (3f - 2f * fade), pageOffset,
        rotationY = -98f * turn, sheen = 4f * turn * (1f - turn))
}

@Composable
internal fun Modifier.binderFlip(pager: PagerState, index: Int, backdrop: GraphicsLayer, paper: Color): Modifier {
    val flip = remember(pager, index) {
        derivedStateOf { binderFlipState((pager.currentPage - index) + pager.currentPageOffsetFraction) }
    }
    // 在放置阶段更新层级，拖动时无需重组详情正文。
    return layout { measurable, constraints ->
        val page = measurable.measure(constraints)
        layout(page.width, page.height) {
            page.place(0, 0, zIndex = flip.value.zIndex)
        }
    }.graphicsLayer {
        val state = flip.value
        translationX = state.translationX(size.width)
        transformOrigin = state.origin
        cameraDistance = 18f * density
        rotationY = state.rotationY
        scaleX = state.scale
        scaleY = state.scale
        alpha = state.alpha
    }.drawWithCache {
        val gloss = Brush.horizontalGradient(0f to Color.Transparent, .42f to Color.White.copy(.16f),
            1f to Color.Transparent, endX = size.width * .55f)
        val hinge = Brush.horizontalGradient(listOf(Color.Black.copy(.17f), Color.Transparent),
            endX = size.width * .16f)
        val cast = Brush.horizontalGradient(0f to Color.Black, .65f to Color.Black.copy(.83f),
            1f to Color.Transparent)
        onDrawWithContent {
            val state = flip.value
            if (state.sheen > 0f) {
                // 正文原本透明，翻起时用同一张背景遮住下一页。
                drawRect(paper)
                drawLayer(backdrop)
            }
            drawContent()
            if (state.sheen > 0f) {
                drawRect(hinge, alpha = state.sheen)
                translate(left = (.85f + state.rotationY / 98f * 1.3f) * size.width) {
                    drawRect(gloss, alpha = state.sheen)
                }
            } else if (state.shadow > 0f) {
                translate(left = -(1f + state.offset) * size.width) { drawRect(cast, alpha = state.shadow) }
            }
        }
    }
}
