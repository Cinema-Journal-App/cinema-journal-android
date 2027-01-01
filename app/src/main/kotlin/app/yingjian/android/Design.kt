package app.yingjian.android

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import com.caverock.androidsvg.SVG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.roundToInt

fun hex(s: String) = Color(s.toColorInt())
val serif = FontFamily.Serif
val mono = FontFamily.Monospace
internal val segmentThumbRadius = 6.dp
internal val segmentThumbShape = RoundedCornerShape(segmentThumbRadius)
internal val rowShape @Composable get() = RoundedCornerShape(colors.controlRadius)
internal val textButtonShape @Composable get() = if (colors.isCinema) rowShape else ButtonDefaults.textShape
internal val iconButtonShape @Composable get() = if (colors.isCinema) rowShape else IconButtonDefaults.standardShape
internal val chipShape @Composable get() = if (colors.isCinema) rowShape else CircleShape
internal fun Palette.cardShape(paperRadius: Dp) =
    RoundedCornerShape(if (isCinema) card else paperRadius)

// 留白也能点，水波纹只在内层胶囊中从中心展开。
@Composable
internal fun Modifier.pillClick(
    inset: PaddingValues = PaddingValues(vertical = 6.dp), keyActive: Boolean? = null, onClick: () -> Unit
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val target = clickable(interactionSource = interaction, indication = null, onClick = onClick).padding(inset)
    if (colors.isCinema && keyActive != null) {
        val pressed by interaction.collectIsPressedAsState()
        return target.cinemaKey(keyActive, pressed = pressed)
    }
    return target.clip(if (colors.isCinema) rowShape else CircleShape).indication(interaction, ripple(bounded = false))
}

// 无底色的文字入口按内容宽度高亮，保留整列热区和字形边缘。
@Composable
internal fun Modifier.labelClick(
    enabled: Boolean = true, onClickLabel: String? = null, onClick: () -> Unit
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState()
    val focused = interaction.collectIsFocusedAsState()
    val tint = colors.ink.copy(alpha = .09f)
    if (colors.isCinema) return clickable(interaction, ripple(), enabled = enabled, onClickLabel = onClickLabel, onClick = onClick)
    return clickable(interaction, indication = null, enabled = enabled, onClickLabel = onClickLabel, onClick = onClick)
        .wrapContentWidth(Alignment.Start).drawBehind {
            if (pressed.value || focused.value) inset(-5.dp.toPx(), -2.dp.toPx()) {
                drawRoundRect(tint, cornerRadius = CornerRadius(10.dp.toPx()))
            }
        }
}

@Composable
internal fun JournalMenuItem(
    text: @Composable () -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier,
    opensSubmenu: Boolean = false, leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    DropdownMenuItem(text, onClick, modifier.clip(if (colors.isCinema) rowShape else RoundedCornerShape(16.dp)).menuOption(onClick, opensSubmenu),
        leadingIcon = leadingIcon, trailingIcon = trailingIcon)
}

@Immutable
class Palette(private val tokens: JSONObject, val dark: Boolean, val style: ThemeStyle = ThemeStyle.Paper) {
    internal fun preview(style: ThemeStyle) = Palette(tokens, dark, style)
    val isCinema = style == ThemeStyle.Cinema
    val cinema = CinemaPalette(dark)
    private fun token(value: String) = Color(0xff000000L or value.drop(1).toLong(16))
    private val colors = tokens.getJSONObject(if (dark) "dark" else "light")
    val paper = if (isCinema) cinema.paper else token(colors.getString("background"))
    val surface = if (isCinema) cinema.surface.top else token(colors.getString("surface"))
    val ink = if (isCinema) cinema.ink else token(colors.getString("ink"))
    val muted = if (isCinema) cinema.muted else token(colors.getString("muted"))
    val accent = if (isCinema) cinema.accent else token(colors.getString("accent"))
    val amber = if (isCinema) cinema.amber else token(tokens.getString("amber"))
    val line = if (isCinema) cinema.divider else token(colors.getString("hairline")).copy(alpha = tokens.getDouble("hairlineOpacity").toFloat())
    val controlRadius = if (isCinema) 8.dp else 12.dp
    val posterRadius = if (isCinema) 0.dp else 10.dp
    val card = if (isCinema) 12.dp else tokens.getJSONObject("radii").getInt("card").dp
    val ticket = if (isCinema) 0.dp else tokens.getJSONObject("radii").getInt("ticket").dp
    val sideTicket = if (isCinema) 0.dp else tokens.getJSONObject("radii").getInt("sideTicket").dp
    val ticketTitle = tokens.getJSONObject("fontSizes").getInt("ticketTitle").sp
    val ticketField = tokens.getJSONObject("fontSizes").getInt("ticketField").sp
    val small = tokens.getJSONObject("fontSizes").getDouble("eyebrow").sp
    val chip = tokens.getJSONObject("fontSizes").getInt("filterChip").sp
    val tracking = tokens.getJSONObject("typography").getJSONObject("eyebrow").getDouble("tracking").sp
}

