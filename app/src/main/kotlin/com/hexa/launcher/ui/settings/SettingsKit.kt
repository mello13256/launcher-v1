package com.hexa.launcher.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexa.core.layout.SQRT3
import com.hexa.launcher.ui.hex.Glyph
import com.hexa.launcher.ui.hex.GlyphIcon
import com.hexa.launcher.ui.hex.HexPaths
import com.hexa.launcher.ui.hex.HexagonShape
import com.hexa.launcher.ui.hex.drawSymbol
import com.hexa.launcher.ui.theme.HexaColors
import com.hexa.launcher.ui.theme.LocalAnim
import kotlin.math.roundToInt

/** A group of settings on a rounded card, with an optional title. */
@Composable
fun SettingsCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.verticalGradient(listOf(HexaColors.SurfaceHigh, HexaColors.Surface)))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (title != null) {
            Text(title, color = HexaColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
        }
        content()
    }
}

/** One tab of the settings. */
data class HexTab(val key: String, val label: String, val glyph: Glyph?, val letter: String)

/**
 * Bottom tab bar of hexagons. The selected hexagon is filled and slightly larger; the row scrolls
 * sideways when the tabs do not fit.
 */
@Composable
fun HexTabBar(tabs: List<HexTab>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val anim = LocalAnim.current
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val index = tabs.indexOfFirst { it.key == selected }
    LaunchedEffect(index) {
        // Keep the selected hexagon visible.
        val target = with(density) { (index * 66).dp.toPx() - 120.dp.toPx() }.roundToInt().coerceAtLeast(0)
        if (anim.enabled) scroll.animateScrollTo(target) else scroll.scrollTo(target)
    }
    Row(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, HexaColors.Background.copy(alpha = 0.96f), HexaColors.Background)))
            .horizontalScroll(scroll)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (tab in tabs) {
            val isSel = tab.key == selected
            val grow by animateFloatAsState(if (isSel) 1.12f else 1f, tween(anim.duration(180)), label = "tab")
            Column(
                Modifier
                    .width(62.dp)
                    .combinedClickable(onClick = { onSelect(tab.key) })
                    .semantics {
                        role = Role.Tab
                        this.selected = isSel
                        contentDescription = tab.label
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .scale(grow)
                        .size(width = 46.dp, height = 52.dp)
                        .clip(HexagonShape(true, 0.18f))
                        .background(if (isSel) HexaColors.AccentStrong else Color.White.copy(alpha = 0.07f))
                        .border(1.dp, if (isSel) HexaColors.Accent else Color.White.copy(alpha = 0.12f), HexagonShape(true, 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (tab.glyph != null) {
                        GlyphIcon(tab.glyph, Color.White, size = 20.dp)
                    } else {
                        Text(tab.letter, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    tab.label,
                    color = if (isSel) Color.White else Color.White.copy(alpha = 0.55f),
                    fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** An item of a honeycomb of hexagons (presets, games). */
class HexCellItem(
    val key: String,
    val title: String,
    val subtitle: String = "",
    val color: Color,
    val glyph: Glyph? = null,
    val onClick: () -> Unit,
    /** A hive symbol (HiveSymbols key), drawn instead of [glyph]. */
    val symbol: String? = null,
    val onLongClick: (() -> Unit)? = null,
)

/**
 * Items laid out as a honeycomb: rows of [perRow] hexagons, every other row shifted by half a
 * hexagon and tucked under the previous one.
 */
@Composable
fun HexHoneycomb(items: List<HexCellItem>, modifier: Modifier = Modifier, perRow: Int = 3) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val gap = 6.dp
        // Width of a hexagon so that perRow + 0.5 fit across.
        val hexW: Dp = (maxWidth - gap * perRow) / (perRow + 0.5f)
        val hexH: Dp = hexW * (2f / SQRT3)
        val rowStep: Dp = hexH * 0.75f + gap * 0.6f
        val rows = (items.size + perRow - 1) / perRow
        val totalH = if (rows == 0) 0.dp else rowStep * (rows - 1) + hexH
        Box(Modifier.fillMaxWidth().height(totalH)) {
            items.forEachIndexed { i, item ->
                val row = i / perRow
                val col = i % perRow
                val x = (hexW + gap) * col + if (row % 2 == 1) (hexW + gap) / 2f else 0.dp
                val y = rowStep * row
                val shape = HexagonShape(true, 0.16f)
                Box(
                    Modifier
                        .offset { with(density) { IntOffset(x.roundToPx(), y.roundToPx()) } }
                        .size(hexW, hexH)
                        .clip(shape)
                        .background(Brush.verticalGradient(listOf(item.color, item.color.copy(alpha = 0.6f))))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), shape)
                        .combinedClickable(onClick = item.onClick, onLongClick = item.onLongClick)
                        .semantics { contentDescription = item.title + if (item.subtitle.isNotEmpty()) ", " + item.subtitle else "" }
                        .padding(horizontal = hexW * 0.14f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (item.symbol != null) {
                            Canvas(Modifier.size(hexW * 0.24f)) {
                                drawSymbol(item.symbol, Offset(size.width / 2f, size.height / 2f), size.width, Color.White)
                            }
                        } else if (item.glyph != null) {
                            GlyphIcon(item.glyph, Color.White, size = hexW * 0.24f)
                        }
                        Text(item.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        if (item.subtitle.isNotEmpty()) {
                            Text(item.subtitle, color = Color.White.copy(alpha = 0.75f), fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

/** Small decorative hexagon outline (tab headers). */
@Composable
fun HexMark(color: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val path = Path()
        HexPaths.hexagon(path, center.x, center.y, this.size.minDimension / 2f, true, 0.2f)
        drawPath(path, color, style = Stroke(2f * density))
    }
}
