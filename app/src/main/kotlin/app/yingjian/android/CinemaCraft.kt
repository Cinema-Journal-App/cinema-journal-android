package app.yingjian.android

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurDefaults
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import androidx.core.graphics.createBitmap
import kotlin.random.Random

@Immutable
data class TactileSurfaceSpec(
    val top: Color, val bottom: Color, val pressedTop: Color, val pressedBottom: Color,
    val border: Color, val innerLit: Color, val innerBottomShade: Color, val shadow: Color, val content: Color
)

@Immutable
class CinemaPalette(val dark: Boolean) {
    private fun tone(light: Long, night: Long) = Color(if (dark) night else light)

    val paper = tone(0xffeae8e2, 0xff131416)
    val ink = tone(0xff1f2024, 0xfff0f1f4)
    val muted = tone(0xff7a7d82, 0xff9598a0)
    val accent = tone(0xffd45208, 0xffff7e26)
    val amber = tone(0xffff7a1c, 0xffff9138)
    val focus = tone(0xfff26610, 0xffff812b)
    val divider = tone(0x1f000000, 0x66000000)
    val reflection = tone(0xd9ffffff, 0x18ffffff)
    val crease = tone(0x40000000, 0x80000000)
    val ridge = reflection
    private val shade = tone(0x12000000, 0x55000000)
    val control = TactileSurfaceSpec(
        tone(0xffffffff, 0xff2e3138), tone(0xffeaeae6, 0xff24272d),
        tone(0xffd9d8d3, 0xff202227), tone(0xfff1f1ee, 0xff2b2e34),
        tone(0xffbdbcb6, 0xff3a3d45), tone(0xe6ffffff, 0x1cffffff), divider, shade,
        tone(0xff232428, 0xfff0f1f4))
    val accentControl = TactileSurfaceSpec(
        Color(0xffed6f00), Color(0xffce4a09),
        Color(0xffdc5208), Color(0xfff26b18), Color(0xffa83e06),
        Color(0x55ffffff), divider, shade, Color.White)
    val surface = control.copy(top = tone(0xffffffff, 0xff1e2024), bottom = tone(0xfff5f4f0, 0xff191b1f),
        border = tone(0xffc8c7c1, 0xff2d3037), innerLit = tone(0xe6ffffff, 0x14ffffff),
        shadow = tone(0x20000000, 0x55000000),
        innerBottomShade = Color.Transparent, content = ink)
    val stub = tone(0xfff7f7f4, 0xff1d1f24)
    val chromeBar = surface.copy(top = tone(0xfff8f8f6, 0xff202226), bottom = tone(0xffe8e7e2, 0xff181a1e),
        border = tone(0xffbfbeb8, 0xff2e3037), innerLit = tone(0xffffffff, 0x14ffffff),
        shadow = tone(0x1e000000, 0x55000000), content = tone(0xff1e1f22, 0xfff2f3f6))
    val chromeIcon = tone(0xff46484e, 0xfff2f3f6)
    val chromePressed = tone(0x12000000, 0x2e000000)
    val well = control.copy(top = tone(0xffe1e0db, 0xff101114), bottom = tone(0xffecebe7, 0xff16181c),
        border = tone(0xffbdbcb6, 0xff2b2e35), innerLit = reflection)
    val stage = control.copy(top = Color(0xdc393c43), bottom = Color(0xdb191b1e),
        pressedTop = Color(0xeb111215), pressedBottom = Color(0xed24262b),
        border = Color(0x99000000), innerLit = Color(0x32ffffff), content = Color.White)
    val tabs = listOf(tone(0xfffdfdfc, 0xff1e2024), tone(0xfff4f3ef, 0xff191b1f))
}

