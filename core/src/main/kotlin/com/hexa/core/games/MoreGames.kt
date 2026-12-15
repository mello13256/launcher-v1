package com.hexa.core.games

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.random.Random

/** Numbers 1..n on the hives: tap them in order. */
class OrderGame(hives: List<Int>, random: Random = Random.Default) {
    val numbers: Map<Int, Int>
    val count: Int
    var next = 1
        private set

    init {
        require(hives.size >= 4)
        val playing = hives.shuffled(random).take(25)
        count = playing.size
        numbers = playing.mapIndexed { i, h -> h to i + 1 }.toMap()
    }

    val done: Boolean get() = next > count

    /** True when [hive] holds the next number. */
    fun tap(hive: Int): Boolean {
        if (done || numbers[hive] != next) return false
        next++
        return true
    }
}

/** Bees and wasps appear on the hives: tap the bees, never the wasps. */
class WaspGame(private val hives: List<Int>, private val random: Random = Random.Default) {
    enum class Kind { BEE, WASP }
    enum class Hit { BEE, WASP, NOTHING }

    /** What is on each hive right now. */
    val active = LinkedHashMap<Int, Kind>()
    var score = 0
        private set
    var lives = 3
        private set
    val over: Boolean get() = lives <= 0

    init {
        require(hives.size >= 4)
    }

    /** Puts a bee or a wasp on a free hive. */
    fun spawn(): Int? {
        val free = hives.filter { it !in active }
        if (free.isEmpty()) return null
        val h = free[random.nextInt(free.size)]
        active[h] = if (random.nextFloat() < 0.68f) Kind.BEE else Kind.WASP
        return h
    }

    fun expire(hive: Int) {
        active.remove(hive)
    }

    fun tap(hive: Int): Hit = when (active.remove(hive)) {
        Kind.BEE -> Hit.BEE.also { score++ }
        Kind.WASP -> Hit.WASP.also { lives-- }
        null -> Hit.NOTHING
    }

    /** How long a bee or wasp stays, shorter as the score grows. */
    fun stayMs(): Long = (1500L - score * 30L).coerceAtLeast(650L)
}

/** All hives share one colour except one, a little different. The difference shrinks. */
class OddGame(private val hives: List<Int>, private val random: Random = Random.Default) {
    var level = 0
        private set
    var odd: Int = hives.first()
        private set
    var baseColor = 0L
        private set
    var oddColor = 0L
        private set

    init {
        require(hives.size >= 3)
        round()
    }

    /** Brightness difference between the odd hive and the rest at the current level. */
    fun difference(): Float = max(0.035f, 0.42f * 0.86f.pow(level))

    private fun round() {
        val hue = random.nextFloat() * 360f
        val sat = 0.55f + random.nextFloat() * 0.3f
        val value = 0.55f + random.nextFloat() * 0.15f
        baseColor = Colors.hsv(hue, sat, value)
        oddColor = Colors.hsv(hue, sat, (value + difference()).coerceAtMost(1f))
        var next: Int
        do {
            next = hives[random.nextInt(hives.size)]
        } while (next == odd && hives.size > 1 && level > 0)
        odd = next
    }

    /** True on the odd hive (next round starts); false ends the game. */
    fun tap(hive: Int): Boolean {
        if (hive != odd) return false
        level++
        round()
        return true
    }
}

/** "Lights out" on touching hives: a tap toggles a hive and its neighbours. */
class LightsGame(
    hives: List<Int>,
    private val neighbours: Map<Int, Set<Int>>,
    random: Random = Random.Default,
) {
    val playing: List<Int> = hives
    val lit = HashSet<Int>()
    var moves = 0
        private set

    init {
        require(hives.size >= 4)
        // Start from all off and press a few hives: always solvable.
        do {
            lit.clear()
            val presses = hives.shuffled(random).take((3 + random.nextInt(4)).coerceAtMost(hives.size))
            for (h in presses) toggle(h)
        } while (lit.isEmpty())
    }

    val won: Boolean get() = lit.isEmpty()

    private fun toggle(hive: Int) {
        for (h in setOf(hive) + (neighbours[hive].orEmpty().filter { it in playing })) {
            if (!lit.add(h)) lit.remove(h)
        }
    }

    fun press(hive: Int) {
        if (hive !in playing || won) return
        toggle(hive)
        moves++
    }
}

