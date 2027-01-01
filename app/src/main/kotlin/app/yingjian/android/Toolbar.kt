package app.yingjian.android

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 24 × 24 的光学边界，所有路径在首次使用时解析一次，首帧就能画出按钮。
internal enum class BarSymbol(outline: String, solid: String = "", weight: Float = 1.8f) {
    Back("M15.7 3.8 7.5 12l8.2 8.2", weight = 2.4f),
    Close("M5.3 5.3 18.7 18.7M18.7 5.3 5.3 18.7", weight = 2.2f),
    Search("M17.1 9.9a7.3 7.3 0 1 1-14.6 0 7.3 7.3 0 1 1 14.6 0M15.1 15.2l6.3 6.3", weight = 2f),
    More("", (0..2).joinToString(" ") { "M${2.7f + it * 7.5f} 12a1.8 1.8 0 1 0 3.6 0 1.8 1.8 0 1 0-3.6 0Z" }),
    Stats("M3.6 12h1.8q1.2 0 1.2 1.2v6.6Q6.6 21 5.4 21H3.6q-1.2 0-1.2-1.2v-6.6Q2.4 12 3.6 12Z " +
        "M11.1 7.5h1.8q1.2 0 1.2 1.2v11.1q0 1.2-1.2 1.2h-1.8q-1.2 0-1.2-1.2V8.7q0-1.2 1.2-1.2Z " +
        "M18.6 3h1.8q1.2 0 1.2 1.2v15.6q0 1.2-1.2 1.2h-1.8q-1.2 0-1.2-1.2V4.2Q17.4 3 18.6 3Z", weight = 1.65f),
    Sync("M4.1 9.2A8.6 8.6 0 0 1 20 8.6M19.9 14.8A8.6 8.6 0 0 1 4 15.4",
        "M21.2 4.6q.8-.7.8.4v5.2q0 .8-.8.8h-5.3q-1 0-.3-.8ZM2.8 19.4q-.8.7-.8-.4v-5.2q0-.8.8-.8h5.3q1 0 .3.8Z"),
    Sort("M2.4 7.5 7 2.8l4.6 4.7M7 3v18M12.4 16.5l4.6 4.7 4.6-4.7M17 21V3"),
    Columns("M4 4h16q2 0 2 2v12q0 2-2 2H4q-2 0-2-2V6q0-2 2-2ZM8.7 4v16M15.3 4v16"),
    Grid((0..8).joinToString(" ") {
        "M${3.3f + it % 3 * 7.4f} ${2.2f + it / 3 * 7.4f}h2.6q1.1 0 1.1 1.1v2.6" +
            "q0 1.1-1.1 1.1h-2.6q-1.1 0-1.1-1.1v-2.6q0-1.1 1.1-1.1Z"
    }, weight = 1.45f),
    Ticket("M4 5H20q2 0 2 2v2.4a2.6 2.6 0 0 0 0 5.2V17q0 2-2 2H4q-2 0-2-2v-2.4a2.6 2.6 0 0 0 0-5.2V7q0-2 2-2ZM8 5v2M8 11v2M8 17v2"),
    Play("M5 4.3h14q3.3 0 3.3 3.3v8.8q0 3.3-3.3 3.3H5q-3.3 0-3.3-3.3V7.6q0-3.3 3.3-3.3Z",
        "M9.6 8.9q0-1.1 1-.5l5.1 3.1q.9.5 0 1l-5.1 3.1q-1 .6-1-.5Z"),
    Share("M7.6 8.7h-1Q4 8.7 4 11.3v7.4q0 2.7 2.7 2.7h10.6q2.7 0 2.7-2.7v-7.4q0-2.6-2.6-2.6h-1M12 14V2M8 6l4-4 4 4"),
    Edit("M4.3 15.9 17.4 2.8q1-1 2 0l1.8 1.8q1 1 0 2L8.1 19.7l-5.8 2Z M15.3 4.9l3.8 3.8M4.3 15.9l3.8 3.8"),
    Expand("M3.5 10V3.5H10M4 4l6.3 6.3M14 20.5h6.5V14M20 20l-6.3-6.3"),
    Collapse("M10 3.5V10H3.5M4 4l5.5 5.5M14 20.5V14h6.5M20 20l-5.5-5.5"),
    Calendar("M5 5h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2V7q0-2 2-2ZM3 10h18M7 2v5M17 2v5M7 14h1M12 14h1M7 17.5h1");

    private val line by lazy { outline.takeIf { it.isNotEmpty() }?.let { PathParser().parsePathString(it).toPath() } }
    private val fill by lazy { solid.takeIf { it.isNotEmpty() }?.let { PathParser().parsePathString(it).toPath() } }
    private val stroke = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round)

    @Composable
    fun Draw(modifier: Modifier = Modifier, tint: Color = colors.ink, relief: Boolean = colors.isCinema && colors.dark) {
        Canvas(modifier.size(24.dp)) {
            if (relief) translate(top = -1f) {
                val shade = Color(0x59000000)
                scale(size.minDimension / 24f, pivot = Offset.Zero) {
                    line?.let { drawPath(it, shade, style = stroke) }
                    fill?.let { drawPath(it, shade) }
                }
            }
            scale(size.minDimension / 24f, pivot = Offset.Zero) {
                line?.let { drawPath(it, tint, style = stroke) }
                fill?.let { drawPath(it, tint) }
            }
        }
    }
}