private fun tile(width: Int, pixel: (Int, Int) -> Int): Brush {
    val pixels = IntArray(width * width) { pixel(it % width, it / width) }
    val bitmap = createBitmap(width, width).apply { setPixels(pixels, 0, width, 0, 0, width, width) }
    return ShaderBrush(ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

private val grain by lazy {
    val random = Random(37)
    // 经纬线每四像素交织，明暗交替的交点保留纤维起伏。
    tile(128) { x, y ->
        val warp = (x / 4 + y / 4) % 2 == 0
        val thread = if (warp) x else y
        val value = when (thread % 4) {
            0 -> 24
            1 -> 205
            2 -> 144
            else -> 80
        } + random.nextInt(-48, 49)
        0xff000000.toInt() or (value.coerceIn(0, 255) * 0x010101)
    }
}

@Composable
internal fun Modifier.cinemaCanvas(): Modifier {
    if (!colors.isCinema) return background(colors.paper)
    val c = colors.cinema
    return drawWithCache {
        val vignette = Brush.radialGradient(.48f to Color.Transparent, 1f to Color(0x09000000),
            radius = size.center.getDistance().coerceAtLeast(1f))
        onDrawBehind {
            drawRect(c.paper)
            drawRect(grain, alpha = if (c.dark) .048f else .045f)
            drawRect(vignette)
        }
    }
}

internal fun Modifier.cardShadow(shape: Shape, color: Color, elevation: Dp = 3.5.dp) =
    dropShadow(shape, Shadow(elevation, color, offset = DpOffset(0.dp, elevation / 2)))
        .dropShadow(shape, Shadow(1.dp, Color(0x14000000), offset = DpOffset(0.dp, 1.dp)))

@Composable
internal fun Modifier.tactileSurface(
    spec: TactileSurfaceSpec, shape: Shape, pressed: Boolean = false, elevation: Dp = 2.dp
): Modifier {
    if (!colors.isCinema) return this
    val card = spec === colors.cinema.surface
    val base = when {
        pressed -> offset(y = 1.dp)
        card && elevation > 0.dp -> cardShadow(shape, spec.shadow, elevation)
        elevation > 0.dp -> dropShadow(shape, Shadow(elevation, spec.shadow, offset = DpOffset(0.dp, elevation / 2)))
        else -> this
    }
    return base.clip(shape).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val face = Brush.verticalGradient(if (pressed) listOf(spec.pressedTop, spec.pressedBottom)
            else listOf(spec.top, spec.bottom))
        val bevel = Brush.verticalGradient(0f to if (pressed) spec.shadow else spec.innerLit,
            .48f to Color.Transparent, 1f to if (pressed) spec.innerLit else spec.innerBottomShade)
        val edge = Stroke(2.dp.toPx())
        val lip = Stroke(edge.width + if (card) 2.4.dp.toPx() else 2f)
        onDrawWithContent {
            drawRect(face)
            drawContent()
            drawOutline(outline, bevel, style = lip)
            drawOutline(outline, spec.border, style = edge)
        }
    }
}

internal val cinemaCardPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
internal val cinemaRowPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
internal val cinemaSectionPadding = PaddingValues(start = 18.dp, top = 22.dp, bottom = 10.dp)
internal val cinemaNotePadding = PaddingValues(start = 18.dp, end = 18.dp, top = 7.dp)
internal val cinemaVenueDivider = PaddingValues(start = 70.dp, end = 16.dp)

@Composable
internal fun Modifier.journalCard(shape: Shape, border: Dp = 0.dp): Modifier {
    if (colors.isCinema) return tactileSurface(colors.cinema.surface, shape, elevation = 3.5.dp)
    val card = clip(shape).background(colors.surface)
    return if (border > 0.dp) card.border(border, colors.line, shape) else card
}

@Composable
internal fun Modifier.journalGroupRow(top: Dp, bottom: Dp): Modifier {
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    if (!colors.isCinema) return clip(shape).background(colors.surface)
    if (top > 0.dp && bottom > 0.dp) return tactileSurface(colors.cinema.surface, shape, elevation = 3.5.dp)
    val spec = colors.cinema.surface
    val fill = lerp(spec.top, spec.bottom, .35f)
    val base = if (bottom > 0.dp) cardShadow(shape, spec.shadow) else this
    return base.clip(shape).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val body = when {
            top > 0.dp -> Brush.verticalGradient(listOf(spec.top, fill))
            bottom > 0.dp -> Brush.verticalGradient(listOf(fill, spec.bottom))
            else -> SolidColor(fill)
        }
        val side = 1.dp.toPx()
        val rim = Stroke(side * 2)
        onDrawWithContent {
            drawRect(body)
            drawContent()
            if (top > 0.dp) {
                drawOutline(outline, Brush.verticalGradient(0f to spec.innerLit, .35f to Color.Transparent), style = Stroke(rim.width + 2.4.dp.toPx()))
                drawOutline(outline, Brush.verticalGradient(0f to spec.border, .85f to spec.border, 1f to Color.Transparent), style = rim)
            } else if (bottom > 0.dp) {
                drawOutline(outline, Brush.verticalGradient(.65f to Color.Transparent, 1f to spec.innerBottomShade), style = Stroke(rim.width + 2.4.dp.toPx()))
                drawOutline(outline, Brush.verticalGradient(0f to Color.Transparent, .15f to spec.border, 1f to spec.border), style = rim)
            }
            drawLine(spec.border, Offset(side / 2f, 0f), Offset(side / 2f, size.height), side)
            drawLine(spec.border, Offset(size.width - side / 2f, 0f), Offset(size.width - side / 2f, size.height), side)
        }
    }
}

