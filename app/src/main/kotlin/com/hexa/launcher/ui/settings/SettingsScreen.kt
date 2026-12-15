package com.hexa.launcher.ui.settings

import android.os.Debug
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hexa.core.metrics.Metric
import com.hexa.core.model.BackgroundMode
import com.hexa.core.model.CENTER_HIVE_ID
import com.hexa.core.model.ComboConfig
import com.hexa.core.model.ComboInput
import com.hexa.core.model.ComboSettings
import com.hexa.core.model.Corner
import com.hexa.core.model.ImageFit
import com.hexa.core.model.LaunchAnimation
import com.hexa.core.model.LauncherAction
import com.hexa.core.model.LauncherConfig
import com.hexa.core.model.LayoutPreset
import com.hexa.core.model.MusicTapAction
import com.hexa.core.model.SearchPosition
import com.hexa.core.persist.ConfigCodec
import com.hexa.launcher.BuildConfig
import com.hexa.launcher.FirstRun
import com.hexa.launcher.ui.common.ChoiceChips
import com.hexa.launcher.ui.common.EditorModel
import com.hexa.launcher.ui.common.Hint
import com.hexa.launcher.ui.common.LabeledSlider
import com.hexa.launcher.ui.common.SectionTitle
import com.hexa.launcher.ui.common.SwitchRow
import com.hexa.launcher.ui.common.ValueRow
import com.hexa.launcher.ui.edit.ActionPickerDialog
import com.hexa.launcher.ui.edit.ColorPicker
import com.hexa.launcher.ui.edit.ComboEditorDialog
import com.hexa.launcher.ui.edit.ComboListDialog
import com.hexa.launcher.HomeRequest
import com.hexa.launcher.ui.hex.Glyph
import com.hexa.launcher.ui.theme.HexaColors
import com.hexa.launcher.ui.theme.LocalAnim
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.saveable.rememberSaveable
import com.hexa.core.model.InteractionSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TABS = listOf(
    HexTab("hives", "Colmeias", null, "⬢"),
    HexTab("look", "Aspeto", Glyph.EDIT, "A"),
    HexTab("combos", "Combinações", Glyph.PLUS, "C"),
    HexTab("search", "Pesquisa", Glyph.SEARCH, "P"),
    HexTab("widgets", "Widgets", null, "W"),
    HexTab("gestures", "Gestos", null, "G"),
    HexTab("security", "Segurança", Glyph.ALERT, "S"),
    HexTab("games", "Jogos", Glyph.PLAY, "J"),
    HexTab("presets", "Predefinições", null, "★"),
    HexTab("system", "Sistema", Glyph.GEAR, "i"),
    HexTab("support", "Apoie-me", null, "♥"),
)

/**
 * Settings, one tab per topic, chosen in the hexagon bar at the bottom. Every change applies
 * immediately and is saved automatically.
 */
@Composable
fun SettingsScreen(editor: EditorModel, activity: SettingsActivity, onClose: () -> Unit, initialTab: String? = null) {
    val config by editor.config.collectAsState()
    val update = editor::update
    var tab by rememberSaveable { mutableStateOf(TABS.firstOrNull { it.key == initialTab }?.key ?: TABS.first().key) }
    val anim = LocalAnim.current
    val current = TABS.first { it.key == tab }

    Box(Modifier.fillMaxSize().background(HexaColors.Background)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                HexMark(HexaColors.Accent)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(current.label, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text("Definições do Hexa", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                }
                TextButton(onClick = onClose) { Text("Fechar") }
            }
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    if (anim.enabled && config.animation.transitions) {
                        fadeIn(tween(anim.duration(180))) togetherWith fadeOut(tween(anim.duration(120)))
                    } else {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    }
                },
                modifier = Modifier.weight(1f),
                label = "tab",
            ) { key ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    when (key) {
                        "hives" -> HivesTab(editor, config, update, activity)
                        "look" -> LookTab(editor, config, update)
                        "combos" -> SettingsCard { CombosSection(editor, config, update) }
                        "search" -> SettingsCard { SearchSection(config, update) }
                        "widgets" -> WidgetsTab(editor, config, update, activity)
                        "gestures" -> SettingsCard { InteractionSection(config, update) }
                        "security" -> SecurityTab(editor, activity)
                        "games" -> GamesTab(activity)
                        "presets" -> PresetsTab(editor, activity)
                        "system" -> SystemTab(editor, activity)
                        "support" -> SupportTab(activity)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
            HexTabBar(TABS, tab, { tab = it })
        }
    }
}

