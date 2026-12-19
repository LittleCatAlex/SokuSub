package com.sokusub.app.ui.components

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.sokusub.app.ui.theme.BaColors
import kotlin.math.tan

/**
 * Only the 4 permitted Blue Archive clickable button fills.
 */
enum class BaButtonFill(val color: Color, val borderColor: Color) {
    CYAN(BaColors.Cyan, Color(0xFF4CC4F0)),
    LIGHT_BLUE(BaColors.LightBlue, BaColors.Border),
    WHITE(BaColors.White, BaColors.Border),
    YELLOW(BaColors.Yellow, Color(0xFFE0B41F))
}

/**
 * Subtle geometric dot/grid + two wide diagonal light bands with 1250ms anti-phase breathing (0.20 <-> 0.50).
 * Respects system reduced-motion setting.
 */
@Composable
fun BaGeometricBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val context = LocalContext.current
    val animationsEnabled = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) > 0f
        }.getOrDefault(true)
    }

    val bandAlpha1: Float
    val bandAlpha2: Float
    if (animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "ba_bg")
        bandAlpha1 by transition.animateFloat(
            initialValue = 0.20f,
            targetValue = 0.50f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1250, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "band1"
        )
        bandAlpha2 = 0.70f - bandAlpha1
    } else {
        bandAlpha1 = 0.30f
        bandAlpha2 = 0.30f
    }

    Box(modifier = modifier.background(BaColors.CanvasBg)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Wide diagonal light bands
            val band1 = Path().apply {
                moveTo(w * 0.08f, 0f)
                lineTo(w * 0.36f, 0f)
                lineTo(w * 0.02f, h)
                lineTo(-w * 0.26f, h)
                close()
            }
            drawPath(band1, color = Color.White.copy(alpha = bandAlpha1 * 0.55f))

            val band2 = Path().apply {
                moveTo(w * 0.68f, 0f)
                lineTo(w * 1.05f, 0f)
                lineTo(w * 0.72f, h)
                lineTo(w * 0.35f, h)
                close()
            }
            drawPath(band2, color = BaColors.Cyan.copy(alpha = bandAlpha2 * 0.14f))

            // Subtle faint dot grid
            val step = 34.dp.toPx()
            val dotRadius = 1.1.dp.toPx()
            val dotColor = BaColors.Navy.copy(alpha = 0.06f)
            var y = step / 2
            while (y < h) {
                var x = step / 2
                while (x < w) {
                    drawCircle(dotColor, radius = dotRadius, center = Offset(x, y))
                    x += step
                }
                y += step
            }
        }
        content()
    }
}

/**
 * Blue Archive slanted button: ONLY the background polygon skews; text remains upright.
 * Press feedback follows the verified 167ms scale-to-0.95 keyframe.
 */
@Composable
fun BaSlantedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: BaButtonFill = BaButtonFill.CYAN,
    slantDegrees: Float = 10f,
    enabled: Boolean = true,
    minHeight: Dp = 46.dp
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.95f else 1f,
        animationSpec = tween(durationMillis = 167),
        label = "ba_btn_scale"
    )
    val bgColor = if (enabled) fill.color else Color(0xFFD5DCE3)
    val borderColor = if (enabled) fill.borderColor else Color(0xFFB9C4CF)
    val textColor = if (enabled) BaColors.Navy else BaColors.Muted

    Box(
        modifier = modifier
            .scale(scale)
            .defaultMinSize(minHeight = minHeight)
            .drawBehind {
                val skewPx = (size.height * tan(Math.toRadians(slantDegrees.toDouble()))).toFloat()
                    .coerceAtMost(size.width * 0.22f)
                val path = Path().apply {
                    moveTo(skewPx, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width - skewPx, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                // Subtle drop shadow
                val shadowPath = Path().apply {
                    moveTo(skewPx, 3f)
                    lineTo(size.width, 3f)
                    lineTo(size.width - skewPx, size.height + 3f)
                    lineTo(0f, size.height + 3f)
                    close()
                }
                drawPath(shadowPath, color = BaColors.Navy.copy(alpha = if (enabled) 0.12f else 0.04f))
                drawPath(path, color = bgColor)
                // Glossy top bevel highlight
                if (enabled) {
                    val shine = Path().apply {
                        moveTo(skewPx, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width - skewPx * 0.25f, size.height * 0.28f)
                        lineTo(skewPx * 0.75f, size.height * 0.28f)
                        close()
                    }
                    drawPath(shine, color = Color.White.copy(alpha = 0.25f))
                }
                drawPath(path, color = borderColor, style = Stroke(width = 1.3.dp.toPx()))
            }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Primary hero / summary card with continuous BA cyan slanted left edge and faint corner accent.
 */
@Composable
fun BaSlantedCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = BaColors.White,
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, BaColors.Border)
    ) {
        Box(
            modifier = Modifier.drawBehind {
                // Continuous cyan left bevel edge
                val edgePath = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(14f, 0f)
                    lineTo(6f, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(edgePath, color = BaColors.Cyan)
                // Soft bottom-left light blue triangle accent
                val triPath = Path().apply {
                    moveTo(0f, size.height)
                    lineTo(68f, size.height)
                    lineTo(0f, size.height - 46f)
                    close()
                }
                drawPath(triPath, color = BaColors.LightBlue.copy(alpha = 0.85f))
                // Faint top-right decorative slant band
                val rightDeco = Path().apply {
                    moveTo(size.width - 72f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, 52f)
                    lineTo(size.width - 96f, 0f)
                    close()
                }
                drawPath(rightDeco, color = BaColors.LightBlue.copy(alpha = 0.5f))
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
                content = content
            )
        }
    }
}

/**
 * Flat rounded strip (0 degree) for dense lists: model cards, glossary rows, and settings blocks.
 */
@Composable
fun BaFlatStripCard(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = BaColors.White,
        shadowElevation = 1.dp,
        border = BorderStroke(1.dp, BaColors.Border)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            if (accentColor != null) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(10.dp)
                        .background(accentColor)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                content = content
            )
        }
    }
}

