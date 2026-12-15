package com.hexa.launcher.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexa.core.games.GameKind
import com.hexa.core.model.DefaultConfig
import com.hexa.core.model.LauncherConfig
import com.hexa.core.persist.ConfigCodec
import com.hexa.core.presets.Preset
import com.hexa.core.presets.PresetList
import com.hexa.core.security.PatternLock
import com.hexa.launcher.BuildConfig
import com.hexa.launcher.HomeRequest
import com.hexa.launcher.ui.common.EditorModel
import com.hexa.launcher.ui.common.Hint
import com.hexa.launcher.ui.common.LabeledSlider
import com.hexa.launcher.ui.common.SwitchRow
import com.hexa.launcher.ui.edit.MiniHoneycomb
import com.hexa.launcher.ui.hex.Glyph
import com.hexa.launcher.ui.home.GameSession
import com.hexa.launcher.ui.theme.HexaColors
import com.hexa.launcher.update.UpdateState
import kotlinx.coroutines.launch

// ---- widgets ------------------------------------------------------------------------------------

@Composable
fun WidgetsTab(editor: EditorModel, config: LauncherConfig, update: ((LauncherConfig) -> LauncherConfig) -> Unit, activity: SettingsActivity) {
    val st = config.widgetStyle
    fun set(t: (com.hexa.core.model.WidgetStyle) -> com.hexa.core.model.WidgetStyle) = update { it.copy(widgetStyle = t(it.widgetStyle)) }
    SettingsCard("Widgets no ecrã inicial") {
        Hint("Os widgets ficam por cima das colmeias, nos espaços em branco. No modo de edição arrasta-os, muda-lhes o tamanho no canto ou remove-os no ×.")
        Button(onClick = { activity.goHome(HomeRequest.AddWidget) }) { Text("Adicionar widget") }
        if (config.widgets.isEmpty()) Hint("Ainda não há widgets.")
        for (w in config.widgets) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(w.label.ifEmpty { "Widget" }, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    editor.graph.widgets.delete(w.appWidgetId)
                    update { c -> c.copy(widgets = c.widgets.filter { it.id != w.id }) }
                }) { Text("Remover", color = HexaColors.Error) }
            }
        }
    }
    SettingsCard("Vidro desfocado") {
        SwitchRow("Desfocar o fundo dos widgets", st.blur, { v -> set { it.copy(blur = v) } })
        if (st.blur) LabeledSlider("Intensidade do desfoque", st.blurRadiusDp, 4f..40f, "${st.blurRadiusDp.toInt()}", { v -> set { it.copy(blurRadiusDp = v) } })
        LabeledSlider("Escurecimento do vidro", st.glassOpacity, 0f..1f, "${(st.glassOpacity * 100).toInt()}%", { v -> set { it.copy(glassOpacity = v) } })
        LabeledSlider("Cantos arredondados", st.cornerDp, 0f..40f, "${st.cornerDp.toInt()} dp", { v -> set { it.copy(cornerDp = v) } })
        Hint(
            "Com imagem de fundo do Hexa o desfoque é real. Com o papel de parede do sistema, o Android (13 ou mais recente) " +
                "não deixa os launchers lê-lo: nesse caso o widget fica sobre vidro escurecido.",
        )
    }
    SettingsCard { MusicSection(editor, config, update) }
}

// ---- security -----------------------------------------------------------------------------------

@Composable
fun SecurityTab(editor: EditorModel, activity: SettingsActivity) {
    val security by editor.graph.security.state.collectAsState()
    var setup by remember { mutableStateOf(false) }
    var verifyFor by remember { mutableStateOf<String?>(null) }
    SettingsCard("Bloqueio por padrão") {
        Text(
            if (security.enabled) "Ativo · ${security.length} toques" else "Desativado",
            color = if (security.enabled) HexaColors.Accent else Color.White.copy(alpha = 0.7f),
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
        )
        Hint(
            "Uma segunda etapa depois de desbloquear o telemóvel: uma sequência de toques nas tuas colmeias. Podes tocar várias " +
                "vezes na mesma colmeia; um toque duplo conta como dois toques nessa colmeia. Opcional e desativado por omissão.",
        )
        if (!security.enabled) {
            Button(onClick = { setup = true }) { Text("Definir padrão") }
        } else {
            SwitchRow("Bloquear sempre que o ecrã se desliga", security.lockOnScreenOff, { v -> editor.graph.security.update { it.copy(lockOnScreenOff = v) } })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    editor.graph.lockNow()
                    activity.goHome(null)
                }) { Text("Bloquear agora") }
                OutlinedButton(onClick = { verifyFor = "change" }) { Text("Alterar") }
                OutlinedButton(onClick = { verifyFor = "off" }) { Text("Desativar", color = HexaColors.Error) }
            }
            Hint("Com o bloqueio ativo não é possível apagar colmeias, importar configurações nem aplicar predefinições (o padrão podia deixar de existir).")
        }
        Hint(
            "Se esqueceres o padrão: Definições do Android → Aplicações → Hexa → Armazenamento → Limpar dados. " +
                "Perdes a configuração, por isso exporta uma cópia de segurança antes de ativar.",
        )
    }
    if (setup) {
        PatternSetupDialog(editor, onDone = { seq ->
            editor.graph.security.set(PatternLock.create(seq).copy(lockOnScreenOff = security.lockOnScreenOff))
            editor.graph.unlock()
            setup = false
            Toast.makeText(activity, "Padrão guardado", Toast.LENGTH_SHORT).show()
        }, onDismiss = { setup = false })
    }
    verifyFor?.let { purpose ->
        PatternVerifyDialog(editor, onOk = {
            verifyFor = null
            if (purpose == "off") {
                editor.graph.security.set(com.hexa.core.security.SecurityConfig())
                editor.graph.unlock()
                Toast.makeText(activity, "Bloqueio desativado", Toast.LENGTH_SHORT).show()
            } else {
                setup = true
            }
        }, onDismiss = { verifyFor = null })
    }
}

