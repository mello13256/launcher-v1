package com.hexa.core

import com.hexa.core.games.HuntGame
import com.hexa.core.games.MemoryGame
import com.hexa.core.games.SequenceGame
import com.hexa.core.model.LauncherConfig
import com.hexa.core.persist.ConfigCodec
import com.hexa.core.presets.Preset
import com.hexa.core.presets.PresetList
import com.hexa.core.security.LockThrottle
import com.hexa.core.security.PatternEntry
import com.hexa.core.security.PatternLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NewFeaturesTest {

    @Test
    fun patternIsHashedAndRepeatedTapsCountSeparately() {
        val cfg = PatternLock.create(listOf(3, 3, 7, 1))
        assertFalse(cfg.hash.contains("3,3"))
        assertEquals(4, cfg.length)
        assertTrue(PatternLock.matches(cfg, listOf(3, 3, 7, 1)))
        // A "double tap" is just two taps of the same hive: three taps are not the pattern.
        assertFalse(PatternLock.matches(cfg, listOf(3, 7, 1)))
        assertFalse(PatternLock.matches(cfg, listOf(3, 7, 7, 1)))
        // Same pattern, different salt, different hash.
        assertNotEquals(cfg.hash, PatternLock.create(listOf(3, 3, 7, 1)).hash)
    }

    @Test
    fun entryJudgesAtTheLastTapAndStartsOverAfterAMistake() {
        val e = PatternEntry(PatternLock.create(listOf(1, 2, 2)))
        assertEquals(PatternEntry.Result.Continue, e.tap(1))
        assertEquals(PatternEntry.Result.Continue, e.tap(2))
        assertEquals(PatternEntry.Result.Wrong, e.tap(5))
        assertEquals(0, e.count)
        e.tap(1); e.tap(2)
        assertEquals(PatternEntry.Result.Unlocked, e.tap(2))
    }

    @Test
    fun throttleWaitsAfterRepeatedFailures() {
        val t = LockThrottle(maxFailures = 3)
        repeat(2) { t.fail(1000) }
        assertEquals(0, t.waitMs(1000))
        t.fail(1000)
        assertEquals(30_000, t.waitMs(1000))
        t.succeed()
        assertEquals(0, t.waitMs(1000))
    }

    @Test
    fun memoryGameFindsPairs() {
        val g = MemoryGame((0 until 15).toList(), Random(4))
        assertEquals(14, g.playing.size)
        val bySymbol = g.symbols.entries.groupBy({ it.value }, { it.key })
        assertTrue(bySymbol.values.all { it.size == 2 })
        // A mismatch first.
        val (a, _) = bySymbol.getValue(0)
        val other = bySymbol.getValue(1).first()
        g.tap(a)
        assertTrue(g.tap(other) is MemoryGame.Event.Mismatch)
        g.hideMismatch()
        var last: MemoryGame.Event = MemoryGame.Event.Ignored
        for ((_, pair) in bySymbol) {
            g.tap(pair[0])
            last = g.tap(pair[1])
        }
        assertEquals(MemoryGame.Event.Won, last)
        assertEquals(g.pairs + 1, g.moves)
        assertEquals(MemoryGame.Event.Ignored, g.tap(a))
    }

    @Test
    fun sequenceGameGrowsAndStopsOnAMistake() {
        val g = SequenceGame(listOf(1, 2, 3, 4), Random(1))
        assertEquals(1, g.sequence.size)
        assertEquals(SequenceGame.Result.RoundComplete, g.input(g.sequence[0]))
        g.extend()
        assertEquals(SequenceGame.Result.Correct, g.input(g.sequence[0]))
        val wrong = listOf(1, 2, 3, 4).first { it != g.sequence[1] }
        assertEquals(SequenceGame.Result.Wrong, g.input(wrong))
        assertEquals(1, g.score)
    }

    @Test
    fun huntGameNeverRepeatsTheLitHiveAndSpeedsUp() {
        val g = HuntGame(listOf(1, 2, 3), Random(2))
        var prev = g.spawn()
        val slow = g.litMs()
        repeat(20) {
            assertTrue(g.tap(prev))
            val next = g.spawn()
            assertNotEquals(prev, next)
            prev = next
        }
        assertFalse(g.tap(if (prev == 1) 2 else 1))
        assertEquals(20, g.score)
        assertEquals(1, g.misses)
        assertTrue(g.litMs() < slow)
    }

    @Test
    fun presetsRoundTrip() {
        val list = PresetList().add(Preset("p1", "Trabalho", 1, config = LauncherConfig())).rename("p1", "Escritório")
        val json = ConfigCodec.json.encodeToString(PresetList.serializer(), list)
        val back = ConfigCodec.json.decodeFromString(PresetList.serializer(), json)
        assertEquals("Escritório", back.presets.single().name)
        assertTrue(back.remove("p1").presets.isEmpty())
    }
}