/** Reaction time: [rounds] hives light up one after another, after a random wait. */
class ReactionGame(private val hives: List<Int>, private val random: Random = Random.Default, val rounds: Int = 5) {
    val times = ArrayList<Long>()
    var falseStarts = 0
        private set

    init {
        require(hives.isNotEmpty())
    }

    val done: Boolean get() = times.size >= rounds

    fun nextHive(): Int = hives[random.nextInt(hives.size)]

    fun waitMs(): Long = 900L + random.nextLong(2100L)

    fun record(ms: Long) {
        times += ms
    }

    /** A tap before the hive lit up costs 300 ms on the result. */
    fun falseStart() {
        falseStarts++
    }

    /** Average reaction time, false starts included. */
    fun result(): Long = if (times.isEmpty()) 0 else (times.sum() + falseStarts * 300L) / times.size
}

/** Numbers that add up to 10 in pairs: clear the board. */
class TenGame(hives: List<Int>, random: Random = Random.Default) {
    sealed interface Event {
        data object Selected : Event
        data object Deselected : Event
        data class Cleared(val a: Int, val b: Int) : Event
        data object Mismatch : Event
        data object Won : Event
        data object Ignored : Event
    }

    val numbers: Map<Int, Int>
    val cleared = HashSet<Int>()
    var selected: Int? = null
        private set

    init {
        require(hives.size >= 4)
        val playing = hives.shuffled(random).take(((hives.size / 2) * 2).coerceAtMost(24))
        val values = (0 until playing.size / 2).flatMap { val a = 1 + random.nextInt(9); listOf(a, 10 - a) }.shuffled(random)
        numbers = playing.zip(values).toMap()
    }

    val won: Boolean get() = cleared.size == numbers.size

    fun tap(hive: Int): Event {
        val n = numbers[hive] ?: return Event.Ignored
        if (hive in cleared || won) return Event.Ignored
        val sel = selected
        return when {
            sel == null -> Event.Selected.also { selected = hive }
            sel == hive -> Event.Deselected.also { selected = null }
            numbers.getValue(sel) + n == 10 -> {
                cleared += sel
                cleared += hive
                selected = null
                if (won) Event.Won else Event.Cleared(sel, hive)
            }
            else -> Event.Mismatch.also { selected = null }
        }
    }
}

/** Flood fill: spread the colour of the marked hive until every connected hive has one colour. */
class FloodGame(
    hives: List<Int>,
    private val neighbours: Map<Int, Set<Int>>,
    random: Random = Random.Default,
    val colors: Int = 5,
) {
    /** The marked hive the colour spreads from. */
    val origin: Int = hives.first()

    /** Hives connected to [origin]; the others are out of play. */
    val playing: Set<Int>
    val color = HashMap<Int, Int>()
    var moves = 0
        private set

    init {
        val seen = LinkedHashSet<Int>()
        val queue = ArrayDeque(listOf(origin))
        while (queue.isNotEmpty()) {
            val h = queue.removeFirst()
            if (!seen.add(h)) continue
            neighbours[h].orEmpty().filter { it in hives && it !in seen }.forEach { queue += it }
        }
        playing = seen
        for (h in playing) color[h] = random.nextInt(colors)
        // Never start already finished.
        if (playing.size > 1 && won) color[playing.last()] = (color.getValue(origin) + 1) % colors
    }

    /** Hives that already share the origin's colour and touch it. */
    fun region(): Set<Int> {
        val c = color.getValue(origin)
        val seen = HashSet<Int>()
        val queue = ArrayDeque(listOf(origin))
        while (queue.isNotEmpty()) {
            val h = queue.removeFirst()
            if (!seen.add(h)) continue
            neighbours[h].orEmpty().filter { it in playing && it !in seen && color[it] == c }.forEach { queue += it }
        }
        return seen
    }

    val won: Boolean get() = playing.all { color[it] == color[origin] }

    /** Spreads the colour of [hive]. False when it changes nothing. */
    fun pick(hive: Int): Boolean {
        val c = color[hive] ?: return false
        if (won || c == color.getValue(origin)) return false
        for (h in region()) color[h] = c
        moves++
        return true
    }

    /** A reasonable number of moves for this board. */
    fun par(): Int = max(4, playing.size / 2)
}

