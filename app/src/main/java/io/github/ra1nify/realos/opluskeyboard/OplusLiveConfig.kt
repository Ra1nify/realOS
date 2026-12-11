package io.github.ra1nify.realos.opluskeyboard

import android.content.Context
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Live-configuration channel for the keyboard scope (IME process only).
 *
 * One immutable snapshot of every locally-written parameter that must take
 * effect without an IME restart. Writers publish through [update] (prefs
 * setters and slider drags); consumers either subscribe for synchronous
 * application (liquid glass) or pull [current] at their existing callback
 * entry points. A publish with an equal snapshot is a no-op, so debounced
 * persists landing after an immediate publish cost nothing.
 *
 * Remote master switches are deliberately not part of the snapshot: they
 * live in [OplusInputConfig]'s cached snapshot, which already owns the
 * broadcast/TTL refresh contract.
 */
object OplusLiveConfig {

    data class Snapshot(
        val blurRadius: Int,
        val cornerRadiusDp: Int,
        val keyAlpha: Float,
        val lightMaskAlpha: Float,
        val darkMaskAlpha: Float,
        val lightMaskColor: String,
        val darkMaskColor: String,
        val bypassAllLimits: Boolean,
        val effectsBoard: String,
        val effectsKey: String,
        val effectsMotion: String,
        val effectsColorPreset: String,
        val effectsCustomPalette: List<Int>,
        val effectsAlphaRatio: Float,
        val effectsRangeRatio: Float,
        val effectsSpeedRatio: Float,
        val footPrintIcon: String,
        val keyboardSoundEnabled: Boolean,
        val keyboardSoundStyle: String,
        val keyboardSoundVolume: Float,
        val autofillEnabled: Boolean,
        val autofillButtonEnabled: Boolean
    )

    @Volatile
    private var currentSnapshot: Snapshot? = null

    @Volatile
    private var currentVersion: Int = 0

    private val lock = Any()

    private val listeners = CopyOnWriteArrayList<(Snapshot?, Snapshot) -> Unit>()

    fun current(): Snapshot? = currentSnapshot

    fun version(): Int = currentVersion

    fun subscribe(listener: (Snapshot?, Snapshot) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun unsubscribe(listener: (Snapshot?, Snapshot) -> Unit) {
        listeners.remove(listener)
    }

    /** Publishes a transformed snapshot; no-op until [ensureInitialized] ran in this process. */
    fun update(transform: (Snapshot) -> Snapshot) {
        val old: Snapshot?
        val new: Snapshot
        synchronized(lock) {
            val cur = currentSnapshot ?: return
            val next = transform(cur)
            if (next == cur) return
            currentSnapshot = next
            currentVersion++
            old = cur
            new = next
        }
        notifyListeners(old, new)
    }

    /** Builds the first snapshot from prefs; later calls keep the live one. */
    fun ensureInitialized(context: Context) {
        if (currentSnapshot == null) refreshLocal(context)
    }

    /** Rebuilds the local section from prefs and publishes it when changed. */
    fun refreshLocal(context: Context) {
        val rebuilt = readLocal(context)
        val old: Snapshot?
        synchronized(lock) {
            val cur = currentSnapshot
            if (rebuilt == cur) return
            currentSnapshot = rebuilt
            currentVersion++
            old = cur
        }
        notifyListeners(old, rebuilt)
    }

    private fun notifyListeners(old: Snapshot?, new: Snapshot) {
        for (listener in listeners) {
            runCatching { listener(old, new) }
        }
    }

    private fun readLocal(context: Context): Snapshot = Snapshot(
        blurRadius = OplusInputPrefs.getBlurRadius(context),
        cornerRadiusDp = OplusInputPrefs.getCornerRadius(context),
        keyAlpha = OplusInputPrefs.getKeyAlpha(context),
        lightMaskAlpha = OplusInputPrefs.getLightMaskAlpha(context),
        darkMaskAlpha = OplusInputPrefs.getDarkMaskAlpha(context),
        lightMaskColor = OplusInputPrefs.getLightMaskColor(context),
        darkMaskColor = OplusInputPrefs.getDarkMaskColor(context),
        bypassAllLimits = OplusInputPrefs.isBypassAllLimits(context),
        effectsBoard = OplusInputPrefs.getEffectsBoard(context),
        effectsKey = OplusInputPrefs.getEffectsKey(context),
        effectsMotion = OplusInputPrefs.getEffectsMotion(context),
        effectsColorPreset = OplusInputPrefs.getEffectsColorPreset(context),
        effectsCustomPalette = OplusInputPrefs.getCustomPalette(context),
        effectsAlphaRatio = OplusInputPrefs.getEffectsAlphaRatio(context),
        effectsRangeRatio = OplusInputPrefs.getEffectsRangeRatio(context),
        effectsSpeedRatio = OplusInputPrefs.getEffectsSpeedRatio(context),
        footPrintIcon = OplusInputPrefs.getFootPrintIcon(context),
        keyboardSoundEnabled = OplusInputPrefs.isKeyboardSoundEnabled(context),
        keyboardSoundStyle = OplusInputPrefs.getKeyboardSoundStyle(context),
        keyboardSoundVolume = OplusInputPrefs.getKeyboardSoundVolume(context),
        autofillEnabled = OplusInputPrefs.isAutofillEnabled(context),
        autofillButtonEnabled = OplusInputPrefs.isAutofillButtonEnabled(context)
    )
}