internal val LocalPalette = staticCompositionLocalOf<Palette> { error("JournalTheme") }
val colors: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

@Composable
fun JournalTheme(dark: Boolean, style: ThemeStyle = ThemeStyle.Paper, content: @Composable () -> Unit) {
    val assets = LocalContext.current.assets
    val tokens = remember { assets.open("tokens.json").bufferedReader().use { JSONObject(it.readText()) } }
    val palette = remember(dark, style) { Palette(tokens, dark, style) }
    val scheme = remember(palette) {
        val base = if (dark) darkColorScheme() else lightColorScheme()
        base.copy(
            primary = palette.accent, onPrimary = if (dark && !palette.isCinema) palette.paper else Color.White,
            primaryContainer = palette.accent, onPrimaryContainer = if (dark && !palette.isCinema) palette.paper else Color.White,
            background = palette.paper, onBackground = palette.ink, surface = palette.surface,
            onSurface = palette.ink, onSurfaceVariant = palette.muted, surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.surface, surfaceContainerHighest = palette.surface,
            outlineVariant = palette.line, outline = palette.muted,
            secondaryContainer = palette.accent.copy(alpha = .16f), onSecondaryContainer = palette.accent
        )
    }
    val logoStore = remember { LogoStore(assets) }
    CompositionLocalProvider(LocalPalette provides palette, LocalLogos provides logoStore, LocalContentColor provides palette.ink) {
        MaterialTheme(colorScheme = scheme) {
            ProvideTextStyle(LocalTextStyle.current.copy(lineHeight = TextUnit.Unspecified), content)
        }
    }
}

@Composable
fun Chevron(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(12.dp)) {
        val stroke = size.width * .16f
        val apex = Offset(size.width * .68f, center.y)
        drawLine(tint, Offset(size.width * .3f, size.height * .1f), apex, stroke, StrokeCap.Round)
        drawLine(tint, apex, Offset(size.width * .3f, size.height * .9f), stroke, StrokeCap.Round)
    }
}

@Composable
fun Modifier.toolbarPill(focused: Boolean = false, fill: Color = colors.surface.copy(alpha = .94f)): Modifier =
    if (colors.isCinema) recessedWell(rowShape, focused)
    else shadow(3.dp, CircleShape, ambientColor = Color.Black.copy(alpha = .18f), spotColor = Color.Black.copy(alpha = .16f))
        .background(fill).border(.8.dp, colors.line, CircleShape)

