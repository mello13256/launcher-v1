package com.hexa.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hexa.core.games.GameKind
import com.hexa.core.home.Overlay
import com.hexa.core.layout.Placement
import com.hexa.core.layout.cell
import com.hexa.core.security.PatternLock
import com.hexa.launcher.ui.home.HomeViewModel
import com.hexa.launcher.ui.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class HomeFeaturesTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val vm get() = ViewModelProvider(rule.activity)[HomeViewModel::class.java]
    private val graph get() = rule.activity.graph

    private fun screen() = rule.onRoot().printToString(maxDepth = 6)

    private fun waitForHome() {
        rule.waitUntil(15_000) { graph.config.loaded.value }
        rule.waitUntil(15_000) { vm.placement != null }
        rule.waitForIdle()
    }

    /** Centre of a hive on screen, in root coordinates. */
    private fun hiveCentre(id: Int): Offset {
        val p = vm.placement!!
        val h = graph.config.value.hive(id)
        return Offset(p.originX + p.geometry.xOf(h), p.originY + p.geometry.yOf(h))
    }

    /**
     * Regression (Xiaomi): a finger resting on a hive for a while is not a request to edit. Neither
     * a slow tap nor a long press on a hive without its own long-press action enters edit mode.
     */
    @Test
    fun holdingAHiveDoesNotEnterEditMode() {
        waitForHome()
        val at = hiveCentre(0)
        rule.onRoot().performTouchInput {
            down(at)
            advanceEventTime(450)
            up()
        }
        rule.waitForIdle()
        assertFalse(screen(), vm.overlay is Overlay.Edit)
        rule.onRoot().performTouchInput {
            down(at)
            advanceEventTime(1500)
            up()
        }
        rule.waitForIdle()
        assertFalse(screen(), vm.overlay is Overlay.Edit)
    }

    @Test
    fun editModeAddsSelectsJoinsAndDeletesHives() {
        waitForHome()
        rule.runOnUiThread { vm.enterEdit() }
        rule.waitForIdle()
        val before = graph.config.value.hives.size
        rule.onNode(hasContentDescription("Colmeia")).performClick()
        rule.waitForIdle()
        assertEquals(before + 1, graph.config.value.hives.size)
        rule.runOnUiThread { vm.selectHive(null) }

        rule.onNode(hasContentDescription("Selecionar")).performClick()
        rule.waitForIdle()
        val ids = graph.config.value.hives.map { it.id }
        rule.runOnUiThread {
            vm.toggleSelected(ids[0])
            vm.toggleSelected(ids.last())
        }
        rule.onNode(hasContentDescription("Juntar")).performClick()
        rule.waitForIdle()
        val a = graph.config.value.hive(ids[0]).cell
        val b = graph.config.value.hive(ids.last()).cell
        assertEquals(1, a.distance(b))

        rule.onNode(hasContentDescription("Apagar")).performScrollTo().performClick()
        rule.onNode(hasText("Apagar") and !hasContentDescription("Apagar")).performClick()
        rule.waitForIdle()
        assertEquals(before - 1, graph.config.value.hives.size)
        assertEquals(graph.config.value.hives.size, graph.config.value.hives.map { it.cell }.toSet().size)
    }

    @Test
    fun patternLockCountsEveryTapAndUnlocks() {
        waitForHome()
        val ids = graph.config.value.hives.map { it.id }
        rule.runOnUiThread {
            graph.security.set(PatternLock.create(listOf(ids[1], ids[1], ids[2])))
            graph.lockNow()
        }
        rule.waitForIdle()
        rule.onNode(hasText("Hexa bloqueado")).assertIsDisplayed()
        // Tapping the same hive twice quickly is two taps of that hive.
        rule.onRoot().performTouchInput {
            click(hiveCentre(ids[1]))
            advanceEventTime(60)
            click(hiveCentre(ids[1]))
            advanceEventTime(60)
            click(hiveCentre(ids[2]))
        }
        rule.waitForIdle()
        assertFalse(screen(), graph.locked.value)
    }

    @Test
    fun aGameRunsOnTheHomeHives() {
        waitForHome()
        rule.runOnUiThread { vm.startGame(GameKind.MEMORY) }
        rule.waitForIdle()
        rule.onNode(hasText("Memória")).assertIsDisplayed()
        assertNotNull(vm.game)
        rule.onNode(hasContentDescription("Sair")).performClick()
        rule.waitForIdle()
        assertEquals(null, vm.game)
    }

    @Test
    fun theEndOfAGameOffersPlayAgainGamesAndExit() {
        waitForHome()
        rule.runOnUiThread { vm.startGame(GameKind.ODD) }
        rule.waitForIdle()
        // The odd hive is the one with a colour of its own: tap another one to lose.
        val v = vm.game!!.visuals
        val odd = v.entries.first { e -> v.values.count { it.color == e.value.color } == 1 }.key
        rule.runOnUiThread { vm.game!!.onTap(v.keys.first { it != odd }) }
        rule.waitForIdle()
        assertTrue(vm.game!!.finished)
        rule.onNode(hasContentDescription("Tentar de novo")).assertExists()
        rule.onNode(hasContentDescription("Sair")).assertExists()
        rule.onNode(hasContentDescription("Tentar de novo")).performClick()
        rule.waitForIdle()
        assertFalse(vm.game!!.finished)
        val v2 = vm.game!!.visuals
        val odd2 = v2.entries.first { e -> v2.values.count { it.color == e.value.color } == 1 }.key
        rule.runOnUiThread { vm.game!!.onTap(v2.keys.first { it != odd2 }) }
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Jogos")).performClick()
        rule.waitForIdle()
        assertEquals(null, vm.game)
        val next = org.robolectric.Shadows.shadowOf(rule.activity).nextStartedActivity
        assertEquals(SettingsActivity::class.java.name, next.component?.className)
        assertEquals("games", next.getStringExtra(SettingsActivity.EXTRA_TAB))
    }

    @Test
    fun everyGameStartsAndTakesTaps() {
        waitForHome()
        for (kind in GameKind.entries) {
            rule.runOnUiThread { vm.startGame(kind) }
            rule.mainClock.advanceTimeBy(5_000)
            rule.waitForIdle()
            val game = vm.game
            assertNotNull(kind.name, game)
            assertTrue(kind.name, game!!.visuals.isNotEmpty() || game.status.isNotEmpty())
            repeat(2) {
                for (id in graph.config.value.hives.map { it.id }) rule.runOnUiThread { vm.game?.onTap(id) }
                rule.mainClock.advanceTimeBy(1_000)
            }
            rule.onNode(hasText(kind.title)).assertExists()
            rule.runOnUiThread { vm.stopGame() }
            rule.waitForIdle()
        }
    }

    @Test
    fun aBiggerHivePushesItsNeighboursInsteadOfCoveringThem() {
        waitForHome()
        val centre = graph.config.value.hives.maxBy { it.sizeScale }.id
        rule.runOnUiThread { vm.editor.resizeHives(setOf(centre), 1.6f) }
        rule.waitForIdle()
        val c = graph.config.value
        assertTrue(c.hive(centre).sizeScale > 1.4f)
        assertNull(Placement.firstClash(c.hives, c.layout))
    }

    @Test
    fun freeHandHivesGoWhereTheyAreDroppedAndSnapToNeighbours() {
        waitForHome()
        rule.runOnUiThread {
            vm.editor.setFreeHand(true)
            vm.enterEdit()
        }
        rule.waitForIdle()
        val c0 = graph.config.value
        assertTrue(c0.layout.freeHand)
        val id = c0.hives.first().id
        val from = hiveCentre(id)
        val cell = vm.placement!!.geometry.cell
        rule.onRoot().performTouchInput {
            down(from)
            for (i in 1..10) moveBy(Offset(0f, -cell * 0.2f))
            up()
        }
        rule.waitForIdle()
        val c = graph.config.value
        assertNull(Placement.firstClash(c.hives, c.layout))
        val moved = Placement.pos(c.hive(id), c.layout)
        val before = Placement.pos(c0.hive(id), c0.layout)
        assertTrue("$before -> $moved", (moved - before).length > 0.5f)
    }

    @Test
    fun musicHiveIsOffByDefault() {
        waitForHome()
        assertFalse(graph.config.value.music.enabled)
        assertTrue(rule.onAllNodes(hasContentDescription("Música")).fetchSemanticsNodes().isEmpty())
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class SettingsTabsTest {

    @get:Rule
    val rule = createAndroidComposeRule<SettingsActivity>()

    @Test
    fun hexagonTabsSwitchTheContent() {
        for (label in listOf("Colmeias", "Aspeto", "Pesquisa", "Widgets", "Gestos", "Segurança", "Jogos", "Predefinições", "Sistema", "Apoie-me")) {
            rule.onNode(hasContentDescription(label)).assertExists()
        }
        rule.onNode(hasContentDescription("Jogos")).performScrollTo().performClick()
        rule.waitForIdle()
        for (game in listOf("Caça à colmeia", "Inundação", "Conta certa", "Abelhas e vespas")) {
            assertTrue(game, rule.onAllNodes(hasText(game, substring = true) or hasContentDescription(game, substring = true)).fetchSemanticsNodes().isNotEmpty())
        }
        rule.onNode(hasContentDescription("Sistema")).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Verificar atualizações")).performScrollTo().assertIsDisplayed()
        rule.onNode(hasText("Feito com dedicação por: Miguel Ososki Barbosa")).performScrollTo().assertExists()
        rule.onNode(hasContentDescription("Widgets")).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Widget de música (em desenvolvimento)")).performScrollTo().assertExists()
        rule.onNode(hasContentDescription("Apoie-me")).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(hasText("josefino13256@gmail.com")).performScrollTo().assertExists()
        rule.onNode(hasText("conta brasileira", substring = true)).performScrollTo().assertExists()
    }
}