@Composable
internal fun Modifier.recessedWell(shape: Shape, focused: Boolean? = null): Modifier {
    if (!colors.isCinema) return this
    val c = colors.cinema
    val well = c.well
    val edge by animateColorAsState(if (focused == true) c.focus else well.border,
        if (LocalReducedMotion.current) snap() else tween(160))
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val lip = Brush.verticalGradient(.8f to Color.Transparent, 1f to well.innerLit)
        val rim = Stroke(2.dp.toPx())
        val fill = if (focused != null && !c.dark) SolidColor(Color.White)
            else Brush.verticalGradient(listOf(well.top, well.bottom))
        val shade = Brush.verticalGradient(listOf(well.shadow, Color.Transparent), endY = 4.dp.toPx())
        onDrawBehind {
            drawOutline(outline, lip, style = rim)
            drawOutline(outline, fill)
            drawOutline(outline, shade)
        }
    }.clip(shape).border(.8.dp, edge, shape)
}

@Composable
internal fun JournalTextButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(), content: @Composable RowScope.() -> Unit
) {
    TextButton(onClick, modifier, enabled, shape = textButtonShape, colors = colors, content = content)
}

internal val accentTextShadow = androidx.compose.ui.graphics.Shadow(Color(0x54000000), Offset(0f, 1f), 1f)

@Composable
internal fun JournalButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    secondary: Boolean = false, shape: Shape = ButtonDefaults.shape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    buttonColors: ButtonColors = if (secondary) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
    content: @Composable RowScope.() -> Unit
) {
    if (!colors.isCinema) {
        if (secondary) FilledTonalButton(onClick, modifier, enabled, shape = shape, colors = buttonColors,
            contentPadding = contentPadding, content = content)
        else Button(onClick, modifier, enabled, shape = shape, colors = buttonColors,
            contentPadding = contentPadding, content = content)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val spec = if (secondary || !enabled) colors.cinema.control else colors.cinema.accentControl
    Button(onClick, modifier.tactileSurface(spec, rowShape, pressed), enabled, shape = rowShape,
        interactionSource = interaction, elevation = null, contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = spec.content,
            disabledContainerColor = Color.Transparent, disabledContentColor = colors.muted)) {
        if (secondary || !enabled) content()
        else ProvideTextStyle(LocalTextStyle.current.copy(shadow = accentTextShadow)) { content() }
    }
}

@Composable
internal fun JournalTextField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier, label: @Composable () -> Unit,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE
) {
    if (!colors.isCinema) {
        OutlinedTextField(value, onValueChange, modifier, label = label, keyboardOptions = keyboardOptions,
            singleLine = singleLine, maxLines = maxLines)
        return
    }
    var focused by remember { mutableStateOf(false) }
    BasicTextField(value, onValueChange, modifier.onFocusChanged { focused = it.isFocused }
        .recessedWell(rowShape, focused), keyboardOptions = keyboardOptions, singleLine = singleLine,
        maxLines = maxLines, textStyle = TextStyle(color = colors.ink, fontSize = 16.sp),
        cursorBrush = SolidColor(colors.accent), decorationBox = { input ->
            Column(Modifier.fillMaxWidth().padding(12.dp, 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                ProvideTextStyle(TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    color = if (focused) colors.accent else colors.muted), label)
                input()
            }
        })
}

