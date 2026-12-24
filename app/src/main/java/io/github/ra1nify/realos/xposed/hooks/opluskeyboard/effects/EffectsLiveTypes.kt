package io.github.ra1nify.realos.xposed.hooks.opluskeyboard.effects

import io.github.ra1nify.realos.opluskeyboard.OplusLiveConfig
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Parsed effect types of the current [OplusLiveConfig] snapshot.
 *
 * The snapshot carries raw key strings (app side); the enums live in this hooks-layer
 * package, so parsing is hoisted to publish time here instead of running string lookups
 * on every touch. Falls back to null until the first snapshot is seen.
 */
object EffectsLiveTypes {

    data class Parsed(
        val board: BoardEffectType,
        val key: KeyEffectType,
        val motion: MotionEffectType,
        val preset: EffectColorPreset
    )

    @Volatile
    private var parsed: Parsed? = null

    private val subscribed = AtomicBoolean(false)

    fun current(): Parsed? = parsed

    fun ensureSubscribed() {
        if (!subscribed.compareAndSet(false, true)) return
        OplusLiveConfig.subscribe { _, new -> parsed = parse(new) }
        OplusLiveConfig.current()?.let { parsed = parse(it) }
    }

    private fun parse(snapshot: OplusLiveConfig.Snapshot): Parsed = Parsed(
        board = BoardEffectType.fromKey(snapshot.effectsBoard),
        key = KeyEffectType.fromKey(snapshot.effectsKey),
        motion = MotionEffectType.fromKey(snapshot.effectsMotion),
        preset = EffectColorPreset.fromKey(snapshot.effectsColorPreset)
    )
}
