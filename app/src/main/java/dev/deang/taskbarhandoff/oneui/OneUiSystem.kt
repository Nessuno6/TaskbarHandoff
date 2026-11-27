package dev.deang.taskbarhandoff.oneui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.launch

/** Samsung One UI 9 gray scale [DECODED basic_token_gray_*]. */
object OneUiGray {
    val G01 = Color(0xFFFCFCFF); val G05 = Color(0xFFF3F3F5); val G10 = Color(0xFFE9E9EC); val G15 = Color(0xFFE4E4E7)
    val G20 = Color(0xFFCCCCCE); val G30 = Color(0xFFB7B7BB); val G40 = Color(0xFFA3A3A7); val G50 = Color(0xFF848487)
    val G60 = Color(0xFF636368); val G70 = Color(0xFF4D4D52); val G80 = Color(0xFF3A3A3D); val G90 = Color(0xFF252528)
    val G95 = Color(0xFF17171A); val G100 = Color(0xFF010102)
}

@Immutable
data class OneUiColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val onSurfaceTertiary: Color,
    val divider: Color,
    val glass: Color,
    val glassTint: Color,
    val glassRim: Color,
    val pressed: Color,
    val selectedCapsule: Color,
    val accent: Color,
    val positive: Color,
    val negative: Color,
    val warning: Color,
)

val OneUiLightColors = OneUiColors(
    isDark = false,
    background = OneUiGray.G05, surface = OneUiGray.G01, surfaceContainer = OneUiGray.G15, surfaceContainerHigh = OneUiGray.G20,
    onSurface = OneUiGray.G100, onSurfaceVariant = OneUiGray.G60, onSurfaceTertiary = OneUiGray.G50,
    divider = Color(0x14000000), glass = Color(0xCCFCFCFF), glassTint = Color.Transparent, glassRim = Color(0x0D000000),
    pressed = Color(0x1A000000), selectedCapsule = Color(0x21000000),
    accent = Color(0xFF3E91FF), positive = Color(0xFF25B871), negative = Color(0xFFE8453C), warning = Color(0xFFF59E1B),
)

val OneUiDarkColors = OneUiColors(
    isDark = true,
    background = OneUiGray.G100, surface = OneUiGray.G95, surfaceContainer = OneUiGray.G90, surfaceContainerHigh = OneUiGray.G80,
    onSurface = OneUiGray.G01, onSurfaceVariant = OneUiGray.G40, onSurfaceTertiary = OneUiGray.G50,
    divider = Color(0x1AFFFFFF), glass = Color(0xCC3A3A3D), glassTint = Color(0x1AFFFFFF), glassRim = Color(0x1FFFFFFF),
    pressed = Color(0x33FFFFFF), selectedCapsule = Color(0x3DFFFFFF),
    accent = Color(0xFF5FA4FF), positive = Color(0xFF197E70), negative = Color(0xFFFF6B61), warning = Color(0xFFFFB547),
)

object OneUiShapes {
    val Capsule = CircleShape
    val Card = RoundedCornerShape(26.dp)
    val Panel = RoundedCornerShape(28.dp)
    val TileSmall = RoundedCornerShape(16.dp)
    val Thumb = RoundedCornerShape(12.dp)
}

object OneUiDimens {
    val PageMargin = 10.dp
    val ToolbarHeight = 64.dp
    const val HeroFraction = 0.24f // Compact-hero hybrid on tablets/phones
    val BottomNavHeight = 56.dp
    val BottomNavOffset = 8.dp
    val BottomNavPadding = 4.dp
    val BottomNavMaxWidth = 430.dp
    val TopPillHeight = 48.dp
    val TopPillTopOffset = 10.dp
    val TopPillEndMargin = 12.dp
    val EdgeVeilBottom = 117.dp
    val EdgeVeilTopExtra = 35.dp
    val ElevationMd = 4.dp
    val IconSize = 24.dp
    val ListRowSingle = 56.dp
    val ListRowDouble = 68.dp
}

object OneUiEasing {
    val Default: Easing = CubicBezierEasing(0.22f, 0.25f, 0f, 1f)
}

object OneUiDuration {
    const val RecoilPress = 100
    const val RecoilRelease = 350
}

@Immutable
data class OneUiType(
    val hero: TextStyle,
    val heroSubtitle: TextStyle,
    val toolbarTitle: TextStyle,
    val sectionLabel: TextStyle,
    val listPrimary: TextStyle,
    val listSecondary: TextStyle,
    val body: TextStyle,
    val button: TextStyle,
    val chip: TextStyle,
    val caption: TextStyle,
)

