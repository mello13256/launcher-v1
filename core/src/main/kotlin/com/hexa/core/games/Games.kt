package com.hexa.core.games

import kotlin.random.Random

/**
 * The games played on the home hives. [unit] names the score; when [lowerIsBetter] the best score
 * is the smallest (moves, time). [needsNeighbours]: the game spreads across touching hives.
 */
enum class GameKind(
    val title: String,
    val description: String,
    val unit: String,
    val lowerIsBetter: Boolean = false,
    val needsNeighbours: Boolean = false,
) {
    MEMORY("Memória", "Vira as colmeias aos pares e encontra os símbolos iguais com o menor número de jogadas.", "jogadas", lowerIsBetter = true),
    SEQUENCE("Sequência", "As colmeias acendem por uma ordem; repete-a. A cada ronda a sequência cresce.", "pontos"),
    HUNT("Caça à colmeia", "Toca na colmeia acesa antes que se apague. 30 segundos, o mais rápido possível.", "pontos"),
    ORDER("Por ordem", "Os números estão espalhados pelas colmeias. Toca-os do 1 em diante, o mais depressa possível.", "ms", lowerIsBetter = true),
    WASPS("Abelhas e vespas", "Toca nas abelhas amarelas e foge das vespas vermelhas. Três vespas e acabou.", "abelhas"),
    ODD("A diferente", "Todas as colmeias têm a mesma cor menos uma. Encontra-a: a diferença diminui a cada acerto.", "nível"),
    LIGHTS("Luzes", "Tocar numa colmeia troca-a e às vizinhas entre acesa e apagada. Apaga todas.", "jogadas", lowerIsBetter = true, needsNeighbours = true),
    REACTION("Reflexo", "Espera que uma colmeia acenda e toca-lhe logo. Cinco rondas; conta a média.", "ms", lowerIsBetter = true),
    TEN("Soma 10", "Junta pares de colmeias cujos números somem 10 até não sobrar nenhuma.", "ms", lowerIsBetter = true),
    REVERSE("Ao contrário", "Como a Sequência, mas repetes as colmeias pela ordem inversa.", "pontos"),
    FLOOD("Inundação", "Toca numa cor para a espalhar a partir da colmeia marcada. Pinta tudo com poucas jogadas.", "jogadas", lowerIsBetter = true, needsNeighbours = true),
    MATH("Conta certa", "Resolve a conta: a resposta está numa das colmeias. 45 segundos.", "pontos"),
    PATTERN("Padrão", "Algumas colmeias acendem por instantes. Toca nas mesmas, por qualquer ordem. Cada nível acende mais uma.", "nível"),
}

/** Pairs of hidden symbols on the hives. Uses an even number of hives (at most 16 pairs). */
class MemoryGame(hives: List<Int>, random: Random = Random.Default) {

    sealed interface Event {
        data object Revealed : Event
        data class Match(val a: Int, val b: Int) : Event
        /** Two different symbols are face up; call [hideMismatch] after showing them. */
        data class Mismatch(val a: Int, val b: Int) : Event
        data object Won : Event
        data object Ignored : Event
    }

    val playing: List<Int> = hives.take((hives.size / 2) * 2).take(32)
    /** Symbol index (0 until pairs) of each playing hive. */
    val symbols: Map<Int, Int>
    val pairs: Int get() = playing.size / 2

    val faceUp = LinkedHashSet<Int>()
    val matched = HashSet<Int>()
    var moves = 0
        private set
    private var pendingMismatch: Pair<Int, Int>? = null

    init {
        require(playing.size >= 4) { "São precisas pelo menos 4 colmeias" }
        val deck = (0 until pairs).flatMap { listOf(it, it) }.shuffled(random)
        symbols = playing.zip(deck).toMap()
    }

    val won: Boolean get() = matched.size == playing.size

    fun tap(hive: Int): Event {
        if (hive !in symbols || hive in matched || hive in faceUp || won) return Event.Ignored
        if (pendingMismatch != null) hideMismatch()
        faceUp += hive
        if (faceUp.size < 2) return Event.Revealed
        moves++
        val (a, b) = faceUp.toList()
        return if (symbols[a] == symbols[b]) {
            matched += a
            matched += b
            faceUp.clear()
            if (won) Event.Won else Event.Match(a, b)
        } else {
            pendingMismatch = a to b
            Event.Mismatch(a, b)
        }
    }

    fun hideMismatch() {
        pendingMismatch = null
        faceUp.clear()
    }
}

/** "Simon": repeat a growing sequence of hives (backwards when [reversed]). */
class SequenceGame(private val hives: List<Int>, private val random: Random = Random.Default, val reversed: Boolean = false) {

    sealed interface Result {
        data object Correct : Result
        /** The whole sequence was repeated; [extend] starts the next round. */
        data object RoundComplete : Result
        data object Wrong : Result
    }

    val sequence = ArrayList<Int>()
    private var position = 0
    val score: Int get() = (sequence.size - 1).coerceAtLeast(0)

    init {
        require(hives.size >= 2)
        extend()
    }

    fun extend() {
        sequence += hives[random.nextInt(hives.size)]
        position = 0
    }

    fun input(hive: Int): Result {
        val expected = if (reversed) sequence[sequence.size - 1 - position] else sequence[position]
        if (expected != hive) return Result.Wrong
        position++
        return if (position == sequence.size) Result.RoundComplete else Result.Correct
    }
}

/** Whack-a-mole on hives: one lit hive at a time, faster as the score grows. */
class HuntGame(private val hives: List<Int>, private val random: Random = Random.Default) {
    var lit: Int? = null
        private set
    var score = 0
        private set
    var misses = 0
        private set

    init {
        require(hives.size >= 2)
    }

    private var previous: Int? = null

    /** Lights another hive (never the same twice in a row). */
    fun spawn(): Int {
        var next: Int
        do {
            next = hives[random.nextInt(hives.size)]
        } while (next == previous)
        lit = next
        previous = next
        return next
    }

    /** How long the next hive stays lit, shorter as the score grows. */
    fun litMs(): Long = (1100L - score * 35L).coerceAtLeast(420L)

    /** True on a hit (the lit hive goes out). */
    fun tap(hive: Int): Boolean {
        if (hive == lit) {
            score++
            lit = null
            return true
        }
        misses++
        return false
    }

    fun expire() {
        lit = null
    }
}
