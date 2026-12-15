package com.hexa.launcher.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexa.launcher.ui.hex.Glyph
import com.hexa.launcher.ui.hex.GlyphIcon
import com.hexa.launcher.ui.theme.HexaColors

/** One button of the edit bars: icon over a short label. */
@Composable
private fun BarButton(label: String, glyph: Glyph?, onClick: () -> Unit, strong: Boolean = false, danger: Boolean = false) {
    Row(
        Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                when {
                    strong -> Color.White
                    danger -> HexaColors.Error.copy(alpha = 0.85f)
                    else -> Color.White.copy(alpha = 0.14f)
                },
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (strong) HexaColors.AccentStrong else Color.White
        if (glyph != null) {
            GlyphIcon(glyph, fg, size = 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = fg, fontSize = 13.sp, fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

/**
 * Edit mode tools. The first bar adds hives and widgets and opens the other editors; while hives
 * are selected a second bar applies changes to all of them at once.
 */
@Composable
fun EditBars(vm: HomeViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (vm.multiSelect) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xF0202233))
                    .border(1.dp, Color(0xFFFFD54F).copy(alpha = 0.7f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text(
                    when (val n = vm.selected.size) {
                        0 -> "Toca nas colmeias para as selecionar"
                        1 -> "1 colmeia selecionada · arrasta-a para a mover"
                        else -> "$n colmeias selecionadas · arrasta uma para mover o grupo"
                    },
                    color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BarButton("Todas", null, vm::selectAll)
                    BarButton("Mudar em massa", Glyph.EDIT, { if (vm.selected.isNotEmpty()) vm.showBulkEditor = true })
                    BarButton("Juntar", Glyph.PLUS, vm::joinSelected)
                    BarButton("Agrupar", null, vm::groupSelected)
                    if (vm.selected.any { id -> vm.config.value.hiveOrNull(id)?.group != null }) BarButton("Desagrupar", null, vm::ungroupSelected)
                    BarButton("Apagar", Glyph.CLOSE, { if (vm.selected.isNotEmpty()) vm.confirmDelete = true }, danger = true)
                    BarButton("Terminar seleção", null, vm::clearSelection)
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(HexaColors.AccentStrong.copy(alpha = 0.95f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!vm.multiSelect) BarButton("Selecionar", Glyph.EDIT, { vm.startMultiSelect() })
            BarButton("Colmeia", Glyph.PLUS, vm::addHive)
            BarButton("Widget", Glyph.PLUS, vm::openWidgetPicker)
            BarButton("Combinações", null, vm::openComboList)
            BarButton("Definições", Glyph.GEAR, { vm.host?.openSettings() })
            BarButton("Concluir", null, vm::exitEdit, strong = true)
        }
    }
}

/** Shown while the home screen waits for the tap pattern. */
@Composable
fun LockBanner(vm: HomeViewModel, modifier: Modifier = Modifier) {
    val length = vm.graph.security.value.length
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xE6141520))
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Hexa bloqueado", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                vm.lockMessage ?: "Toca nas colmeias pela ordem do teu padrão",
                color = if (vm.lockMessage != null) HexaColors.Warning else Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp, textAlign = TextAlign.Center,
            )
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(length.coerceIn(0, 12)) { i ->
                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (i < vm.lockTaps) HexaColors.Accent else Color.White.copy(alpha = 0.25f)))
                }
            }
        }
    }
}

/** Title, status, best score and controls of the game being played on the hives. */
@Composable
fun GameBar(game: GameSession, onRestart: () -> Unit, onGames: () -> Unit, onExit: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xEB141520))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(game.kind.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(game.status, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                if (game.best > 0) Text("Recorde: " + GameSession.formatScore(game.kind, game.best), color = HexaColors.Accent, fontSize = 11.sp)
            }
            if (!game.finished) {
                BarButton("Recomeçar", null, onRestart)
                Spacer(Modifier.width(6.dp))
                BarButton("Sair", Glyph.CLOSE, onExit)
            }
        }
        // At the end: play again, pick another game, or leave.
        if (game.finished) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                BarButton("Tentar de novo", null, onRestart, strong = true)
                BarButton("Jogos", Glyph.PLAY, onGames)
                BarButton("Sair", Glyph.CLOSE, onExit)
            }
        }
    }
}
