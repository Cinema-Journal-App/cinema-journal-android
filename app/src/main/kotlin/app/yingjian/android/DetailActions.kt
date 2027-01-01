package app.yingjian.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun DetailActions(
    position: Int, total: Int, infoAlpha: () -> Float, onBack: () -> Unit, onScreen: () -> Unit,
    onShare: () -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier
) {
    JournalBar(if (colors.isCinema) modifier.padding(top = 6.dp) else modifier) {
        if (colors.isCinema) {
            RigoDiscButton("返回", onBack, Modifier.align(Alignment.CenterStart).padding(start = 14.dp).testTag("back"), diameter = 42.dp) {
                BarSymbol.Back.Draw(Modifier.size(21.dp), tint = it, relief = false)
            }
            if (total > 0) {
                val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val compact = fontScale > 1.1f && total >= 100 || total > 999
                MechanicalCounterWindow(
                    position = position, total = total, compact = compact,
                    modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = infoAlpha() }.testTag("pageNumberPill")
                )
            }
            return@JournalBar
        }
        BarButton(BarSymbol.Back, "返回", onBack, Modifier.align(Alignment.CenterStart).testTag("back"))
        BoxWithConstraints(Modifier.align(Alignment.CenterStart).padding(start = 58.dp, end = 154.dp)) {
            if (total > 0 && maxWidth >= 50.dp) {
                val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val label = if (fontScale > 1.1f && total >= 100 || total > 999) "$position/$total" else "$position / $total"
                Box(
                    Modifier.graphicsLayer { alpha = infoAlpha() }
                        .frostedSurface(FrostKind.DeepPageNumber, CircleShape)
                        .testTag("pageNumberPill").padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, Modifier
                        .testTag("pageNumber").semantics { contentDescription = "第${position}页，共${total}页" },
                        style = barTextStyle, fontFamily = mono, color = Color.White, autoSize = TextAutoSize.StepBased(8.sp / fontScale, 12.sp),
                        lineHeight = 15.sp / fontScale, maxLines = 1, letterSpacing = 0.sp)
                }
            }
        }
        BarGroup(Modifier.align(Alignment.CenterEnd)) {
            BarButton(BarSymbol.Play, "从当前场次放映", onScreen, Modifier.testTag("playCurrent"), grouped = true)
            BarButton(BarSymbol.Share, "分享票根", onShare, Modifier.testTag("share"), grouped = true)
            BarButton(BarSymbol.Edit, "编辑记录", onEdit, Modifier.testTag("edit"), grouped = true)
        }
    }
}