/**
 * Small geometric △ × ＋ ○ decorative accent used sparingly ONCE in the top shell meta slot.
 */
@Composable
fun BaFourSymbolAccent(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = 62.dp, height = 14.dp)) {
        val c = BaColors.SlateIcon.copy(alpha = 0.45f)
        val stroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cy = size.height / 2f
        val r = 4.2.dp.toPx()

        // Triangle
        val x0 = 7.dp.toPx()
        val tri = Path().apply {
            moveTo(x0, cy - r)
            lineTo(x0 + r, cy + r)
            lineTo(x0 - r, cy + r)
            close()
        }
        drawPath(tri, color = c, style = stroke)

        // Cross (×)
        val x1 = 23.dp.toPx()
        drawLine(c, Offset(x1 - r, cy - r), Offset(x1 + r, cy + r), strokeWidth = stroke.width)
        drawLine(c, Offset(x1 + r, cy - r), Offset(x1 - r, cy + r), strokeWidth = stroke.width)

        // Plus (＋)
        val x2 = 39.dp.toPx()
        drawLine(c, Offset(x2 - r, cy), Offset(x2 + r, cy), strokeWidth = stroke.width)
        drawLine(c, Offset(x2, cy - r), Offset(x2, cy + r), strokeWidth = stroke.width)

        // Circle (○)
        val x3 = 55.dp.toPx()
        drawCircle(c, radius = r, center = Offset(x3, cy), style = stroke)
    }
}

/**
 * BA popup dialog: centered title, short yellow underline, frameless navy close X, light-gray body.
 */
@Composable
fun BaPopupDialog(
    title: String,
    onDismiss: () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
    footer: @Composable () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = BaColors.PopupSurface,
            border = BorderStroke(1.2.dp, BaColors.Border),
            shadowElevation = 8.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header band
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BaColors.White)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = title,
                            color = BaColors.Navy,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(3.dp)
                                .background(BaColors.YellowLine)
                        )
                    }
                    Text(
                        text = "✕",
                        color = BaColors.Navy,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .clickable(onClick = onDismiss)
                            .padding(6.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(BaColors.Divider)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    content = body
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BaColors.White)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    footer()
                }
            }
        }
    }
}

