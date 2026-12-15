package com.hexa.launcher.ui.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexa.core.model.DefaultConfig
import com.hexa.core.model.HiveVisual
import com.hexa.launcher.ui.common.ChoiceChips
import com.hexa.launcher.ui.common.EditorModel
import com.hexa.launcher.ui.common.Hint
import com.hexa.launcher.ui.common.LabeledSlider
import com.hexa.launcher.ui.common.SectionTitle
import com.hexa.launcher.ui.common.SwitchRow
import com.hexa.launcher.ui.theme.HexaColors

/**
 * Same change for every selected hive. Sliders start from the first selected hive's value and set
 * that value on all of them; the composition updates live behind the sheet.
 */
@Composable
fun BulkEditorSheet(editor: EditorModel, ids: Set<Int>, onDismiss: () -> Unit) {
    val config by editor.config.collectAsState()
    val hives = config.hives.filter { it.id in ids }
    val first = hives.firstOrNull() ?: return
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    fun set(t: (com.hexa.core.model.HiveConfig) -> com.hexa.core.model.HiveConfig) = editor.updateHives(ids, t)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = HexaColors.Surface, scrimColor = Color.Black.copy(alpha = 0.15f)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
            Text("${hives.size} colmeias", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Hint("As alterações aplicam-se a todas as colmeias selecionadas.")
            SectionTitle("Cor")
            ColorPicker(first.color) { c -> set { it.copy(color = c) } }
            OutlinedButton(onClick = {
                // A different colour of the palette for each hive.
                val order = hives.map { it.id }
                editor.updateHives(ids) { h -> h.copy(color = DefaultConfig.PALETTE[order.indexOf(h.id).coerceAtLeast(0) % DefaultConfig.PALETTE.size]) }
            }) { Text("Cores variadas") }
            LabeledSlider("Opacidade", first.opacity, 0f..1f, "${(first.opacity * 100).toInt()}%", { v -> set { it.copy(opacity = v) } })
            SectionTitle("Tamanho")
            LabeledSlider("Tamanho das colmeias", first.sizeScale, 0.5f..1.8f, "${(first.sizeScale * 100).toInt()}%", { v -> editor.resizeHives(ids, v) })
            LabeledSlider("Tamanho dos ícones", first.iconScale, 0.3f..0.9f, "${(first.iconScale * 100).toInt()}%", { v -> set { it.copy(iconScale = v) } })
            SectionTitle("Estilo")
            ChoiceChips(
                listOf(HiveVisual.ICON to "Ícone", HiveVisual.IMAGE_WITH_ICON to "Imagem + ícone", HiveVisual.IMAGE to "Só imagem", HiveVisual.COLOR to "Só cor", HiveVisual.SYMBOL to "Símbolo"),
                first.visual,
                { v -> set { it.copy(visual = v, symbol = if (v == HiveVisual.SYMBOL) it.symbol ?: "star" else it.symbol) } },
            )
            if (first.visual == HiveVisual.SYMBOL) {
                SymbolPicker(first.symbol, first.color, { key -> set { it.copy(symbol = key, visual = HiveVisual.SYMBOL) } })
            }
            SectionTitle("Contorno")
            LabeledSlider("Espessura", first.outlineWidth, 0f..6f, if (first.outlineWidth < 0.25f) "Sem contorno" else "%.1f dp".format(first.outlineWidth), { v ->
                set { it.copy(outlineWidth = if (v < 0.25f) 0f else v) }
            })
            if (first.outlineWidth > 0f) ColorPicker(first.outlineColor) { c -> set { it.copy(outlineColor = c) } }
            SwitchRow("Mostrar nomes", first.showLabel, { v -> set { it.copy(showLabel = v) } })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = {
                    set { it.copy(opacity = 0.82f, iconScale = 0.56f, outlineWidth = 0f) }
                    editor.resizeHives(ids, 1f)
                }) { Text("Repor aspeto") }
            }
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }
}