@Composable
private fun PatternSetupDialog(editor: EditorModel, onDone: (List<Int>) -> Unit, onDismiss: () -> Unit) {
    val config by editor.config.collectAsState()
    var first by remember { mutableStateOf<List<Int>?>(null) }
    var taps by remember { mutableStateOf(emptyList<Int>()) }
    var error by remember { mutableStateOf<String?>(null) }
    val confirming = first != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (confirming) "Repete o padrão" else "Novo padrão") },
        text = {
            Column {
                Text(
                    if (confirming) "Toca outra vez nas mesmas colmeias, pela mesma ordem." else "Toca nas colmeias pela ordem que quiseres (${PatternLock.MIN_LENGTH} a ${PatternLock.MAX_LENGTH} toques).",
                    color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp,
                )
                Text("${taps.size} toque" + if (taps.size == 1) "" else "s", color = HexaColors.Accent, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp))
                MiniHoneycomb(editor, config, taps, onTap = { id ->
                    if (taps.size < PatternLock.MAX_LENGTH) taps = taps + id
                    error = null
                }, modifier = Modifier.fillMaxWidth().height(280.dp))
                error?.let { Text(it, color = HexaColors.Error, fontSize = 13.sp) }
                TextButton(onClick = { taps = emptyList() }) { Text("Recomeçar") }
            }
        },
        confirmButton = {
            TextButton(enabled = taps.size >= PatternLock.MIN_LENGTH, onClick = {
                val f = first
                if (f == null) {
                    first = taps
                    taps = emptyList()
                } else if (f == taps) {
                    onDone(taps)
                } else {
                    error = "Não coincide: começa de novo"
                    first = null
                    taps = emptyList()
                }
            }) { Text(if (confirming) "Guardar" else "Seguinte") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun PatternVerifyDialog(editor: EditorModel, onOk: () -> Unit, onDismiss: () -> Unit) {
    val config by editor.config.collectAsState()
    val security = editor.graph.security.value
    var taps by remember { mutableStateOf(emptyList<Int>()) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Padrão atual") },
        text = {
            Column {
                Text("Introduz o padrão atual para continuar.", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                // No highlight: the pattern is not shown while it is typed.
                MiniHoneycomb(editor, config, emptyList(), onTap = { id ->
                    val next = taps + id
                    if (next.size >= security.length) {
                        if (PatternLock.matches(security, next)) onOk() else error = true
                        taps = emptyList()
                    } else {
                        taps = next
                        error = false
                    }
                }, modifier = Modifier.fillMaxWidth().height(280.dp))
                Text(if (error) "Padrão errado" else "${taps.size} / ${security.length}", color = if (error) HexaColors.Error else HexaColors.Accent, fontSize = 13.sp)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

// ---- games --------------------------------------------------------------------------------------

@Composable
fun GamesTab(activity: SettingsActivity) {
    val prefs = remember { activity.getSharedPreferences("hexa_games", android.content.Context.MODE_PRIVATE) }
    SettingsCard("Jogos nas tuas colmeias") {
        Hint("Escolhe um jogo: o Hexa volta ao ecrã inicial e o jogo acontece nas tuas próprias colmeias. No fim podes jogar de novo, voltar aqui ou sair.")
    }
    HexHoneycomb(
        GameKind.entries.mapIndexed { i, kind ->
            val best = prefs.getInt(GameSession.bestKey(kind), 0)
            HexCellItem(
                key = kind.name,
                title = kind.title,
                subtitle = if (best > 0) "Recorde: " + GameSession.formatScore(kind, best) else "Jogar",
                color = Color(GAME_COLORS[i % GAME_COLORS.size]),
                symbol = GAME_SYMBOLS[kind],
                onClick = { activity.goHome(HomeRequest.Play(kind)) },
            )
        },
        perRow = 3,
        modifier = Modifier.padding(vertical = 8.dp),
    )
    SettingsCard("Como se joga") {
        for (kind in GameKind.entries) {
            Text(kind.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            Hint(kind.description + if (kind.needsNeighbours) " Usa as colmeias que se tocam." else "")
        }
    }
}

private val GAME_COLORS = listOf(0xFF7C4DFF, 0xFF00B8D4, 0xFFFF6E40, 0xFF3D5AFE, 0xFFFFAB00, 0xFFD500F9, 0xFF00C853, 0xFFFF4081, 0xFF2962FF, 0xFF00BFA5, 0xFFDD2C00, 0xFF6200EA, 0xFFC51162)

private val GAME_SYMBOLS = mapOf(
    GameKind.MEMORY to "lightbulb",
    GameKind.SEQUENCE to "music_note",
    GameKind.HUNT to "bolt",
    GameKind.ORDER to "rocket_launch",
    GameKind.WASPS to "park",
    GameKind.ODD to "palette",
    GameKind.LIGHTS to "flashlight_on",
    GameKind.REACTION to "alarm",
    GameKind.TEN to "calculate",
    GameKind.REVERSE to "navigation",
    GameKind.FLOOD to "brush",
    GameKind.MATH to "school",
    GameKind.PATTERN to "star",
)

// ---- support --------------------------------------------------------------------------------------

/** Pix key of the author (a Brazilian bank account). */
internal const val PIX_KEY = "josefino13256@gmail.com"

@Composable
fun SupportTab(activity: SettingsActivity) {
    fun copy() {
        val cm = activity.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Chave Pix", PIX_KEY))
        Toast.makeText(activity, "Chave Pix copiada", Toast.LENGTH_SHORT).show()
    }
    SettingsCard("Apoie o Hexa") {
        Hint(
            "O Hexa é gratuito, sem anúncios e sem recolha de dados. Se gostas dele e quiseres apoiar o " +
                "desenvolvimento, podes contribuir com qualquer valor por Pix. Obrigado!",
        )
    }
    HexHoneycomb(
        listOf(
            HexCellItem(
                key = "pix",
                title = "Pix",
                subtitle = "Toca para copiar a chave",
                color = Color(0xFF00BFA5),
                symbol = "favorite",
                onClick = ::copy,
            ),
        ),
        perRow = 1,
        modifier = Modifier.padding(vertical = 8.dp),
    )
    SettingsCard("Pix (Brasil)") {
        Text("Chave Pix (e-mail)", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
        Text(PIX_KEY, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 4.dp))
        Button(onClick = ::copy, modifier = Modifier.padding(vertical = 6.dp)) { Text("Copiar chave Pix") }
        Hint(
            "Atenção: é uma conta brasileira. O Pix é o sistema de pagamentos instantâneos do Banco Central do " +
                "Brasil e só funciona a partir de um banco ou app de pagamentos do Brasil, em reais (R\$). " +
                "Fora do Brasil não é possível usar esta chave.",
        )
        Hint("Como fazer: na app do teu banco, abre Pix → Pagar com chave (ou Transferir), cola a chave e escolhe o valor.")
        Text("Miguel Ososki Barbosa", color = HexaColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
    }
}

// ---- presets ------------------------------------------------------------------------------------

@Composable
fun PresetsTab(editor: EditorModel, activity: SettingsActivity) {
    val presets by editor.graph.presets.state.collectAsState()
    var naming by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Preset?>(null) }
    var renaming by remember { mutableStateOf<Preset?>(null) }
    SettingsCard("Predefinições") {
        Hint(
            "Guarda o aspeto atual (colmeias, posições, cores, combinações e definições) e volta a ele quando quiseres. " +
                "Toca numa predefinição para a aplicar; mantém o dedo para mudar o nome ou apagar.",
        )
    }
    val items = buildList {
        add(HexCellItem("new", "Guardar atual", "${presets.presets.size}/${PresetList.MAX}", Color(0xFF2B2F45), Glyph.PLUS, onClick = {
            if (presets.presets.size >= PresetList.MAX) Toast.makeText(activity, "Máximo de ${PresetList.MAX} predefinições", Toast.LENGTH_SHORT).show() else naming = true
        }))
        for (p in presets.presets) {
            add(HexCellItem(p.id, p.name, "${p.config.hives.size} colmeias", Color(p.color), null, onClick = { open = p }, onLongClick = { renaming = p }))
        }
    }
    HexHoneycomb(items, perRow = 3, modifier = Modifier.padding(vertical = 8.dp))

    if (naming) {
        NameDialog("Guardar predefinição", "Predefinição ${presets.presets.size + 1}", onDone = { name ->
            naming = false
            val color = DefaultConfig.PALETTE[presets.presets.size % DefaultConfig.PALETTE.size]
            // Widget ids belong to this device and change; presets keep everything else.
            val snapshot = editor.config.value.copy(widgets = emptyList())
            editor.graph.presets.update { it.add(Preset("p" + System.currentTimeMillis().toString(36), name, System.currentTimeMillis(), color, snapshot)) }
        }, onDismiss = { naming = false })
    }
    renaming?.let { p ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(p.name) },
            text = {
                var name by remember { mutableStateOf(p.name) }
                Column {
                    OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, singleLine = true, label = { Text("Nome") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = {
                            editor.graph.presets.update { it.rename(p.id, name.trim().ifEmpty { p.name }) }
                            renaming = null
                        }) { Text("Mudar nome") }
                        OutlinedButton(onClick = {
                            editor.graph.presets.update { it.remove(p.id) }
                            renaming = null
                        }) { Text("Apagar", color = HexaColors.Error) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { renaming = null }) { Text("Fechar") } },
        )
    }
    open?.let { p ->
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text("Aplicar “${p.name}”?") },
            text = { Text("As colmeias, posições, combinações e definições atuais são substituídas. Os widgets mantêm-se. Guarda primeiro o aspeto atual se o quiseres manter.") },
            confirmButton = {
                TextButton(onClick = {
                    open = null
                    if (editor.graph.security.value.enabled) {
                        Toast.makeText(activity, "Desativa o bloqueio por padrão antes de aplicar uma predefinição", Toast.LENGTH_LONG).show()
                    } else {
                        val widgets = editor.config.value.widgets
                        editor.graph.config.set(ConfigCodec.sanitize(p.config.copy(widgets = widgets)))
                        Toast.makeText(activity, "Predefinição aplicada", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Aplicar") }
            },
            dismissButton = { TextButton(onClick = { open = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, singleLine = true, label = { Text("Nome") }) },
        confirmButton = { TextButton(onClick = { onDone(name.trim().ifEmpty { initial }) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

// ---- system -------------------------------------------------------------------------------------

@Composable
fun SystemTab(editor: EditorModel, activity: SettingsActivity) {
    SettingsCard { DefaultHomeSection(activity) }
    SettingsCard("Atualizações") { UpdatesSection(editor) }
    SettingsCard { BackupSection(editor, activity) }
    SettingsCard { PerformanceSection(editor) }
    SettingsCard("Sobre") {
        Text("Hexa ${BuildConfig.VERSION_NAME}", color = Color.White, fontSize = 15.sp)
        Hint("© 2026 Miguel Ososki Barbosa. Todos os direitos reservados. Software proprietário: não é permitido copiar, modificar nem distribuir sem autorização escrita do autor.")
        Hint("Tudo é guardado neste dispositivo. A Internet só é usada quando verificas atualizações.")
    }
    // Discreet credit at the very end of the settings.
    Spacer(Modifier.height(48.dp))
    Text(
        "Feito com dedicação por: Miguel Ososki Barbosa",
        color = Color.White.copy(alpha = 0.18f),
        fontSize = 10.sp,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
private fun UpdatesSection(editor: EditorModel) {
    val updater = editor.graph.updater
    val state by updater.state.collectAsState()
    val scope = rememberCoroutineScope()
    Text("Versão instalada: ${BuildConfig.VERSION_NAME}", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
    when (val s = state) {
        UpdateState.Idle -> Hint("Procura uma versão mais recente do Hexa e instala-a sem sair do launcher.")
        UpdateState.Checking -> Hint("A verificar…")
        is UpdateState.UpToDate -> Hint("Tens a versão mais recente (${s.current}).")
        is UpdateState.Available -> {
            Text("Nova versão: ${s.release.name}", color = HexaColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (s.release.notes.isNotBlank()) Hint(s.release.notes.take(600))
            Button(onClick = { scope.launch { updater.install(s.release) } }) { Text("Atualizar agora") }
        }
        is UpdateState.Downloading -> {
            Hint("A transferir ${s.release.name}… ${(s.progress * 100).toInt()}%")
            LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
        }
        UpdateState.Installing -> Hint("A instalar: confirma no aviso do Android. O Hexa reinicia sozinho.")
        is UpdateState.Failed -> Text(s.message, color = HexaColors.Warning, fontSize = 13.sp)
    }
    if (state !is UpdateState.Downloading && state !is UpdateState.Installing && state !is UpdateState.Checking) {
        OutlinedButton(onClick = { scope.launch { updater.check() } }, modifier = Modifier.padding(top = 4.dp)) { Text("Verificar atualizações") }
    }
}