@Composable
fun BaSectionTag(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(BaColors.DeepBlue)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = BaColors.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun BaStatusChip(label: String, ok: Boolean, modifier: Modifier = Modifier) {
    val border = if (ok) BaColors.Cyan else BaColors.WarnText.copy(alpha = 0.6f)
    val textColor = if (ok) BaColors.OkText else BaColors.WarnText
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (ok) BaColors.LightBlue else Color(0xFFFFFBEB))
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

enum class SokuTab(val label: String) {
    DASHBOARD("總覽"),
    MODELS("模型"),
    GLOSSARY("術語"),
    SETTINGS("設定")
}

/**
 * Default BA bottom navigation bar: translucent white plate, top cyan hairline,
 * custom original blue-white vector icons, navy labels, yellow active bar.
 */
@Composable
fun BaBottomNavBar(
    selectedTab: SokuTab,
    onSelect: (SokuTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = BaColors.White.copy(alpha = 0.96f),
        shadowElevation = 6.dp
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(BaColors.Cyan)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SokuTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    val pressSource = remember { MutableInteractionSource() }
                    val pressed by pressSource.collectIsPressedAsState()
                    val scale by animateFloatAsState(
                        targetValue = if (pressed) 0.94f else 1f,
                        animationSpec = tween(167),
                        label = "nav_scale"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .scale(scale)
                            .clickable(
                                interactionSource = pressSource,
                                indication = null
                            ) { onSelect(tab) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        BaNavIcon(tab = tab, selected = selected)
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = tab.label,
                            color = if (selected) BaColors.Navy else BaColors.Muted,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(3.dp)
                                .background(if (selected) BaColors.Yellow else Color.Transparent)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BaNavIcon(tab: SokuTab, selected: Boolean) {
    val accent = if (selected) BaColors.Cyan else BaColors.LightBlue
    val strokeColor = if (selected) BaColors.Navy else BaColors.SlateIcon
    Canvas(modifier = Modifier.size(22.dp)) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (tab) {
            SokuTab.DASHBOARD -> {
                // Live subtitle broadcast frame
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(2f, 4f),
                    size = Size(size.width - 4f, size.height - 9f),
                    cornerRadius = CornerRadius(4f, 4f)
                )
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(2f, 4f),
                    size = Size(size.width - 4f, size.height - 9f),
                    cornerRadius = CornerRadius(4f, 4f),
                    style = stroke
                )
                drawLine(strokeColor, Offset(size.width * 0.28f, size.height * 0.56f), Offset(size.width * 0.72f, size.height * 0.56f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(strokeColor, Offset(size.width * 0.35f, size.height * 0.88f), Offset(size.width * 0.65f, size.height * 0.88f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }

            SokuTab.MODELS -> {
                // Download box / package
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(3f, size.height * 0.58f),
                    size = Size(size.width - 6f, size.height * 0.32f),
                    cornerRadius = CornerRadius(3f, 3f)
                )
                drawLine(strokeColor, Offset(size.width / 2f, 3f), Offset(size.width / 2f, size.height * 0.62f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(strokeColor, Offset(size.width * 0.3f, size.height * 0.44f), Offset(size.width / 2f, size.height * 0.64f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(strokeColor, Offset(size.width * 0.7f, size.height * 0.44f), Offset(size.width / 2f, size.height * 0.64f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(3f, size.height * 0.62f),
                    size = Size(size.width - 6f, size.height * 0.28f),
                    cornerRadius = CornerRadius(3f, 3f),
                    style = stroke
                )
            }

            SokuTab.GLOSSARY -> {
                // Glossary tag / card
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(4f, 3f),
                    size = Size(size.width - 8f, size.height - 6f),
                    cornerRadius = CornerRadius(3f, 3f)
                )
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(4f, 3f),
                    size = Size(size.width - 8f, size.height - 6f),
                    cornerRadius = CornerRadius(3f, 3f),
                    style = stroke
                )
                drawLine(strokeColor, Offset(size.width * 0.32f, size.height * 0.36f), Offset(size.width * 0.68f, size.height * 0.36f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(strokeColor, Offset(size.width * 0.32f, size.height * 0.62f), Offset(size.width * 0.58f, size.height * 0.62f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }

            SokuTab.SETTINGS -> {
                // Tuning sliders
                val ys = listOf(0.28f, 0.55f, 0.80f)
                val xs = listOf(0.35f, 0.68f, 0.44f)
                ys.forEachIndexed { idx, yf ->
                    val y = size.height * yf
                    val x = size.width * xs[idx]
                    drawLine(strokeColor, Offset(3f, y), Offset(size.width - 3f, y), strokeWidth = stroke.width * 0.85f, cap = StrokeCap.Round)
                    drawCircle(accent, radius = 3.2.dp.toPx(), center = Offset(x, y))
                    drawCircle(strokeColor, radius = 3.2.dp.toPx(), center = Offset(x, y), style = Stroke(1.4.dp.toPx()))
                }
            }
        }
    }
}