internal data class BarTitle(val text: String = "", val wordmark: Boolean = false) {
    val empty get() = text.isEmpty() && !wordmark

    @Composable
    fun Draw() {
        if (wordmark) Wordmark(compact = true)
        else if (text.isNotEmpty()) Text(text, style = barTextStyle, color = if (colors.isCinema) colors.cinema.chromeBar.content else colors.ink, fontWeight = FontWeight.SemiBold,
            fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// 普通切页只有栈顶的工具栏，点击区域和图标都留在窗口坐标系。
// 手势预览和独立窗口在页面内绘制，随整页一起移动。
internal class BarSlot(val page: Page) {
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
    var title by mutableStateOf(BarTitle())
    var onBarTap: (() -> Unit)? = null
    var inPage by mutableStateOf(false)
        private set

    // 两处布局共用一个位置开关。预览结束时内容仍在，窗口无需等待下一帧重新注册。
    @Composable
    fun FollowPage() {
        DisposableEffect(this) {
            inPage = true
            onDispose { inPage = false }
        }
    }
}
internal val LocalBarSlot = compositionLocalOf<BarSlot?> { null }
private val LocalBarInput = compositionLocalOf<Modifier> { Modifier }
internal val barHeight @Composable get() = if (colors.isCinema) 56.dp else 60.dp
internal val barTextStyle @Composable get() = if (colors.isCinema && colors.dark) LocalTextStyle.current.copy(
    shadow = androidx.compose.ui.graphics.Shadow(Color(0x59000000), Offset(0f, -1f), 0f)
) else LocalTextStyle.current

@Composable
internal fun WindowBar(active: Page, bars: Map<Page, BarSlot>, model: JournalModel) {
    // NavDisplay 在下一帧才组合新页面。旧栏留到新栏可画的同一帧，事件仍按当前栈顶分发。
    var shown by remember { mutableStateOf(active) }
    val owner = if (active == Page.Screening || bars.getValue(active).content != null) active else shown
    SideEffect { shown = owner }
    val slot = bars.getValue(owner)
    if (slot.inPage) return
    val draw = slot.content ?: return
    val chrome = if (owner == Page.Home || owner == Page.Detail) Modifier else Modifier.cinemaChromeBar()
    // 子按钮先处理按下事件，顶栏只接收未被消费的触摸。
    val input = if (colors.isCinema && owner != Page.Detail) Modifier.pointerInput(slot) {
        detectTapGestures { slot.onBarTap?.invoke() }
    } else Modifier
    Box(Modifier.fillMaxWidth().then(chrome).then(input).windowInsetsPadding(
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    )) {
        // 只过渡居中文字。按钮和热区立即切到当前页面，地图和详情有自己的浮动控件。
        if (owner != Page.Detail && owner != Page.Map) {
            Box(Modifier.align(Alignment.Center).padding(horizontal = 82.dp)) {
                if (LocalReducedMotion.current) slot.title.Draw()
                else AnimatedContent(slot.title, contentAlignment = Alignment.Center, transitionSpec = {
                    val delay = if (initialState.empty) 0 else 75
                    (fadeIn(tween(130, delayMillis = delay)) togetherWith fadeOut(tween(75))).using(null)
                }, label = "顶栏标题") { it.Draw() }
            }
        }
        key(owner) {
            CompositionLocalProvider(LocalBarInput provides Modifier.pageInput(owner, model)) {
                draw()
            }
        }
    }
}

@Composable
internal fun JournalBar(
    modifier: Modifier = Modifier, title: String = "", wordmark: Boolean = false,
    onBarTap: (() -> Unit)? = null, content: @Composable BoxScope.() -> Unit
) {
    val slot = LocalBarSlot.current
    val inPage = slot == null || slot.inPage
    val heading = BarTitle(title, wordmark)
    // 首页、详情的取样层独立于顶栏。表单的取样层包含顶栏，页内绘制时不能取样自身。
    val source = if (!inPage || slot?.page == Page.Home || slot?.page == Page.Detail) LocalContentBackdrop.current else null
    val draw: @Composable () -> Unit = {
        CompositionLocalProvider(LocalContentBackdrop provides source) {
            val chrome = if (slot == null || inPage && slot.page != Page.Home && slot.page != Page.Map && slot.page != Page.Detail) Modifier.cinemaChromeBar() else Modifier
            val input = if (colors.isCinema && inPage && slot?.page != Page.Home) {
                Modifier.pointerInput(Unit) { detectTapGestures { } }
            } else Modifier
            Box(modifier.fillMaxWidth().height(barHeight).then(chrome).then(input)
                .padding(horizontal = if (colors.isCinema) 6.dp else 14.dp)) {
                if (inPage && !heading.empty) {
                    Box(Modifier.align(Alignment.Center).padding(horizontal = 68.dp)) { heading.Draw() }
                }
                content()
            }
        }
    }
    if (slot != null) {
        val latest by rememberUpdatedState(draw)
        SideEffect {
            slot.title = heading
            slot.onBarTap = onBarTap
        }
        DisposableEffect(slot) {
            val controls: @Composable () -> Unit = { latest() }
            slot.content = controls
            onDispose {
                if (slot.content === controls) {
                    slot.content = null
                    slot.onBarTap = null
                }
            }
        }
    }
    if (inPage) draw() else Spacer(Modifier.fillMaxWidth().height(barHeight))
}

@Composable
internal fun Modifier.barSurface(kind: FrostKind, pressed: Boolean = false): Modifier {
    if (colors.isCinema) {
        if (kind == FrostKind.DarkStage) return frostedSurface(kind, rowShape, pressed = pressed)
        if (!pressed) return this
        return background(colors.cinema.chromePressed, rowShape)
    }
    val layer = if (kind == FrostKind.HeaderControl)
        dropShadow(CircleShape, Shadow(5.dp, Color.Black.copy(.14f), offset = DpOffset(0.dp, 1.dp)))
    else shadow(4.dp, CircleShape, clip = false)
    return layer.frostedSurface(kind, CircleShape)
}

@Composable
private fun Modifier.barClick(
    onClick: () -> Unit, enabled: Boolean = true, longLabel: String? = null, onLongClick: (() -> Unit)? = null,
    interaction: MutableInteractionSource, tint: Color = colors.ink
): Modifier {
    val down = interaction.collectIsPressedAsState()
    val focused = interaction.collectIsFocusedAsState()
    val cinema = colors.isCinema
    val ink = tint.copy(.10f)
    val radius = colors.controlRadius
    return then(LocalBarInput.current).drawWithContent {
        drawContent()
        if ((!cinema && down.value) || focused.value) inset(2.dp.toPx()) {
            drawRoundRect(ink, cornerRadius = CornerRadius(if (cinema) radius.toPx() else size.height / 2))
        }
    }.combinedClickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button,
        onLongClickLabel = longLabel, onLongClick = onLongClick, onClick = onClick)
}

@Composable
internal fun BarGroup(modifier: Modifier = Modifier, kind: FrostKind = FrostKind.Toolbar,
                      content: @Composable RowScope.() -> Unit) {
    Box(modifier) {
        Spacer(Modifier.matchParentSize().padding(2.dp).barSurface(kind))
        Row(Modifier.height(48.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
internal fun BarButton(
    symbol: BarSymbol, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    grouped: Boolean = false, kind: FrostKind = FrostKind.Toolbar,
    tint: Color = if (kind == FrostKind.DarkStage) Color.White else if (colors.isCinema) colors.cinema.chromeIcon else colors.ink,
    longLabel: String? = null, onLongClick: (() -> Unit)? = null, badge: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed = colors.isCinema && interaction.collectIsPressedAsState().value
    Box(modifier.size(48.dp).semantics { contentDescription = label }
        .barClick(onClick, longLabel = longLabel, onLongClick = onLongClick, interaction = interaction, tint = tint),
        contentAlignment = Alignment.Center) {
        if (!grouped || pressed) Spacer(Modifier.size(44.dp).barSurface(kind, pressed))
        symbol.Draw(if (pressed) Modifier.offset(y = 1.dp) else Modifier, tint)
        if (badge) Box(Modifier.offset(11.dp, (-10).dp).size(6.dp).background(colors.accent, CircleShape))
    }
}

@Composable
fun BarAction(
    label: String, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = true, onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed = colors.isCinema && interaction.collectIsPressedAsState().value
    Box(modifier.height(48.dp).widthIn(min = 64.dp).barClick(onClick, enabled, interaction = interaction), contentAlignment = Alignment.Center) {
        val accent = colors.isCinema && enabled && primary
        val face = Modifier.matchParentSize().padding(2.dp)
        Spacer(if (colors.isCinema) face.padding(vertical = 3.dp).tactileSurface(
            if (accent) colors.cinema.accentControl else colors.cinema.control, rowShape, pressed)
            else face.barSurface(FrostKind.Toolbar, pressed))
        Text(label, Modifier.then(if (pressed) Modifier.offset(y = 1.dp) else Modifier).padding(horizontal = 16.dp), maxLines = 1,
            style = if (accent) barTextStyle.copy(shadow = accentTextShadow) else barTextStyle, color = if (colors.isCinema) {
                if (accent) Color.White else if (enabled) colors.cinema.control.content else colors.muted
            } else if (enabled) colors.accent else colors.muted.copy(alpha = .55f),
            fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = 0.sp, fontWeight = if (accent) FontWeight.Bold else FontWeight.SemiBold)
    }
}