private fun ts(size: Int, weight: FontWeight, line: Int) =
    TextStyle(fontFamily = FontFamily.Default, fontSize = size.sp, fontWeight = weight, lineHeight = line.sp)

val OneUiTypography = OneUiType(
    hero = ts(32, FontWeight.Bold, 38),
    heroSubtitle = ts(14, FontWeight.Normal, 20),
    toolbarTitle = ts(20, FontWeight.Bold, 26),
    sectionLabel = ts(13, FontWeight.Medium, 18),
    listPrimary = ts(17, FontWeight.Normal, 22),
    listSecondary = ts(13, FontWeight.Normal, 18),
    body = ts(15, FontWeight.Normal, 22),
    button = ts(15, FontWeight.SemiBold, 20),
    chip = ts(14, FontWeight.Medium, 18),
    caption = ts(12, FontWeight.Normal, 16),
)

val LocalOneUiColors = staticCompositionLocalOf { OneUiLightColors }
val LocalOneUiType = staticCompositionLocalOf { OneUiTypography }

object OneUi {
    val colors: OneUiColors @Composable @ReadOnlyComposable get() = LocalOneUiColors.current
    val type: OneUiType @Composable @ReadOnlyComposable get() = LocalOneUiType.current
}

@Composable
fun OneUiTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (darkTheme) OneUiDarkColors else OneUiLightColors
    val m3 = if (darkTheme) darkColorScheme(
        primary = c.accent, background = c.background, surface = c.surface, surfaceContainer = c.surfaceContainer,
        onBackground = c.onSurface, onSurface = c.onSurface, onSurfaceVariant = c.onSurfaceVariant, outlineVariant = c.divider,
    ) else lightColorScheme(
        primary = c.accent, background = c.background, surface = c.surface, surfaceContainer = c.surfaceContainer,
        onBackground = c.onSurface, onSurface = c.onSurface, onSurfaceVariant = c.onSurfaceVariant, outlineVariant = c.divider,
    )
    CompositionLocalProvider(LocalOneUiColors provides c, LocalOneUiType provides OneUiTypography) {
        MaterialTheme(colorScheme = m3, content = content)
    }
}

enum class RecoilKind(val scale: Float) { Button(0.96f), Card(0.98f), List(0.99f) }

fun Modifier.recoilClickable(
    kind: RecoilKind = RecoilKind.Button,
    shape: Shape,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val scale = remember { Animatable(1f) }
    val overlay = remember { Animatable(0f) }
    val pressedColor = OneUi.colors.pressed
    LaunchedEffect(interaction) {
        interaction.interactions.collect { i ->
            when (i) {
                is PressInteraction.Press -> {
                    launch { scale.animateTo(kind.scale, tween(OneUiDuration.RecoilPress, easing = LinearEasing)) }
                    launch { overlay.animateTo(1f, tween(OneUiDuration.RecoilPress, easing = LinearEasing)) }
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    launch { scale.animateTo(1f, tween(OneUiDuration.RecoilRelease, easing = OneUiEasing.Default)) }
                    launch { overlay.animateTo(0f, tween(OneUiDuration.RecoilRelease, easing = OneUiEasing.Default)) }
                }
            }
        }
    }
    this
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .drawWithContent {
            drawContent()
            if (overlay.value > 0f) {
                val outline = shape.createOutline(size, layoutDirection, this)
                drawOutline(outline, pressedColor.copy(alpha = pressedColor.alpha * overlay.value))
            }
        }
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = role, onClick = onClick)
}

@Composable
fun Modifier.oneUiGlass(hazeState: HazeState, shape: Shape, elevation: Dp = OneUiDimens.ElevationMd): Modifier {
    val c = OneUi.colors
    val style = HazeStyle(
        backgroundColor = c.background,
        tints = listOfNotNull(HazeTint(c.glass), if (c.isDark) HazeTint(c.glassTint) else null),
        blurRadius = 24.dp,
        noiseFactor = 0f,
        fallbackTint = HazeTint(c.surface.copy(alpha = 0.92f)),
    )
    return this
        .shadow(
            elevation = if (c.isDark) 0.dp else elevation, shape = shape, clip = false,
            ambientColor = Color.Black.copy(alpha = 0.06f), spotColor = Color.Black.copy(alpha = 0.10f),
        )
        .clip(shape)
        .hazeEffect(state = hazeState, style = style)
        .border(
            width = 1.dp, shape = shape,
            brush = if (c.isDark) Brush.verticalGradient(listOf(c.glassRim, Color.Transparent))
            else Brush.linearGradient(listOf(c.glassRim, c.glassRim)),
        )
}