@Composable
private fun HivesTab(editor: EditorModel, config: LauncherConfig, update: ((LauncherConfig) -> LauncherConfig) -> Unit, activity: SettingsActivity) {
    val l = config.layout
    SettingsCard("Organizar no ecrã") {
        Hint(
            "${config.hives.size} colmeias. No modo de edição: arrasta uma colmeia para qualquer lugar; mantém o dedo numa colmeia " +
                "para selecionar várias e mudá-las de uma vez, movê-las em grupo, juntá-las ou apagá-las. “+ Colmeia” acrescenta uma nova.",
        )
        Button(onClick = { activity.goHome(HomeRequest.Edit) }) { Text("Editar colmeias no ecrã inicial") }
    }
    SettingsCard("Colmeias à mão livre") {
        SwitchRow(
            "Mão livre",
            l.freeHand,
            { on -> editor.setFreeHand(on) },
            "Sem casas fixas: cada colmeia fica exatamente onde a largas. Quando a largas perto de outra, encaixa-se " +
                "nela, lado a lado. Ao desligar, cada colmeia vai para a casa mais próxima.",
        )
        Hint(
            "Grupos: no modo de edição, seleciona várias colmeias e toca em “Agrupar”. Arrastar uma colmeia do grupo " +
                "move-as todas. “Desagrupar” separa-as.",
        )
        Hint("As colmeias nunca se sobrepõem: quando uma cresce, as vizinhas afastam-se.")
    }
    SettingsCard("Tamanho e forma") {
        LabeledSlider("Tamanho base das colmeias", l.cellDp, 28f..80f, "${l.cellDp.toInt()} dp", { v -> update { it.copy(layout = it.layout.copy(cellDp = v)) } })
        Hint("Cada colmeia pode ainda ser maior ou menor no seu editor. Se não couberem no ecrã, encolhem todas por igual.")
        LabeledSlider("Espaço entre colmeias", l.gap, 0f..0.3f, "${(l.gap * 100).toInt()}%", { v -> update { it.copy(layout = it.layout.copy(gap = v)) } })
        LabeledSlider("Arredondamento dos cantos", l.cornerRadius, 0f..0.35f, "${(l.cornerRadius * 100).toInt()}%", { v -> update { it.copy(layout = it.layout.copy(cornerRadius = v)) } })
        LabeledSlider("Tamanho máximo em tablets", l.maxRadiusDp, 40f..120f, "${l.maxRadiusDp.toInt()} dp", { v -> update { it.copy(layout = it.layout.copy(maxRadiusDp = v)) } })
    }
    var confirm by remember { mutableStateOf(false) }
    SettingsCard("Disposição inicial") {
        Hint("Volta a pôr as colmeias que existem no favo original (as aplicações, cores e combinações mantêm-se).")
        OutlinedButton(onClick = { confirm = true }) { Text("Reorganizar em favo") }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Reorganizar em favo?") },
            text = { Text("Todas as colmeias voltam a ficar juntas no centro do ecrã.") },
            confirmButton = { TextButton(onClick = { confirm = false; update { com.hexa.core.layout.Arrangement.honeycomb(it) } }) { Text("Reorganizar") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun LookTab(editor: EditorModel, config: LauncherConfig, update: ((LauncherConfig) -> LauncherConfig) -> Unit) {
    SettingsCard { BackgroundSection(editor, config, update) }
    SettingsCard { AnimationSection(config, update) }
}

@Composable
internal fun DefaultHomeSection(activity: SettingsActivity) {
    var isDefault by remember { mutableStateOf(activity.isDefaultHome()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { isDefault = activity.isDefaultHome() }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = activity.isDefaultHome()
    }
    SectionTitle("Launcher predefinido")
    if (isDefault) {
        Hint("O Hexa é o ecrã inicial deste dispositivo.")
    } else {
        Hint("Define o Hexa como aplicação inicial para o botão Início abrir as colmeias (e para usar atalhos de aplicações).")
        Button(onClick = { request.launch(activity.defaultHomeIntent()) }) { Text("Definir como ecrã inicial") }
    }
}

@Composable
private fun CombosSection(editor: EditorModel, config: LauncherConfig, update: ((LauncherConfig) -> LauncherConfig) -> Unit) {
    var showList by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ComboConfig?>(null) }
    val cs = config.comboSettings
    SectionTitle("Combinações de colmeias")
    LabeledSlider(
        label = "Intervalo máximo entre toques",
        value = cs.windowMs.toFloat(),
        range = ComboSettings.MIN_WINDOW_MS.toFloat()..ComboSettings.MAX_WINDOW_MS.toFloat(),
        valueText = "${cs.windowMs} ms",
        steps = (ComboSettings.MAX_WINDOW_MS - ComboSettings.MIN_WINDOW_MS) / 10 - 1,
        onChange = { v -> update { it.copy(comboSettings = it.comboSettings.copy(windowMs = (v / 10f).toInt() * 10)) } },
    )
    ChoiceChips(
        listOf(
            ComboSettings.FAST_WINDOW_MS to "Rápido",
            ComboSettings.BALANCED_WINDOW_MS to "Equilibrado",
            ComboSettings.COMFORT_WINDOW_MS to "Confortável",
        ),
        cs.windowMs,
        { ms -> update { it.copy(comboSettings = it.comboSettings.copy(windowMs = ms)) } },
    )
    Hint(
        "Só as colmeias que iniciam uma combinação esperam este intervalo antes de abrir a sua aplicação; " +
            "as outras abrem de imediato. Intervalos curtos favorecem a abertura individual, longos dão mais conforto às combinações.",
    )
    Text("Forma de introduzir combinações", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
    ChoiceChips(
        listOf(ComboInput.BOTH to "Toques e deslizar", ComboInput.TAPS to "Só toques", ComboInput.SWIPE to "Só deslizar"),
        cs.input,
        { v -> update { it.copy(comboSettings = it.comboSettings.copy(input = v)) } },
    )
    Hint("“Só deslizar” elimina qualquer espera: uma combinação é feita arrastando o dedo pelas colmeias sem o levantar.")
    SwitchRow("Vibração ao reconhecer / rejeitar", cs.hapticFeedback, { v -> update { it.copy(comboSettings = it.comboSettings.copy(hapticFeedback = v)) } })
    SwitchRow("Realçar colmeias em espera", cs.showPending, { v -> update { it.copy(comboSettings = it.comboSettings.copy(showPending = v)) } })
    OutlinedButton(onClick = { showList = true }) { Text("Gerir combinações (${config.combos.size})") }

    if (showList) ComboListDialog(editor, onEdit = { c -> editing = c ?: ComboConfig(editor.newComboId(), emptyList(), action = LauncherAction.None) }, onDismiss = { showList = false })
    editing?.let { c -> ComboEditorDialog(editor, c, onDismiss = { editing = null }) }
}

@Composable
private fun BackgroundSection(editor: EditorModel, config: LauncherConfig, update: ((LauncherConfig) -> LauncherConfig) -> Unit) {
    val bg = config.background
    val context = androidx.compose.ui.platform.LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) editor.importBackground(uri) { ok -> if (!ok) Toast.makeText(context, "Não foi possível abrir a imagem", Toast.LENGTH_SHORT).show() }
    }
    SectionTitle("Fundo")
    ChoiceChips(
        listOf(BackgroundMode.WALLPAPER to "Papel de parede", BackgroundMode.COLOR to "Cor", BackgroundMode.IMAGE to "Imagem"),
        bg.mode,
        { m ->
            if (m == BackgroundMode.IMAGE && bg.image == null) pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            else update { it.copy(background = it.background.copy(mode = m)) }
        },
    )
    when (bg.mode) {
        BackgroundMode.WALLPAPER -> Hint("Usa o papel de parede do sistema.")
        BackgroundMode.COLOR -> ColorPicker(bg.color) { c -> update { it.copy(background = it.background.copy(color = c)) } }
        BackgroundMode.IMAGE -> {
            OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Trocar imagem") }
            bg.image?.let { img ->
                ChoiceChips(
                    listOf(ImageFit.COVER to "Preencher", ImageFit.CONTAIN to "Ajustar", ImageFit.STRETCH to "Esticar"),
                    img.fit,
                    { f -> update { it.copy(background = it.background.copy(image = img.copy(fit = f))) } },
                )
                LabeledSlider("Zoom", img.zoom, 1f..4f, "%.1fx".format(img.zoom), { v -> update { it.copy(background = it.background.copy(image = img.copy(zoom = v))) } })
                LabeledSlider("Posição horizontal", img.offsetX, -1f..1f, "%+.2f".format(img.offsetX), { v -> update { it.copy(background = it.background.copy(image = img.copy(offsetX = v))) } })
                LabeledSlider("Posição vertical", img.offsetY, -1f..1f, "%+.2f".format(img.offsetY), { v -> update { it.copy(background = it.background.copy(image = img.copy(offsetY = v))) } })
            }
        }
    }
    LabeledSlider("Escurecer fundo", bg.dim, 0f..0.8f, "${(bg.dim * 100).toInt()}%", { v -> update { it.copy(background = it.background.copy(dim = v)) } })
}

@Composable
private fun SearchSection(config: LauncherConfig, update: ((LauncherConfig) -> LauncherConfig) -> Unit) {
    val s = config.search
    fun set(t: (com.hexa.core.model.SearchSettings) -> com.hexa.core.model.SearchSettings) = update { it.copy(search = t(it.search)) }
    SectionTitle("Barra de pesquisa")
    SwitchRow("Mostrar a barra no ecrã inicial", s.barVisible, { v -> set { it.copy(barVisible = v) } }, "Sem a barra, desliza para cima no ecrã inicial para pesquisar.")
    if (s.barVisible) {
        ChoiceChips(
            listOf(SearchPosition.BOTTOM to "Em baixo", SearchPosition.TOP to "Em cima", SearchPosition.FREE to "Livre"),
            s.position,
            { p -> set { it.copy(position = p) } },
        )
        if (s.position == SearchPosition.FREE) {
            LabeledSlider("Altura no ecrã", s.freeY, 0f..1f, "${(s.freeY * 100).toInt()}%", { v -> set { it.copy(freeY = v) } })
        }
        Hint("No modo de edição também podes arrastar a barra para cima ou para baixo.")
        LabeledSlider(
            "Visibilidade", s.barOpacity, 0f..1f,
            when {
                s.barOpacity < 0.05f -> "Invisível"
                s.barOpacity < 0.6f -> "Semi-invisível"
                else -> "${(s.barOpacity * 100).toInt()}%"
            },
            { v -> set { it.copy(barOpacity = v) } },
        )
        if (s.barOpacity < 0.05f) Hint("Invisível mas continua a funcionar: toca onde ela está para pesquisar.")
    }
    SectionTitle("Pesquisa")
    SwitchRow("Abrir o teclado automaticamente", s.autoKeyboard, { v -> set { it.copy(autoKeyboard = v) } })
    SwitchRow("Tecla Enter abre o primeiro resultado", s.enterOpensFirst, { v -> set { it.copy(enterOpensFirst = v) } })
    SwitchRow("Abrir automaticamente quando só há um resultado", s.autoLaunchSingle, { v -> set { it.copy(autoLaunchSingle = v) } }, "Mais rápido, mas pode abrir uma app antes de acabares de escrever.")
    SwitchRow("Ordenar pelas apps mais usadas", s.rankByUsage, { v -> set { it.copy(rankByUsage = v) } })
    SwitchRow("Mostrar combinações nos resultados", s.showCombos, { v -> set { it.copy(showCombos = v) } })
    SwitchRow("Procurar também no nome do pacote", s.matchPackageName, { v -> set { it.copy(matchPackageName = v) } })
    SwitchRow("Deslizar para cima abre a pesquisa", s.swipeUpOpensSearch, { v -> set { it.copy(swipeUpOpensSearch = v) } })
    LabeledSlider("Número de resultados", s.maxResults.toFloat(), 3f..30f, "${s.maxResults}", { v -> set { it.copy(maxResults = v.toInt()) } }, steps = 26)
}

@Composable
internal fun MusicSection(editor: EditorModel, config: LauncherConfig, update: ((LauncherConfig) -> LauncherConfig) -> Unit) {
    val m = config.music
    val music = editor.graph.music
    var access by remember { mutableStateOf(music.hasAccess()) }
    var pickPlayer by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = music.hasAccess() }
    fun set(t: (com.hexa.core.model.MusicSettings) -> com.hexa.core.model.MusicSettings) = update { it.copy(music = t(it.music)) }
    SectionTitle("Widget de música (em desenvolvimento)")
    SwitchRow(
        "Mostrar colmeia de música (em desenvolvimento)", m.enabled, { v -> set { it.copy(enabled = v) } },
        "Ainda em desenvolvimento: está desligado por omissão e pode não funcionar em todos os leitores.",
    )
    if (!m.enabled) return
    ChoiceChips(
        listOf(Corner.TOP_START to "Cima ←", Corner.TOP_END to "Cima →", Corner.BOTTOM_START to "Baixo ←", Corner.BOTTOM_END to "Baixo →"),
        m.corner,
        { c -> set { it.copy(corner = c) } },
    )
    ChoiceChips(
        listOf(MusicTapAction.EXPAND to "Toque expande", MusicTapAction.PLAY_PAUSE to "Toque reproduz/pausa"),
        m.tapAction,
        { a -> set { it.copy(tapAction = a) } },
    )
    Hint("O toque longo faz a outra ação.")
    if (access) {
        Hint("Acesso a notificações concedido: capa, faixa, artista e progresso disponíveis.")
    } else {
        Hint(
            "Sem acesso a notificações os botões reproduzir/pausar/seguinte/anterior funcionam, mas o Android não deixa ver a faixa atual. " +
                "O Hexa não lê nem guarda notificações; o acesso serve apenas para ler a sessão de música ativa.",
        )
        Button(onClick = {
            try {
                context.startActivity(music.accessSettingsIntent())
            } catch (e: Exception) {
                Toast.makeText(context, "Abre Definições → Notificações → Acesso a notificações", Toast.LENGTH_LONG).show()
            }
        }) { Text("Permitir acesso") }
    }
    ValueRow(
        "Leitor quando nada está a tocar",
        m.preferredPlayerKey?.let { editor.apps.value.label(it) } ?: "Automático",
        onClick = { pickPlayer = true },
    )
    ColorPicker(m.color) { c -> set { it.copy(color = c) } }
    LabeledSlider("Opacidade", m.opacity, 0.2f..1f, "${(m.opacity * 100).toInt()}%", { v -> set { it.copy(opacity = v) } })
    if (pickPlayer) {
        ActionPickerDialog(
            editor, "Leitor de música", allowCombo = false, allowNone = false, appsOnly = true,
            onPick = { a -> if (a is LauncherAction.OpenApp) set { it.copy(preferredPlayerKey = a.appKey) }; pickPlayer = false },
            onDismiss = { pickPlayer = false },
        )
    }
}

@Composable
private fun AnimationSection(config: LauncherConfig, update: ((LauncherConfig) -> LauncherConfig) -> Unit) {
    val a = config.animation
    fun set(t: (com.hexa.core.model.AnimationSettings) -> com.hexa.core.model.AnimationSettings) = update { it.copy(animation = t(it.animation)) }
    SectionTitle("Animações")
    SwitchRow("Animações da interface", a.enabled, { v -> set { it.copy(enabled = v) } }, "Desligadas, tudo muda instantaneamente.")
    LabeledSlider("Duração", a.speed, 0.5f..1.5f, "${(a.speed * 100).toInt()}%", { v -> set { it.copy(speed = v) } }, enabled = a.enabled)
    SwitchRow("Colmeias deslizam ao mudar de lugar", a.moves, { v -> set { it.copy(moves = v) } }, "Também ao adicionar colmeias. Nunca atrasa um toque.", enabled = a.enabled)
    SwitchRow("Transições suaves entre separadores e painéis", a.transitions, { v -> set { it.copy(transitions = v) } }, enabled = a.enabled)
    SwitchRow("Brilho nas colmeias selecionadas", a.selectionGlow, { v -> set { it.copy(selectionGlow = v) } }, enabled = a.enabled)
    Text("Abertura de aplicações", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
    ChoiceChips(
        listOf(LaunchAnimation.REVEAL_FROM_HIVE to "A partir da colmeia", LaunchAnimation.SYSTEM to "Do sistema", LaunchAnimation.NONE to "Sem animação"),
        a.launchAnimation,
        { v -> set { it.copy(launchAnimation = v) } },
    )
}

@Composable
private fun InteractionSection(config: LauncherConfig, update: ((LauncherConfig) -> LauncherConfig) -> Unit) {
    val i = config.interaction
    fun set(t: (com.hexa.core.model.InteractionSettings) -> com.hexa.core.model.InteractionSettings) = update { it.copy(interaction = t(it.interaction)) }
    SectionTitle("Toques")
    SwitchRow(
        "Disparo imediato ao pressionar",
        i.triggerOnPress,
        { v -> set { it.copy(triggerOnPress = v) } },
        "Colmeias que não iniciam combinações abrem logo ao tocar no ecrã, sem esperar que o dedo levante. Desativa o toque longo nessas colmeias.",
    )
    LabeledSlider(
        "Tempo para “manter premido”", i.holdMs.toFloat(),
        InteractionSettings.MIN_HOLD_MS.toFloat()..InteractionSettings.MAX_HOLD_MS.toFloat(), "${i.holdMs} ms",
        { v -> set { it.copy(holdMs = (v / 50f).toInt() * 50) } },
    )
    Hint("Se um simples toque às vezes é tomado como toque longo (acontece em alguns Xiaomi), aumenta este tempo.")
    SwitchRow("Toque longo no fundo abre a edição", i.longPressEdits, { v -> set { it.copy(longPressEdits = v) } })
    SwitchRow(
        "Toque longo numa colmeia abre o seu editor", i.hiveLongPressEdits, { v -> set { it.copy(hiveLongPressEdits = v) } },
        "Desligado: um toque longo numa colmeia sem ação própria conta como toque normal.",
    )
    SwitchRow("Bloquear disposição", i.lockLayout, { v -> set { it.copy(lockLayout = v) } }, "Impede entrar no modo de edição a partir do ecrã inicial.")
    SwitchRow("Vibração", i.haptics, { v -> set { it.copy(haptics = v) } })
}

@Composable
internal fun PerformanceSection(editor: EditorModel) {
    val perf = editor.graph.perf
    var refresh by remember { mutableIntStateOf(0) }
    var memory by remember { mutableStateOf("…") }
    LaunchedEffect(refresh) {
        memory = withContext(Dispatchers.IO) {
            val info = Debug.MemoryInfo()
            Debug.getMemoryInfo(info)
            val rt = Runtime.getRuntime()
            val heap = (rt.totalMemory() - rt.freeMemory()) / 1024 / 1024
            "PSS total: ${info.totalPss / 1024} MB · heap Java: $heap MB"
        }
    }
    SectionTitle("Desempenho (medições reais deste dispositivo)")
    Hint("Latências em ms registadas durante a utilização: média · p50 · p95 · máximo (n = amostras).")
    val summaries = remember(refresh) { perf.all() }
    if (summaries.isEmpty()) Hint("Ainda sem medições: usa o launcher e volta aqui.")
    for (s in summaries) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.04f))
                .padding(10.dp),
        ) {
            Text(s.metric.label, color = Color.White, fontSize = 13.sp)
            Text(
                "%.1f · %.1f · %.1f · %.1f  (n=%d, último %.1f)".format(s.mean, s.p50, s.p95, s.max, s.count, s.last),
                color = HexaColors.Accent, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
            )
        }
    }
    if (summaries.any { it.metric == Metric.TOUCH_TO_RECOGNITION }) {
        Hint("“Toque → reconhecimento” inclui a espera do intervalo nas colmeias que iniciam combinações.")
    }
    Text(memory, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { refresh++ }) { Text("Atualizar") }
        OutlinedButton(onClick = { perf.clear(); refresh++ }) { Text("Limpar") }
    }
}