/** A sum or product with the answer on one hive and wrong answers on others. */
class MathGame(private val hives: List<Int>, private val random: Random = Random.Default) {
    var question = ""
        private set
    var answer = 0
        private set
    var options: Map<Int, Int> = emptyMap()
        private set
    var score = 0
        private set

    init {
        require(hives.size >= 3)
        next()
    }

    fun next() {
        when (random.nextInt(3)) {
            0 -> {
                val a = 2 + random.nextInt(48)
                val b = 2 + random.nextInt(48)
                question = "$a + $b"
                answer = a + b
            }
            1 -> {
                val a = 10 + random.nextInt(60)
                val b = 1 + random.nextInt(a - 1)
                question = "$a − $b"
                answer = a - b
            }
            else -> {
                val a = 2 + random.nextInt(9)
                val b = 2 + random.nextInt(9)
                question = "$a × $b"
                answer = a * b
            }
        }
        val playing = hives.shuffled(random).take(12)
        val values = LinkedHashSet<Int>()
        values += answer
        while (values.size < playing.size) {
            val off = (1 + random.nextInt(12)) * if (random.nextBoolean()) 1 else -1
            val v = answer + off
            if (v >= 0) values += v
        }
        options = playing.zip(values.toList().shuffled(random)).toMap()
    }

    /** True on the right answer (a new question follows). */
    fun tap(hive: Int): Boolean {
        val v = options[hive] ?: return false
        if (v != answer) return false
        score++
        next()
        return true
    }

    fun isAnswer(hive: Int) = options[hive] == answer && hive in options
}

/** Some hives light up for a moment: tap the same ones, in any order. */
class PatternGame(private val hives: List<Int>, private val random: Random = Random.Default) {
    enum class Result { FOUND, LEVEL_UP, WRONG, IGNORED }

    var level = 1
        private set
    var target: Set<Int> = emptySet()
        private set
    val found = HashSet<Int>()

    init {
        require(hives.size >= 4)
        newRound()
    }

    /** Hives lit this round: two more than the level, never all of them. */
    fun size(): Int = (level + 2).coerceAtMost(hives.size - 1)

    fun newRound() {
        found.clear()
        target = hives.shuffled(random).take(size()).toSet()
    }

    fun tap(hive: Int): Result {
        if (hive in found) return Result.IGNORED
        if (hive !in target) return Result.WRONG
        found += hive
        if (found.size < target.size) return Result.FOUND
        level++
        newRound()
        return Result.LEVEL_UP
    }

    /** Levels completed. */
    val score: Int get() = level - 1
}

/** Colour helpers for games (ARGB longs, like the rest of the configuration). */
object Colors {
    fun hsv(h: Float, s: Float, v: Float): Long {
        val hh = ((h % 360f) + 360f) % 360f / 60f
        val c = v * s
        val x = c * (1f - abs(hh % 2f - 1f))
        val (r, g, b) = when (hh.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = v - c
        fun ch(f: Float) = ((f + m) * 255f).toInt().coerceIn(0, 255).toLong()
        return (0xFFL shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}