@Composable
internal fun Modifier.cinemaChromeBar(): Modifier {
    if (!colors.isCinema) return this
    val c = colors.cinema
    val bar = c.chromeBar
    return drawWithCache {
        val fill = Brush.verticalGradient(listOf(bar.top, bar.bottom))
        val depth = 5.dp.toPx()
        val edge = 1.dp.toPx()
        val shadow = Brush.verticalGradient(listOf(bar.shadow, Color.Transparent), size.height, size.height + depth)
        onDrawBehind {
            drawRect(fill)
            drawRect(grain, alpha = .022f)
            drawRect(bar.innerLit, size = Size(size.width, 1f))
            drawRect(bar.border, Offset(0f, size.height - edge), Size(size.width, edge))
            drawRect(shadow, Offset(0f, size.height), Size(size.width, depth))
        }
    }
}

@Composable
internal fun Modifier.cinemaStrip(fill: List<Color>): Modifier {
    val border = colors.cinema.surface.border
    return drawWithCache {
        val brush = Brush.verticalGradient(fill)
        val rule = Size(size.width, 1f)
        onDrawBehind {
            drawRect(brush)
            drawRect(border, Offset(0f, size.height - 1f), rule)
        }
    }
}

@Composable
internal fun EmbossedDivider(
    modifier: Modifier = Modifier, thickness: Dp = 1.dp, color: Color = colors.line, vertical: Boolean = false
) {
    if (!colors.isCinema) {
        if (vertical) VerticalDivider(modifier, thickness, color) else HorizontalDivider(modifier, thickness, color)
        return
    }
    val c = colors.cinema
    val rule = if (vertical) modifier.width(1.6.dp) else modifier.fillMaxWidth().height(1.6.dp)
    Canvas(rule) {
        val half = if (vertical) Size(size.width / 2, size.height) else Size(size.width, size.height / 2)
        drawRect(c.divider, size = half)
        drawRect(c.reflection, Offset(size.width - half.width, size.height - half.height), half)
    }
}

