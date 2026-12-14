package com.hexa.launcher.ui.home

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hexa.core.games.GameKind
import com.hexa.core.games.HuntGame
import com.hexa.core.games.MemoryGame
import com.hexa.core.games.SequenceGame
import com.hexa.core.model.DefaultConfig
import com.hexa.launcher.ui.hex.Glyph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How one hive looks during a game. [glow] 0..1 brightens it, [symbol] is drawn in its centre. */
data class GameVisual(val color: Long, val glow: Float = 0f, val symbol: Glyph? = null)

/**
 * A game played on the home screen hives. Taps arrive from the hive field; [visuals] says how each
 * hive is drawn. Best scores are kept in [prefs].
 */
class GameSession(
    val kind: GameKind,
    private val hives: List<HiveRef>,
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val haptic: (Haptic) -> Unit,
) {
    /** A hive taking part, with its own colour (used by the sequence game). */
    class HiveRef(val id: Int, val color: Long)

    var visuals by mutableStateOf<Map<Int, GameVisual>>(emptyMap())
        private set
    var status by mutableStateOf("")
        private set
    var score by mutableStateOf(0)
        private set
    var best by mutableStateOf(prefs.getInt(bestKey(kind), if (kind == GameKind.MEMORY) 0 else 0))
        private set
    var finished by mutableStateOf(false)
        private set

    private val ids = hives.map { it.id }
    private var job: Job? = null
    private var memory: MemoryGame? = null
    private var sequence: SequenceGame? = null
    private var hunt: HuntGame? = null
    private var acceptInput = false
    private var huntHit: (() -> Unit)? = null

    init {
        start()
    }

    fun restart() {
        job?.cancel()
        start()
    }

    fun stop() {
        job?.cancel()
        acceptInput = false
    }

    private fun start() {
        finished = false
        score = 0
        when (kind) {
            GameKind.MEMORY -> startMemory()
            GameKind.SEQUENCE -> startSequence()
            GameKind.HUNT -> startHunt()
        }
    }

    // ---- memory ---------------------------------------------------------------------------------

    private fun startMemory() {
        val g = MemoryGame(ids)
        memory = g
        status = "Encontra os ${g.pairs} pares"
        acceptInput = true
        drawMemory()
    }

    private fun drawMemory() {
        val g = memory ?: return
        visuals = ids.associateWith { id ->
            val sym = g.symbols[id]
            when {
                sym == null -> GameVisual(0xFF101118)
                id in g.matched -> GameVisual(SYMBOL_COLORS[sym % SYMBOL_COLORS.size], glow = 0f, symbol = SYMBOLS[sym % SYMBOLS.size])
                id in g.faceUp -> GameVisual(SYMBOL_COLORS[sym % SYMBOL_COLORS.size], glow = 0.35f, symbol = SYMBOLS[sym % SYMBOLS.size])
                else -> GameVisual(0xFF2A2D3E, symbol = null)
            }
        }
    }

    // ---- sequence -------------------------------------------------------------------------------

    private fun startSequence() {
        sequence = SequenceGame(ids)
        status = "Observa a sequência"
        drawSequence(null)
        playSequence()
    }

    private fun drawSequence(lit: Int?) {
        visuals = hives.associate { h -> h.id to GameVisual(h.color, glow = if (h.id == lit) 1f else 0f) }
    }

    private fun playSequence() {
        val g = sequence ?: return
        acceptInput = false
        job = scope.launch {
            delay(600)
            for (id in g.sequence) {
                drawSequence(id)
                delay(480)
                drawSequence(null)
                delay(180)
            }
            status = "A tua vez: ${g.sequence.size} toque" + if (g.sequence.size == 1) "" else "s"
            acceptInput = true
        }
    }

    // ---- hunt -----------------------------------------------------------------------------------

    private fun startHunt() {
        val g = HuntGame(ids)
        hunt = g
        acceptInput = true
        job = scope.launch {
            val end = System.currentTimeMillis() + 30_000L
            while (System.currentTimeMillis() < end) {
                val lit = g.spawn()
                drawHunt(lit)
                status = "Pontos: ${g.score} · ${((end - System.currentTimeMillis()) / 1000).coerceAtLeast(0)} s"
                val wait = g.litMs()
                var waited = 0L
                var hit = false
                huntHit = { hit = true }
                while (!hit && waited < wait && System.currentTimeMillis() < end) {
                    delay(20)
                    waited += 20
                }
                if (!hit) g.expire()
                drawHunt(null)
                delay(90)
            }
            acceptInput = false
            finish(g.score, "Tempo! ${g.score} pontos")
        }
    }

    private fun drawHunt(lit: Int?) {
        visuals = ids.associateWith { id -> if (id == lit) GameVisual(0xFFFFC400, glow = 1f, symbol = Glyph.PLUS) else GameVisual(0xFF1C1E2B) }
    }

    // ---- input ----------------------------------------------------------------------------------

    fun onTap(id: Int) {
        if (!acceptInput || finished) return
        when (kind) {
            GameKind.MEMORY -> tapMemory(id)
            GameKind.SEQUENCE -> tapSequence(id)
            GameKind.HUNT -> {
                val g = hunt ?: return
                if (g.tap(id)) {
                    haptic(Haptic.TAP)
                    score = g.score
                    huntHit?.invoke()
                } else {
                    haptic(Haptic.REJECT)
                }
            }
        }
    }

    private fun tapMemory(id: Int) {
        val g = memory ?: return
        when (val e = g.tap(id)) {
            MemoryGame.Event.Ignored -> return
            is MemoryGame.Event.Mismatch -> {
                drawMemory()
                acceptInput = false
                job = scope.launch {
                    delay(750)
                    g.hideMismatch()
                    drawMemory()
                    acceptInput = true
                }
            }
            MemoryGame.Event.Won -> {
                haptic(Haptic.CONFIRM)
                drawMemory()
                score = g.moves
                finish(g.moves, "Conseguiste em ${g.moves} jogadas!", lowerIsBetter = true)
            }
            is MemoryGame.Event.Match -> {
                haptic(Haptic.CONFIRM)
                drawMemory()
            }
            MemoryGame.Event.Revealed -> drawMemory()
        }
        if (!finished) status = "Jogadas: ${g.moves} · pares: ${g.matched.size / 2}/${g.pairs}"
    }

    private fun tapSequence(id: Int) {
        val g = sequence ?: return
        val r = g.input(id)
        job?.cancel()
        job = scope.launch {
            drawSequence(id)
            delay(160)
            drawSequence(null)
        }
        when (r) {
            SequenceGame.Result.Correct -> haptic(Haptic.TAP)
            SequenceGame.Result.RoundComplete -> {
                haptic(Haptic.CONFIRM)
                score = g.sequence.size
                status = "Boa! Próxima ronda"
                g.extend()
                job = scope.launch {
                    delay(500)
                    playSequence()
                }
            }
            SequenceGame.Result.Wrong -> {
                haptic(Haptic.REJECT)
                acceptInput = false
                finish(g.score, "Falhaste! Chegaste a ${g.score}")
            }
        }
    }

    private fun finish(result: Int, message: String, lowerIsBetter: Boolean = false) {
        finished = true
        val previous = prefs.getInt(bestKey(kind), 0)
        val record = if (lowerIsBetter) previous == 0 || result < previous else result > previous
        if (record && result > 0) {
            prefs.edit().putInt(bestKey(kind), result).apply()
            best = result
            status = "$message Novo recorde!"
        } else {
            status = message
        }
    }

    companion object {
        const val MIN_HIVES = 4

        fun bestKey(kind: GameKind) = "best_" + kind.name.lowercase()

        private val SYMBOLS = listOf(Glyph.NOTE, Glyph.PLAY, Glyph.PLUS, Glyph.SEARCH, Glyph.GEAR, Glyph.EDIT, Glyph.ALERT, Glyph.CLOSE, Glyph.NEXT, Glyph.PREVIOUS, Glyph.PAUSE)
        private val SYMBOL_COLORS = DefaultConfig.PALETTE + listOf(0xFFFFFFFF, 0xFF8D6E63)
    }
}