@Composable
fun EmptyState(title: String, detail: String, icon: String = "action_verified") {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        JournalImage(icon, "", Modifier.padding(bottom = 12.dp).size(58.dp), colors.muted.copy(.8f))
        Text(title, fontWeight = FontWeight.Bold, color = colors.ink, fontSize = 20.sp)
        Text(detail, Modifier.widthIn(max = 270.dp), color = colors.muted, fontSize = 14.sp, lineHeight = 20.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun Eyebrow(text: String, color: Color = colors.muted) {
    Text(text, color = color, fontWeight = FontWeight.SemiBold, fontSize = colors.small, lineHeight = 14.sp,
        letterSpacing = colors.tracking, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Wordmark(compact: Boolean = false) {
    val bar = compact && colors.isCinema
    val fit = if (bar) Modifier.layout { measurable, constraints ->
        val logo = measurable.measure(Constraints())
        val scale = minOf(1f, constraints.maxWidth.toFloat() / logo.width, constraints.maxHeight.toFloat() / logo.height)
        layout((logo.width * scale).roundToInt(), (logo.height * scale).roundToInt()) {
            logo.placeWithLayer(0, 0) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
            }
        }
    } else Modifier
    Row(fit, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (bar) 6.dp else 12.dp)) {
        val lettering = LocalTextStyle.current
        Text("影见", style = lettering, color = if (bar) colors.cinema.chromeBar.content else colors.ink,
            fontWeight = FontWeight.Black, fontSize = if (bar) 22.sp else if (compact) 26.sp else 38.sp,
            letterSpacing = (-1).sp, maxLines = 1)
        Box(Modifier.height(if (compact) 22.dp else 30.dp).width(1.5.dp)
            .background(colors.accent))
        Text("CINEMA\nJOURNAL", fontSize = if (compact) 8.sp else 10.sp, lineHeight = if (compact) 11.sp else 14.sp,
            style = lettering, color = if (bar) colors.cinema.chromeIcon else colors.accent,
            fontWeight = FontWeight.Bold, letterSpacing = if (bar) 1.sp else 3.sp)
    }
}

internal class LogoStore(val assets: AssetManager) {
    val names = listOf("logos", "actions").flatMap { folder ->
        assets.list(folder).orEmpty().map { it.substringBeforeLast('.') to "$folder/$it" }
    }.toMap()
    val cache = android.util.LruCache<String, Bitmap>(49)
    fun decode(name: String): Bitmap? {
        val file = names[name] ?: return null
        cache.get(name)?.let { return it }
        val image = assets.open(file).use { stream ->
            if (file.endsWith(".svg")) {
                val svg = SVG.getFromInputStream(stream)
                val aspect = svg.documentAspectRatio.takeIf { it > 0f } ?: 1f
                val w = minOf(360f, aspect * 120f)
                if (svg.documentViewBox == null && svg.documentWidth > 0 && svg.documentHeight > 0) {
                    svg.setDocumentViewBox(0f, 0f, svg.documentWidth, svg.documentHeight)
                }
                svg.setDocumentWidth("100%")
                svg.setDocumentHeight("100%")
                createBitmap(w.roundToInt(), (w/aspect).roundToInt())
                    .also { svg.renderToCanvas(android.graphics.Canvas(it)) }
            } else BitmapFactory.decodeStream(stream)
        }
        if (image != null) cache.put(name, image)
        return image
    }
}
internal val LocalLogos = staticCompositionLocalOf<LogoStore> { error("JournalTheme") }

@Composable
fun JournalImage(name: String, label: String, modifier: Modifier = Modifier, tint: Color? = null) {
    val store = LocalLogos.current
    val logo = remember(store, name) { store.cache.get(name) } ?: key(store, name) {
        produceState<Bitmap?>(null) {
            value = withContext(Dispatchers.IO) { runCatching { store.decode(name) }.getOrNull() }
        }.value
    }
    if (logo != null) {
        Image(logo.asImageBitmap(), contentDescription = label, modifier = modifier,
            colorFilter = tint?.let { ColorFilter.tint(it) }, contentScale = ContentScale.Fit)
    } else if (label.isEmpty()) {
        Spacer(modifier)
    } else {
        Text(label, fontSize = 11.sp, maxLines = 1, color = tint ?: colors.ink, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Badge(
    label: String, logo: String? = null, tint: Color = colors.muted, onBlack: Boolean = false, suffix: String = ""
) {
    if (label.isBlank() && logo == null) return
    val color = if (onBlack) Color.White else if (colors.dark) {
        lerp(tint, Color.White, .5f)
    } else lerp(tint, Color.Black, .19f)
    val field = if (colors.isCinema) Modifier.tactileSurface(
        if (onBlack) colors.cinema.stage else colors.cinema.control, chipShape, elevation = 1.dp)
        else if (onBlack) Modifier.border(.8.dp, Color.White.copy(alpha = .42f), CircleShape)
        else Modifier.background(tint.copy(alpha = .13f), CircleShape)
    Row(Modifier.heightIn(min = 20.dp).then(field)
        .padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (logo != null) {
            JournalImage(logo, label, Modifier.height(10.dp).widthIn(max = 90.dp), color)
            if (suffix.isNotBlank()) Text(suffix, Modifier.padding(start = 4.dp), color = color, fontSize = 11.sp,
                lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text(label, fontSize = 11.sp, lineHeight = 14.sp, color = color, letterSpacing = 0.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun CompactTags(film: Film, onBlack: Boolean = false) {
    val p = film.print
    val label = when {
        p.merged -> film.record.special.orEmpty()
        p.primaryLogo == null && p.extra != null -> listOfNotNull(p.dimension, p.extra).joinToString(" ")
        else -> p.dimension.orEmpty()
    }
    val suffix = if (p.merged) p.variant else p.extra
    val caption = if (p.primaryLogo == "format-cinity-led") "" else suffix.orEmpty()
    val tint = if (!onBlack) p.listTint else if (p.merged) p.hallColor else p.filmColor
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), maxLines = 1) {
        if (p.primaryLogo != null || label.isNotEmpty()) {
            if (p.primaryLogo == null && label == p.dimension) {
                Badge(label, onBlack = onBlack)
            } else {
                Badge(label.ifBlank { film.record.format }, p.primaryLogo, hex(tint), onBlack,
                    suffix = if (onBlack) caption else "")
            }
        }
        if (p.dimension != null && (p.primaryLogo != null || p.merged)) {
            Badge(p.dimension, onBlack = onBlack)
        }
        if (!p.merged && !film.record.special.isNullOrBlank()) {
            Badge(film.record.special, p.hallLogo, hex(p.hallColor), onBlack, if (onBlack) p.variant.orEmpty() else "")
        }
        p.summarySounds.forEach { Badge(film.record.format, it, hex(p.filmColor), onBlack) }
    }
}