@Composable
internal fun TactileSegmentedControl(
    choices: List<String>, selected: Int, tagPrefix: String, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = segmentThumbShape
    val target by animateFloatAsState(selected.toFloat(),
        if (LocalReducedMotion.current) snap() else tween(180))
    Box(modifier.fillMaxWidth().recessedWell(rowShape).padding(3.dp)) {
        Spacer(Modifier.matchParentSize().wrapContentWidth(Alignment.Start).fillMaxWidth(1f / choices.size)
            .graphicsLayer { translationX = size.width * target }
            .tactileSurface(colors.cinema.control, shape))
        Row(Modifier.selectableGroup()) {
            choices.forEachIndexed { i, label ->
                val active = i == selected
                Box(Modifier.weight(1f).heightIn(min = 38.dp).testTag(tagPrefix + i).clip(shape)
                    .selectable(active, role = Role.Tab) { onSelect(i) }, contentAlignment = Alignment.Center) {
                    Text(label, fontSize = 13.sp, color = if (active) colors.accent else colors.muted,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
internal fun TactileSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = colors.cinema
    val travel by animateFloatAsState(if (checked) 1f else 0f, if (LocalReducedMotion.current) snap() else tween(170))
    Box(modifier.size(54.dp, 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(54.dp, 32.dp).recessedWell(rowShape).padding(2.dp)) {
            Spacer(Modifier.matchParentSize().graphicsLayer { alpha = travel }
                .background(Brush.verticalGradient(listOf(c.accentControl.bottom, c.accentControl.top)), rowShape))
            Spacer(Modifier.offset { IntOffset((22.dp.toPx() * travel).toInt(), 0) }.size(28.dp)
                .tactileSurface(remember { CinemaPalette(false).control }, segmentThumbShape))
        }
    }
}

private fun rigoFaceStops(amber: Boolean, pressed: Boolean, dark: Boolean, blur: Boolean) = when {
    amber && pressed -> listOf(Color(0xffcf4b08), Color(0xffe5650c), Color(0xffef7816))
    amber -> listOf(Color(0xfffc8624), Color(0xffeb6609), Color(0xffc94907))
    blur && dark -> listOf(Color(0xdc5d616b), Color(0xd83f424a), Color(0xe22e3037))
    blur -> listOf(Color(0xd47d8087), Color(0xd25c5f66), Color(0xdc484b52))
    dark -> listOf(Color(0xff5a5e68), Color(0xff3e4149), Color(0xff2e3036))
    else -> listOf(Color(0xff797c83), Color(0xff5a5d64), Color(0xff464950))
}

private fun rigoRimBrush(amber: Boolean, dark: Boolean) = Brush.verticalGradient(
    when {
        amber -> listOf(Color(0x4d7a2904), Color(0x80631f02))
        dark -> listOf(Color(0x4a0b0d11), Color(0x7d0b0d11))
        else -> listOf(Color(0x281e2229), Color(0x47181c22))
    }
)

@Composable
private fun rigoGlassStyle(dark: Boolean) = remember(dark) {
    HazeBlurStyle {
        backgroundColor(if (dark) Color(0xff23252a) else Color(0xff52555c))
        blurRadius(11.dp)
        noiseFactor(.02f)
    }
}

@Composable
internal fun Modifier.rigoDisc(
    amber: Boolean, pressed: Boolean = false, frosted: Boolean = false, elevation: Dp = 8.dp
): Modifier {
    val dark = colors.dark
    val source = if (frosted && !amber) LocalContentBackdrop.current else null
    val blur = source != null && HazeBlurDefaults.isBlurEnabledByDefault()
    val glass = if (blur) Modifier.hazeBlur(HazeInput.Sources(source), rigoGlassStyle(dark)) else Modifier
    val halo = if (pressed) elevation * .45f else elevation
    val dropY = if (pressed) 1.5.dp else elevation * .42f
    val haloColor = when {
        amber -> Color(0x47c84b08)
        dark -> Color(0x59000000)
        else -> Color(0x30000000)
    }
    val contactColor = when {
        amber -> Color(0x386e2403)
        dark -> Color(0x42000000)
        else -> Color(0x20000000)
    }
    return dropShadow(CircleShape, Shadow(halo, haloColor, offset = DpOffset(0.dp, dropY)))
        .dropShadow(CircleShape, Shadow(if (pressed) 1.2.dp else 2.4.dp, contactColor, offset = DpOffset(0.dp, if (pressed) .7.dp else 1.4.dp)))
        .clip(CircleShape)
        .then(glass)
        .drawWithCache {
            val r = size.minDimension / 2f
            val edge = .75.dp.toPx()
            val rim = rigoRimBrush(amber, dark)
            val face = Brush.verticalGradient(rigoFaceStops(amber, pressed, dark, blur))
            // 底部漫反射回光（猎豹浏览器 & Retrogram 圆钮立体感核心）
            val bounce = Brush.radialGradient(
                listOf(if (amber) Color(0x42ffd88a) else Color(if (dark) 0x26ffffff else 0x33ffffff), Color.Transparent),
                center = Offset(size.width / 2f, size.height),
                radius = (r * .95f).coerceAtLeast(1f)
            )
            // 顶部球面柔光（柔和径向，无生硬半圆切线）
            val dome = Brush.radialGradient(
                listOf(if (amber) Color(0x48fff3c4) else Color(if (dark) 0x24ffffff else 0x2effffff), Color.Transparent),
                center = Offset(size.width / 2f, size.height * .16f),
                radius = (r * .82f).coerceAtLeast(1f)
            )
            // 360° 连续内倒角高光环（12 点最亮，顺滑过渡到两侧，6 点微弱回光）
            val chamfer = Brush.verticalGradient(
                0f to Color.White.copy(if (pressed) .22f else if (amber) .58f else .52f),
                .52f to Color.White.copy(if (pressed) .04f else .09f),
                .86f to Color.Transparent,
                1f to Color.White.copy(if (amber) .18f else .14f)
            )
            val chamferStroke = Stroke((edge * 1.05f).coerceAtLeast(1f))
            val chamferR = (r - edge * 1.45f).coerceAtLeast(0f)
            val rimStroke = Stroke(edge)
            val rimR = (r - edge / 2f).coerceAtLeast(0f)
            onDrawBehind {
                drawCircle(face, r)
                drawCircle(bounce, r)
                if (!pressed) drawCircle(dome, r)
                drawCircle(chamfer, chamferR, style = chamferStroke)
                drawCircle(rim, rimR, style = rimStroke)
            }
        }
}

@Composable
internal fun Modifier.amberButton(pressed: Boolean): Modifier {
    return rigoDisc(amber = true, pressed = pressed, frosted = false, elevation = 10.dp)
        .drawWithCache {
            val arm = size.width * .196f
            val weight = size.width * .052f
            val drop = 1.dp.toPx()
            onDrawBehind {
                fun plus(at: Offset, ink: Color) {
                    drawLine(ink, at - Offset(arm, 0f), at + Offset(arm, 0f), weight, StrokeCap.Round)
                    drawLine(ink, at - Offset(0f, arm), at + Offset(0f, arm), weight, StrokeCap.Round)
                }
                plus(center + Offset(0f, drop), Color(0x66702202))
                plus(center, Color.White)
            }
        }
}

@Composable
internal fun Modifier.cinemaKey(active: Boolean, shape: Shape = rowShape, pressed: Boolean = false) =
    tactileSurface(if (active) colors.cinema.accentControl else colors.cinema.control, shape, pressed, 2.dp)

@Composable
internal fun Modifier.cardBackground(shape: Shape) =
    if (colors.isCinema) tactileSurface(colors.cinema.surface, shape, elevation = 3.5.dp) else background(colors.surface, shape)

@Composable
internal fun RigoDiscButton(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier, radial: Boolean = false,
    selected: Boolean = false, diameter: Dp = if (radial) 50.dp else 54.dp, icon: @Composable (Color) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(when {
        reduced -> 1f
        pressed -> .93f
        selected -> 1.18f
        else -> 1f
    }, if (reduced) snap() else tween(if (pressed) 80 else 150))
    val lit = pressed || selected
    Box(modifier.size(diameter)
        .semantics { contentDescription = label }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationY = if (pressed && !reduced) 1.dp.toPx() else 0f
        }
        .rigoDisc(amber = lit, pressed = pressed, frosted = !radial, elevation = if (radial) 7.dp else 9.dp)
        .clickable(interaction, indication = null, role = Role.Button) {
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            onClick()
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { translationY = 1.dp.toPx() }.clearAndSetSemantics { }) {
            icon(if (lit) Color(0x66702202) else Color(0x5c000000))
        }
        icon(Color.White)
    }
}

@Composable
internal fun MechanicalCounterWindow(
    position: Int, total: Int, compact: Boolean, modifier: Modifier = Modifier
) {
    val reduced = LocalReducedMotion.current
    val dark = colors.dark
    val corner = 8.dp
    val shape = RoundedCornerShape(corner)
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val digitSize = (12.5f / fontScale).coerceIn(9.5f, 12.5f).sp
    val digitShadow = remember(density) {
        androidx.compose.ui.graphics.Shadow(Color(0x5c000000), Offset(0f, with(density) { 1.dp.toPx() }), 0f)
    }
    val source = LocalContentBackdrop.current
    val blur = source != null && HazeBlurDefaults.isBlurEnabledByDefault()
    val glass = if (blur) Modifier.hazeBlur(HazeInput.Sources(source), rigoGlassStyle(dark)) else Modifier
    Row(
        modifier
            .dropShadow(shape, Shadow(7.dp, if (dark) Color(0x59000000) else Color(0x30000000), offset = DpOffset(0.dp, 3.dp)))
            .dropShadow(shape, Shadow(2.2.dp, if (dark) Color(0x42000000) else Color(0x20000000), offset = DpOffset(0.dp, 1.3.dp)))
            .clip(shape)
            .then(glass)
            .drawWithCache {
                val edge = .75.dp.toPx()
                val cornerPx = corner.toPx()
                val rim = rigoRimBrush(amber = false, dark = dark)
                val face = Brush.verticalGradient(rigoFaceStops(amber = false, pressed = false, dark = dark, blur = blur))
                val bounce = Brush.radialGradient(
                    listOf(Color(if (dark) 0x26ffffff else 0x33ffffff), Color.Transparent),
                    center = Offset(size.width / 2f, size.height),
                    radius = (size.height * 1.1f).coerceAtLeast(1f)
                )
                val dome = Brush.radialGradient(
                    listOf(Color(if (dark) 0x24ffffff else 0x2effffff), Color.Transparent),
                    center = Offset(size.width / 2f, size.height * .16f),
                    radius = (size.width * .65f).coerceAtLeast(1f)
                )
                val chamfer = Brush.verticalGradient(
                    0f to Color.White.copy(.52f),
                    .52f to Color.White.copy(.09f),
                    .86f to Color.Transparent,
                    1f to Color.White.copy(.14f)
                )
                val chamferInset = edge * 1.45f
                val chamferStroke = Stroke((edge * 1.05f).coerceAtLeast(1f))
                val chamferRadius = CornerRadius((cornerPx - chamferInset).coerceAtLeast(0f))
                val chamferSize = Size((size.width - chamferInset * 2f).coerceAtLeast(0f), (size.height - chamferInset * 2f).coerceAtLeast(0f))
                val rimInset = edge / 2f
                val rimStroke = Stroke(edge)
                val rimRadius = CornerRadius((cornerPx - rimInset).coerceAtLeast(0f))
                val rimSize = Size((size.width - edge).coerceAtLeast(0f), (size.height - edge).coerceAtLeast(0f))
                onDrawBehind {
                    drawRect(face)
                    drawRect(bounce)
                    drawRect(dome)
                    drawRoundRect(chamfer, topLeft = Offset(chamferInset, chamferInset), size = chamferSize, cornerRadius = chamferRadius, style = chamferStroke)
                    drawRoundRect(rim, topLeft = Offset(rimInset, rimInset), size = rimSize, cornerRadius = rimRadius, style = rimStroke)
                }
            }
            .padding(horizontal = 11.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = "第${position}页，共${total}页" },
        verticalAlignment = Alignment.CenterVertically
    ) {
        val mainStyle = TextStyle(fontFamily = mono, fontWeight = FontWeight.Bold, fontSize = digitSize, lineHeight = 15.sp, color = Color.White, shadow = digitShadow)
        val totalStyle = TextStyle(fontFamily = mono, fontWeight = FontWeight.Medium, fontSize = digitSize, lineHeight = 15.sp, color = Color.White.copy(.78f), shadow = digitShadow)
        if (reduced) {
            Text(position.toString(), Modifier.testTag("pageNumber"), style = mainStyle, maxLines = 1)
        } else {
            AnimatedContent(
                targetState = position,
                transitionSpec = {
                    val forward = targetState >= initialState
                    val enter = slideInVertically(tween(210, easing = FastOutSlowInEasing)) { if (forward) it else -it } + fadeIn(tween(150))
                    val exit = slideOutVertically(tween(210, easing = FastOutSlowInEasing)) { if (forward) -it else it } + fadeOut(tween(130))
                    enter togetherWith exit
                },
                label = "机械计片窗"
            ) { value ->
                Text(value.toString(), Modifier.testTag("pageNumber"), style = mainStyle, maxLines = 1)
            }
        }
        Text(if (compact) "/$total" else " / $total", style = totalStyle, maxLines = 1)
    }
}

// 装订环和底纸在票面裁切之外，预留的边距也随整张票一起展开。
internal fun Modifier.binderSheet(shape: Shape, palette: Palette, stub: Dp): Modifier {
    val c = palette.cinema
    val paper = palette.paper
    val base = if (palette.isCinema) c.surface.bottom else palette.surface
    val border = if (palette.isCinema) c.surface.border
        else if (palette.dark) Color(0xff2e2b27) else Color(0xffd2cbc0)
    val ridge = if (palette.isCinema) c.ridge else if (palette.dark) Color(0x1affffff) else Color(0xccffffff)
    val crease = if (palette.isCinema) c.crease else if (palette.dark) Color(0x73000000) else Color(0x2e1c1917)
    val grainAlpha = if (palette.isCinema) .06f else 0f
    return padding(start = 4.dp, end = 5.dp, bottom = 6.dp).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val edge = Stroke(.8.dp.toPx())
        val step = 2.5.dp.toPx()
        val near = lerp(base, border, .24f)
        val far = lerp(base, border, .52f)
        val radius = 4.75.dp.toPx()
        val hole = Offset(13.dp.toPx(), 0f)
        val recess = Brush.radialGradient(.42f to Color.Transparent, .8f to Color.Black.copy(.13f),
            1f to Color.Black.copy(.48f), center = hole.copy(y = 1.dp.toPx()), radius = radius * 1.15f)
        val margin = 28.dp.toPx()
        val usable = (size.height - stub.toPx() - 2 * margin).coerceAtLeast(1f)
        val count = if (stub > 0.dp) 6 else ((usable / 56.dp.toPx()).toInt() + 1).coerceIn(3, 6)
        val spacing = if (count > 1) usable / (count - 1) else 0f
        val arc = Path().apply {
            moveTo((-5.5).dp.toPx(), 2.dp.toPx())
            cubicTo((-6).dp.toPx(), (-5).dp.toPx(), 10.dp.toPx(), (-6).dp.toPx(), hole.x, 0f)
        }
        val metal = if (palette.dark) listOf(Color(0xff7d828c), Color(0xff454952), Color(0xff23252a), Color(0xff5e626c))
            else listOf(Color(0xfff8f9fa), Color(0xffb4b8c0), Color(0xff666b73), Color(0xffd4d7dc))
        val tube = Stroke(4.6.dp.toPx(), cap = StrokeCap.Round)
        val shine = Stroke(.45.dp.toPx(), cap = StrokeCap.Round)
        val hairline = Stroke(.18.dp.toPx(), cap = StrokeCap.Round)
        val contact = Stroke(6.dp.toPx(), cap = StrokeCap.Round)
        val chrome = Brush.verticalGradient(metal, startY = (-5.9).dp.toPx(), endY = 1.5.dp.toPx())
        val reflection = Brush.horizontalGradient(0f to Color.Transparent, .35f to Color.White.copy(.45f),
            .65f to Color.Transparent, 1f to Color.Black.copy(.32f), startX = (-7).dp.toPx(), endX = hole.x)
        onDrawWithContent {
            for (layer in 2 downTo 1) {
                translate(step * layer, step * layer) {
                    drawOutline(outline, if (layer == 1) near else far)
                    drawOutline(outline, border, style = edge)
                }
            }
            drawContent()
            repeat(count) { i ->
                translate(top = margin + i * spacing) {
                    drawCircle(ridge, radius, hole.copy(y = .8.dp.toPx()))
                    drawCircle(paper, radius, hole)
                    if (grainAlpha > 0f) drawCircle(grain, radius, hole, alpha = grainAlpha)
                    drawCircle(recess, radius, hole)
                    translate(top = 2.dp.toPx()) {
                        drawPath(arc, Color.Black.copy(.09f), style = contact)
                        drawPath(arc, crease, style = tube)
                    }
                    drawPath(arc, chrome, style = tube)
                    drawPath(arc, reflection, style = tube)
                    translate(top = .45.dp.toPx()) {
                        drawPath(arc, Color.White.copy(.24f), style = hairline)
                    }
                    translate(top = 1.1.dp.toPx()) {
                        drawPath(arc, Color.Black.copy(.16f), style = hairline)
                    }
                    translate(top = (-1.3).dp.toPx()) {
                        drawPath(arc, Color.White.copy(if (palette.dark) .42f else .84f), style = shine)
                    }
                }
            }
        }
    }
}
