package com.hexa.launcher.widgets

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import com.hexa.core.model.WidgetConfig
import com.hexa.core.model.WidgetStyle
import com.hexa.launcher.ui.common.Hint
import com.hexa.launcher.ui.hex.Glyph
import com.hexa.launcher.ui.hex.GlyphIcon
import com.hexa.launcher.ui.theme.HexaColors
import kotlin.math.roundToInt

/** Actions of the widget layer, implemented by the home view model. */
interface WidgetActions {
    val widgetHost: WidgetHost
    fun moveWidget(id: String, x: Float, y: Float)
    fun resizeWidget(id: String, w: Float, h: Float)
    fun removeWidget(id: String)
    fun restoreWidget(id: String)
}

/**
 * The widgets placed on the home screen, each on blurred glass. Rectangles are fractions of the
 * screen ([width] x [height] px). In edit mode every widget gets a frame: drag it to move, drag the
 * corner to resize, × to remove.
 */
@Composable
fun WidgetLayer(
    widgets: List<WidgetConfig>,
    style: WidgetStyle,
    backdrop: ImageBitmap?,
    width: Float,
    height: Float,
    editing: Boolean,
    actions: WidgetActions,
) {
    for (w in widgets) {
        key(w.id) {
            val rect = Rect(w.x * width, w.y * height, (w.x + w.w) * width, (w.y + w.h) * height)
            WidgetCard(w, rect, style, backdrop, width, height, editing, actions)
        }
    }
}

@Composable
private fun WidgetCard(
    w: WidgetConfig,
    rect: Rect,
    style: WidgetStyle,
    backdrop: ImageBitmap?,
    screenW: Float,
    screenH: Float,
    editing: Boolean,
    actions: WidgetActions,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val shape = RoundedCornerShape(style.cornerDp.dp)
    val current by rememberUpdatedState(w)
    // Live offset while dragging, so the frame follows the finger without writing the config each frame.
    var drag by remember { mutableStateOf(Offset.Zero) }
    var grow by remember { mutableStateOf(Offset.Zero) }
    val r = Rect(rect.left + drag.x, rect.top + drag.y, rect.right + drag.x + grow.x, rect.bottom + drag.y + grow.y)
    val wDp = with(density) { r.width.toDp() }
    val hDp = with(density) { r.height.toDp() }
    val info = remember(w.appWidgetId) { actions.widgetHost.providerInfo(w.appWidgetId) }

    Box(
        Modifier
            .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
            .size(wDp, hDp)
            .clip(shape),
    ) {
        Glass(style, backdrop, r, screenW, screenH)
        if (info == null) {
            // Restored from a backup (widget ids belong to the device that made them) or uninstalled.
            Box(
                Modifier.fillMaxSize().clickable(enabled = !editing) { actions.restoreWidget(w.id) }.padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    (w.label.ifEmpty { "Widget" }) + "\nToca para voltar a adicionar",
                    color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center,
                )
            }
        } else {
            LaunchedEffect(w.appWidgetId, wDp, hDp) { actions.widgetHost.reportSize(w.appWidgetId, wDp.value, hDp.value) }
            AndroidView(
                factory = { ctx ->
                    val view = actions.widgetHost.view(ctx, w.appWidgetId) ?: FrameLayout(ctx)
                    (view.parent as? ViewGroup)?.removeView(view)
                    view
                },
                modifier = Modifier.fillMaxSize().padding(4.dp),
            )
        }
        if (editing) {
            val dash = remember { PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f) }
            // Drag layer over the widget (takes its touches while editing).
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.12f))
                    .pointerInput(w.id) {
                        detectDragGestures(
                            onDragEnd = {
                                val c = current
                                actions.moveWidget(c.id, c.x + drag.x / screenW, c.y + drag.y / screenH)
                                drag = Offset.Zero
                            },
                            onDragCancel = { drag = Offset.Zero },
                        ) { change, amount ->
                            change.consume()
                            drag += amount
                        }
                    }
                    .semantics { contentDescription = "Arrastar widget ${w.label}" },
            )
            Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(
                    Color.White.copy(alpha = 0.85f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(style.cornerDp.dp.toPx()),
                    style = Stroke(2f * density.density, pathEffect = dash),
                )
            }
            // Remove (top end).
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(HexaColors.Error.copy(alpha = 0.9f))
                    .clickable { actions.removeWidget(w.id) }
                    .semantics { contentDescription = "Remover widget" },
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.CLOSE, Color.White, size = 14.dp) }
            // Resize (bottom end).
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(HexaColors.AccentStrong)
                    .pointerInput(w.id) {
                        detectDragGestures(
                            onDragEnd = {
                                val c = current
                                actions.resizeWidget(c.id, c.w + grow.x / screenW, c.h + grow.y / screenH)
                                grow = Offset.Zero
                            },
                            onDragCancel = { grow = Offset.Zero },
                        ) { change, amount ->
                            change.consume()
                            grow += amount
                        }
                    }
                    .semantics { contentDescription = "Redimensionar widget" },
                contentAlignment = Alignment.Center,
            ) { Text("⤡", color = Color.White, fontSize = 16.sp) }
        }
    }
}

