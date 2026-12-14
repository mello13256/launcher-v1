package com.hexa.core.security

import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Optional second step after the phone is unlocked: a sequence of taps on hives. Only a salted
 * hash of the sequence is stored. Every tap counts on its own: two quick taps on the same hive are
 * two entries of that hive, never a special "double tap".
 */
@Serializable
data class SecurityConfig(
    val enabled: Boolean = false,
    val salt: String = "",
    val hash: String = "",
    /** Number of taps in the pattern (known so the check happens exactly at the last tap). */
    val length: Int = 0,
    /** Lock again every time the screen turns off. */
    val lockOnScreenOff: Boolean = true,
)

object PatternLock {
    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 12

    fun create(sequence: List<Int>, random: SecureRandom = SecureRandom()): SecurityConfig {
        require(sequence.size in MIN_LENGTH..MAX_LENGTH)
        val bytes = ByteArray(16).also(random::nextBytes)
        val salt = bytes.joinToString("") { "%02x".format(it) }
        return SecurityConfig(enabled = true, salt = salt, hash = hash(salt, sequence), length = sequence.size)
    }

    fun matches(config: SecurityConfig, sequence: List<Int>): Boolean =
        config.enabled && sequence.size == config.length && MessageDigest.isEqual(
            hash(config.salt, sequence).toByteArray(),
            config.hash.toByteArray(),
        )

    private fun hash(salt: String, sequence: List<Int>): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt.toByteArray())
        md.update(sequence.joinToString(",").toByteArray())
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Collects taps while the home screen is locked and judges them at the pattern's length. */
class PatternEntry(private val config: SecurityConfig) {

    sealed interface Result {
        data object Continue : Result
        data object Unlocked : Result
        data object Wrong : Result
    }

    private val taps = ArrayList<Int>()
    val count: Int get() = taps.size

    fun tap(hiveId: Int): Result {
        taps += hiveId
        if (taps.size < config.length) return Result.Continue
        val ok = PatternLock.matches(config, taps)
        taps.clear()
        return if (ok) Result.Unlocked else Result.Wrong
    }

    fun reset() = taps.clear()
}

/** Slows guessing down: after [maxFailures] wrong patterns, waits grow up to five minutes. */
class LockThrottle(private val maxFailures: Int = 5) {
    var failures = 0
        private set
    private var blockedUntil = 0L

    fun fail(now: Long) {
        failures++
        if (failures >= maxFailures) {
            val step = (failures - maxFailures).coerceAtMost(4)
            blockedUntil = now + 30_000L * (1L shl step).coerceAtMost(10L)
        }
    }

    fun succeed() {
        failures = 0
        blockedUntil = 0L
    }

    /** Milliseconds left before another attempt is accepted (0 when allowed). */
    fun waitMs(now: Long): Long = (blockedUntil - now).coerceAtLeast(0L)
}