@Composable
fun OneUiTopEdgeVeil(hazeState: HazeState, modifier: Modifier = Modifier) {
    val bg = OneUi.colors.background
    Column(
        modifier
            .fillMaxWidth()
            .hazeEffect(state = hazeState) {
                blurRadius = 24.dp
                backgroundColor = bg
                progressive = HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f)
            }
            .background(Brush.verticalGradient(0f to bg.copy(alpha = 0.9f), 0.6f to bg.copy(alpha = 0.55f), 1f to bg.copy(alpha = 0f)))
    ) {
        Box(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        Box(Modifier.height(OneUiDimens.EdgeVeilTopExtra))
    }
}

@Composable
fun OneUiBottomEdgeVeil(hazeState: HazeState, modifier: Modifier = Modifier) {
    val bg = OneUi.colors.background
    Box(
        modifier
            .fillMaxWidth()
            .height(OneUiDimens.EdgeVeilBottom)
            .hazeEffect(state = hazeState) {
                blurRadius = 24.dp
                backgroundColor = bg
                progressive = HazeProgressive.verticalGradient(startIntensity = 0f, endIntensity = 1f)
            }
            .background(Brush.verticalGradient(0f to bg.copy(alpha = 0f), 0.6f to bg.copy(alpha = 0.55f), 1f to bg.copy(alpha = 0.92f)))
    )
}

@Composable
fun OneUiCardGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(OneUiShapes.Card).background(OneUi.colors.surface), content = content)
}

@Composable
fun OneUiSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = OneUi.type.sectionLabel,
        color = OneUi.colors.onSurfaceVariant,
        modifier = modifier.padding(start = 14.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
fun OneUiListRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    value: String? = null,
    leadingIcon: Painter? = null,
    tintLeadingIcon: Boolean = false,
    showDivider: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = OneUi.colors
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = if (summary != null || value != null) OneUiDimens.ListRowDouble else OneUiDimens.ListRowSingle)
                .then(if (onClick != null) Modifier.recoilClickable(RecoilKind.List, RectangleShape, onClick = onClick) else Modifier)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(
                    painter = leadingIcon,
                    contentDescription = null,
                    tint = if (tintLeadingIcon) c.onSurface else Color.Unspecified,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = OneUi.type.listPrimary, color = c.onSurface)
                if (value != null) Text(value, style = OneUi.type.listSecondary, color = c.accent)
                if (summary != null) Text(summary, style = OneUi.type.listSecondary, color = c.onSurfaceVariant)
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
        }
        if (showDivider) {
            HorizontalDivider(
                Modifier.padding(start = if (leadingIcon != null) 62.dp else 18.dp, end = 18.dp),
                thickness = 0.5.dp,
                color = c.divider,
            )
        }
    }
}

@Composable
fun OneUiSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = OneUi.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = OneUiGray.G01,
            checkedTrackColor = c.accent,
            uncheckedThumbColor = OneUiGray.G01,
            uncheckedTrackColor = if (c.isDark) OneUiGray.G70 else OneUiGray.G30,
            uncheckedBorderColor = Color.Transparent,
            checkedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
fun OneUiCapsuleButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = OneUi.colors
    val bg = if (primary) c.accent else c.surfaceContainer
    val fg = if (primary) OneUiGray.G01 else c.onSurface
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(bg)
            .recoilClickable(RecoilKind.Button, CircleShape, enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = OneUi.type.button, color = fg.copy(alpha = if (enabled) 1f else 0.4f))
    }
}

@Composable
fun OneUiChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = OneUi.colors
    Box(
        modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(if (selected) c.selectedCapsule else Color.Transparent)
            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = OneUi.type.chip, color = if (selected) c.onSurface else c.onSurfaceVariant)
    }
}

@Composable
fun OneUiFloatingTabPill(
    tabs: List<String>,
    selectedIndex: Int,
    hazeState: HazeState,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = OneUi.colors
    Row(
        modifier
            .widthIn(max = OneUiDimens.BottomNavMaxWidth)
            .height(OneUiDimens.BottomNavHeight)
            .oneUiGlass(hazeState, CircleShape)
            .padding(OneUiDimens.BottomNavPadding),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                Modifier
                    .height(48.dp)
                    .widthIn(min = 104.dp)
                    .clip(CircleShape)
                    .background(if (selected) c.selectedCapsule else Color.Transparent)
                    .recoilClickable(RecoilKind.Button, CircleShape) { onSelect(idx) }
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = OneUi.type.chip.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (selected) c.onSurface else c.onSurfaceVariant,
                )
            }
        }
    }
}