/** Frosted glass: the matching crop of the blurred backdrop, plus a tint and a hairline border. */
@Composable
private fun Glass(style: WidgetStyle, backdrop: ImageBitmap?, r: Rect, screenW: Float, screenH: Float) {
    Canvas(Modifier.fillMaxSize()) {
        if (style.blur && backdrop != null) {
            // The backdrop covers the whole screen (cropped like a "centre crop").
            val bw = backdrop.width.toFloat()
            val bh = backdrop.height.toFloat()
            val scale = maxOf(screenW / bw, screenH / bh)
            val offX = (screenW - bw * scale) / 2f
            val offY = (screenH - bh * scale) / 2f
            val sx = ((r.left - offX) / scale).coerceIn(0f, bw - 1f)
            val sy = ((r.top - offY) / scale).coerceIn(0f, bh - 1f)
            val sw = (r.width / scale).coerceIn(1f, bw - sx)
            val sh = (r.height / scale).coerceIn(1f, bh - sy)
            drawImage(
                backdrop,
                srcOffset = IntOffset(sx.toInt(), sy.toInt()),
                srcSize = IntSize(sw.toInt().coerceAtLeast(1), sh.toInt().coerceAtLeast(1)),
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
            )
        }
        drawRect(Color(0xFF14151F).copy(alpha = if (style.blur && backdrop != null) style.glassOpacity else (style.glassOpacity + 0.35f).coerceAtMost(0.9f)))
        drawRect(Color.White.copy(alpha = 0.06f))
    }
    Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(style.cornerDp.dp)))
}

/** Lists the widgets installed apps offer, with previews. */
@Composable
fun WidgetPickerDialog(host: WidgetHost, onPick: (WidgetOption) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val options by produceState<List<WidgetOption>?>(null) { value = host.options(context) }
    var query by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = HexaColors.Background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Adicionar widget", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Fechar") }
                }
                Hint("O widget fica por cima das colmeias, num espaço livre. No modo de edição arrasta-o e muda-lhe o tamanho.")
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Procurar widgets") }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                val list = options
                if (list == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    return@Column
                }
                val q = query.trim().lowercase()
                val filtered = if (q.isEmpty()) list else list.filter { it.label.lowercase().contains(q) || it.appLabel.lowercase().contains(q) }
                if (filtered.isEmpty()) Hint("Nenhum widget encontrado.")
                LazyColumn(Modifier.fillMaxSize()) {
                    items(filtered, key = { it.info.provider.flattenToString() + it.info.profile.hashCode() }) { opt ->
                        val preview = remember(opt) {
                            host.preview(context, opt.info)?.let { d ->
                                runCatching { d.toBitmap(160, (160f * d.intrinsicHeight.coerceAtLeast(1) / d.intrinsicWidth.coerceAtLeast(1)).toInt().coerceIn(40, 200)).asImageBitmap() }.getOrNull()
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onPick(opt) }.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
                                if (preview != null) Image(preview, contentDescription = null, modifier = Modifier.fillMaxSize().padding(4.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(opt.label, color = Color.White, fontSize = 15.sp)
                                Text(opt.appLabel, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}