@Composable
internal fun BackupSection(editor: EditorModel, activity: SettingsActivity) {
    val scope = rememberCoroutineScope()
    var confirmReset by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    activity.contentResolver.openOutputStream(uri)?.use { it.write(ConfigCodec.encode(editor.config.value).toByteArray()) } != null
                }.getOrDefault(false)
            }
            Toast.makeText(activity, if (ok) "Configuração exportada" else "Falha ao exportar", Toast.LENGTH_SHORT).show()
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val config = withContext(Dispatchers.IO) {
                runCatching {
                    activity.contentResolver.openInputStream(uri)?.use { ConfigCodec.decode(it.readBytes().decodeToString()) }
                }.getOrNull()
            }
            if (config != null && editor.graph.security.value.enabled) {
                Toast.makeText(activity, "Desativa o bloqueio por padrão antes de importar", Toast.LENGTH_LONG).show()
            } else if (config != null) {
                editor.graph.config.set(config)
                Toast.makeText(activity, "Configuração importada", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(activity, "Ficheiro inválido", Toast.LENGTH_SHORT).show()
            }
        }
    }
    SectionTitle("Cópia de segurança")
    Hint(
        "Exporta colmeias, combinações e definições para um ficheiro JSON (as imagens personalizadas não são incluídas). " +
            "Ficheiros exportados por versões anteriores do Hexa também se importam: cada colmeia fica onde estava.",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { export.launch("hexa-launcher.json") }) { Text("Exportar") }
        OutlinedButton(onClick = { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Importar") }
    }
    HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Color.White.copy(alpha = 0.1f))
    OutlinedButton(onClick = { confirmReset = true }) { Text("Repor tudo", color = HexaColors.Error) }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Repor configuração?") },
            text = { Text("Todas as colmeias, combinações e definições voltam ao estado inicial. O bloqueio por padrão também é desativado.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    editor.graph.security.set(com.hexa.core.security.SecurityConfig())
                    editor.graph.unlock()
                    editor.config.value.widgets.forEach { editor.graph.widgets.delete(it.appWidgetId) }
                    editor.graph.config.set(FirstRun.fill(activity, LauncherConfig(), editor.apps.value))
                }) { Text("Repor") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancelar") } },
        )
    }
}
