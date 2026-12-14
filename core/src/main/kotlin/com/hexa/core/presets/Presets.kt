package com.hexa.core.presets

import com.hexa.core.model.LauncherConfig
import kotlinx.serialization.Serializable

/** A saved look of the whole launcher (hives, positions, combinations and settings). */
@Serializable
data class Preset(
    val id: String,
    val name: String,
    val createdAt: Long = 0,
    /** Colour of the preset's hexagon in the presets tab. */
    val color: Long = 0xFF7C4DFF,
    val config: LauncherConfig,
)

@Serializable
data class PresetList(val presets: List<Preset> = emptyList()) {
    fun add(p: Preset) = copy(presets = presets + p)
    fun remove(id: String) = copy(presets = presets.filter { it.id != id })
    fun rename(id: String, name: String) = copy(presets = presets.map { if (it.id == id) it.copy(name = name) else it })

    companion object {
        const val MAX = 30
    }
}
