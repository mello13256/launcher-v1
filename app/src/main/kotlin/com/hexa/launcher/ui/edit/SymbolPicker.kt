package com.hexa.launcher.ui.edit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hexa.launcher.ui.hex.HexagonShape
import com.hexa.launcher.ui.hex.HiveSymbols
import com.hexa.launcher.ui.hex.drawSymbol
import com.hexa.launcher.ui.theme.HexaColors

/** The built-in symbols as small hexagons; the chosen one is highlighted. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SymbolPicker(selected: String?, color: Long, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (s in HiveSymbols.all) {
            val isSel = s.key == selected
            val shape = HexagonShape(true, 0.16f)
            Box(
                Modifier
                    .size(width = 44.dp, height = 50.dp)
                    .clip(shape)
                    .background(if (isSel) Color(color) else Color.White.copy(alpha = 0.08f))
                    .border(if (isSel) 2.dp else 1.dp, if (isSel) Color.White else Color.White.copy(alpha = 0.14f), shape)
                    .clickable { onPick(s.key) }
                    .semantics {
                        contentDescription = s.label
                        role = Role.RadioButton
                        this.selected = isSel
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(24.dp)) {
                    drawSymbol(s.key, Offset(size.width / 2f, size.height / 2f), size.width, if (isSel) Color.White else HexaColors.Accent)
                }
            }
        }
    }
}
