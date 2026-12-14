package com.hexa.core.games

import kotlin.random.Random

enum class GameKind(val title: String, val description: String) {
    MEMORY("Memória", "Vira as colmeias aos pares e encontra os símbolos iguais com o menor número de jogadas."),
    SEQUENCE("Sequência", "As colmeias acendem por uma ordem; repete-a. A cada ronda a sequência cresce."),
    HUNT("Caça à colmeia", "Toca na colmeia acesa antes que se apague. 30 segundos, o mais rápido possível."),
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

/** "Simon": repeat a growing sequence of hives. */
class SequenceGame(private val hives: List<Int>, private val random: Random = Random.Default) {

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
        if (sequence[position] != hive) return Result.Wrong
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
