package com.hexa.core.games

import com.hexa.core.layout.Placement
import com.hexa.core.model.LauncherConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MoreGamesTest {

    private val config = LauncherConfig()
    private val hives = config.hives.map { it.id }
    private val neighbours = Placement.neighbours(config)

    @Test
    fun thereAreThirteenGames() {
        assertEquals(13, GameKind.entries.size)
        assertEquals(GameKind.entries.size, GameKind.entries.map { it.title }.toSet().size)
    }

    @Test
    fun orderGoesOneByOne() {
        val g = OrderGame(hives, Random(1))
        val byNumber = g.numbers.entries.associate { (h, n) -> n to h }
        assertFalse(g.tap(byNumber.getValue(2)))
        for (n in 1..g.count) assertTrue(g.tap(byNumber.getValue(n)))
        assertTrue(g.done)
    }

    @Test
    fun waspsCostLivesAndBeesScore() {
        val g = WaspGame(hives, Random(3))
        var guard = 0
        // Tap five bees, letting wasps go by.
        while (g.score < 5 && guard++ < 500) {
            val h = g.spawn() ?: break
            if (g.active[h] == WaspGame.Kind.BEE) assertEquals(WaspGame.Hit.BEE, g.tap(h)) else g.expire(h)
        }
        assertEquals(5, g.score)
        assertEquals(3, g.lives)
        // Then tap only wasps: three and it is over.
        while (!g.over && guard++ < 1000) {
            val h = g.spawn() ?: break
            if (g.active[h] == WaspGame.Kind.WASP) assertEquals(WaspGame.Hit.WASP, g.tap(h)) else g.expire(h)
        }
        assertTrue(g.over)
        assertEquals(WaspGame.Hit.NOTHING, g.tap(-1))
    }

    @Test
    fun theOddHiveGetsHarderToSpot() {
        val g = OddGame(hives, Random(5))
        val first = g.difference()
        assertNotEquals(g.baseColor, g.oddColor)
        assertFalse(g.tap(hives.first { it != g.odd }))
        repeat(10) { assertTrue(g.tap(g.odd)) }
        assertEquals(10, g.level)
        assertTrue(g.difference() < first)
    }

    @Test
    fun lightsCanAlwaysBeSolved() {
        val g = LightsGame(hives, neighbours, Random(11))
        assertFalse(g.won)
        // Solve it like a player who knows the trick: Gaussian elimination over GF(2).
        val ids = g.playing
        val n = ids.size
        val rows = Array(n) { i ->
            BooleanArray(n + 1).also { row ->
                for (j in 0 until n) {
                    val hj = ids[j]
                    row[j] = ids[i] == hj || ids[i] in neighbours[hj].orEmpty()
                }
                row[n] = ids[i] in g.lit
            }
        }
        var r = 0
        val pivotCol = IntArray(n) { -1 }
        for (c in 0 until n) {
            val p = (r until n).firstOrNull { rows[it][c] } ?: continue
            val t = rows[p]; rows[p] = rows[r]; rows[r] = t
            for (i in 0 until n) if (i != r && rows[i][c]) for (k in 0..n) rows[i][k] = rows[i][k] xor rows[r][k]
            pivotCol[r] = c
            r++
        }
        for (i in 0 until r) if (rows[i][n]) g.press(ids[pivotCol[i]])
        assertTrue(g.won)
    }

    @Test
    fun reactionAveragesAndPenalisesFalseStarts() {
        val g = ReactionGame(hives, Random(2), rounds = 3)
        g.record(200); g.record(300); g.falseStart(); g.record(400)
        assertTrue(g.done)
        assertEquals((900 + 300) / 3L, g.result())
    }

    @Test
    fun tenClearsPairsThatAddUpToTen() {
        val g = TenGame(hives, Random(4))
        assertEquals(0, g.numbers.size % 2)
        var guard = 0
        while (!g.won && guard++ < 200) {
            val left = g.numbers.keys.filter { it !in g.cleared }
            val a = left.first()
            val b = left.first { it != a && g.numbers.getValue(it) + g.numbers.getValue(a) == 10 }
            assertEquals(TenGame.Event.Selected, g.tap(a))
            val e = g.tap(b)
            assertTrue(e is TenGame.Event.Cleared || e == TenGame.Event.Won)
        }
        assertTrue(g.won)
    }

    @Test
    fun reverseSequenceIsRepeatedBackwards() {
        val g = SequenceGame(hives, Random(8), reversed = true)
        g.extend()
        g.extend()
        val seq = g.sequence.toList()
        for (h in seq.reversed().dropLast(1)) assertEquals(SequenceGame.Result.Correct, g.input(h))
        assertEquals(SequenceGame.Result.RoundComplete, g.input(seq.first()))
    }

    @Test
    fun floodFillsTheConnectedHives() {
        val g = FloodGame(hives, neighbours, Random(6))
        assertEquals(hives.size, g.playing.size)
        assertFalse(g.won)
        var guard = 0
        while (!g.won && guard++ < 200) {
            // Pick the colour of any hive touching the region that differs.
            val region = g.region()
            val edge = region.flatMap { neighbours.getValue(it) }.first { it !in region }
            assertTrue(g.pick(edge))
        }
        assertTrue(g.won)
        assertFalse(g.pick(g.origin))
    }

    @Test
    fun mathHasOneRightAnswer() {
        val g = MathGame(hives, Random(9))
        repeat(20) {
            assertEquals(1, g.options.values.count { it == g.answer })
            val wrong = g.options.entries.first { it.value != g.answer }.key
            assertFalse(g.tap(wrong))
            val right = g.options.entries.first { it.value == g.answer }.key
            assertTrue(g.tap(right))
        }
        assertEquals(20, g.score)
    }

    @Test
    fun patternGrowsEachLevel() {
        val g = PatternGame(hives, Random(10))
        assertEquals(3, g.target.size)
        g.target.toList().forEachIndexed { i, h ->
            assertEquals(if (i == 2) PatternGame.Result.LEVEL_UP else PatternGame.Result.FOUND, g.tap(h))
        }
        assertEquals(4, g.target.size)
        assertEquals(PatternGame.Result.WRONG, g.tap(hives.first { it !in g.target }))
    }

    @Test
    fun hsvMakesOpaqueColours() {
        assertEquals(0xFFFF0000, Colors.hsv(0f, 1f, 1f))
        assertEquals(0xFF00FF00, Colors.hsv(120f, 1f, 1f))
    }
}
