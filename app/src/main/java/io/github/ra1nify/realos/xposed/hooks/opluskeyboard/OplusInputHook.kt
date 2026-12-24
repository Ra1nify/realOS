package io.github.ra1nify.realos.xposed.hooks.opluskeyboard

import android.app.Application
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.ra1nify.realos.xposed.hooks.opluskeyboard.effects.OplusInputEffectsHook
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.opluskeyboard.OplusInputPrefs
import io.github.ra1nify.realos.opluskeyboard.OplusInputConfig
import io.github.ra1nify.realos.opluskeyboard.OplusLiveConfig
import io.github.ra1nify.realos.opluskeyboard.OplusModuleRef
import io.github.ra1nify.realos.util.ModuleTeardown
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hook implementation for OPPO Keyboard (Xiaobu Input Method).
 *
 * Enforces fail-closed error isolation and complete short-circuit when disabled.
 */
object OplusInputHook {

    private const val TAG = "OplusInputHook"
    const val ACTION_KEYBOARD_CONFIG_CHANGED = "io.github.ra1nify.realos.ACTION_KEYBOARD_CONFIG_CHANGED"

    private var isReceiverRegistered = false

    /** Guards the background DexKit scan so concurrent install calls start at most one. */
    private val symbolScanInFlight = AtomicBoolean(false)

    /** Registered receiver and its host Application, unregistered on reset. */
    private var configReceiver: android.content.BroadcastReceiver? = null
    private var receiverApp: java.lang.ref.WeakReference<Application>? = null

    private fun registerConfigReceiver(app: Application) {
        if (isReceiverRegistered) return
        val filter = android.content.IntentFilter(ACTION_KEYBOARD_CONFIG_CHANGED)
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
                Log.i(TAG, "Received ACTION_KEYBOARD_CONFIG_CHANGED, live reloading keyboard state...")
                runCatching {
                    val targetApp = (context?.applicationContext as? Application) ?: app
                    OplusModuleRef.get()?.let { OplusInputConfig.refresh(it, targetApp.packageName) }
                    OplusLiveConfig.refreshLocal(targetApp)
                    OplusLiquidGlassHook.recoverActiveViewsAndDelegates(targetApp)
                    OplusLiquidGlassHook.triggerLiveRefresh(targetApp)
                }.onFailure {
                    Log.e(TAG, "Error handling keyboard config changed broadcast", it)
                }
            }
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                // RECEIVER_EXPORTED: the realOS app sends this broadcast through `am broadcast`
                // under a different uid than the IME process.
                app.registerReceiver(receiver, filter, android.content.Context.RECEIVER_EXPORTED)
            } else {
                app.registerReceiver(receiver, filter)
            }
            configReceiver = receiver
            receiverApp = java.lang.ref.WeakReference(app)
            isReceiverRegistered = true
            Log.i(TAG, "Registered ACTION_KEYBOARD_CONFIG_CHANGED receiver on host application")
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register config receiver", t)
        }
    }

    /**
     * Unregisters the config receiver and clears the registration flag on hot reload or disable.
     *
     * Resets `configReceiver`, `receiverApp` and `isReceiverRegistered`.
     */
    fun reset() {
        val receiver = configReceiver
        val app = receiverApp?.get()
        if (receiver != null && app != null) {
            runCatching { app.unregisterReceiver(receiver) }
                .onFailure { Log.w(TAG, "Failed to unregister config receiver", it) }
        }
        configReceiver = null
        receiverApp = null
        isReceiverRegistered = false
        symbolScanInFlight.set(false)
    }

    fun install(module: XposedModule, app: Application) {
        ModuleTeardown.register("oplusinput.hook") { reset() }
        registerConfigReceiver(app)
        val packageName = app.packageName
        // Reads every install-time switch in one IPC call.
        val switches = OplusInputConfig.snapshot(module, packageName)
        OplusLiveConfig.ensureInitialized(app)
        val liquidGlassEnabled = switches.liquidGlass
        val keyboardEffectsEnabled = switches.keyboardEffects
        val enhancementsEnabled = switches.enhancements

        // Merged "bypass all limits" switch, default off, gating the whitelist and dark-mode bypasses.
        val bypassAllLimits = runCatching { OplusInputPrefs.isBypassAllLimits(app) }.getOrDefault(false)

        if (!liquidGlassEnabled && !keyboardEffectsEnabled && !enhancementsEnabled) {
            Log.i(TAG, "All OplusInput features disabled for $packageName; short-circuiting.")
            return
        }

        // ── 0. Install Settings Category & Host Hook ──
        try {
            OplusInputSettingsHook.install(module, app.classLoader)
        } catch (t: Throwable) {
            Log.e(TAG, "Error installing OplusInputSettingsHook", t)
        }

        val cached = OplusInputSymbolResolver.resolveCachedOnly(app)
        if (cached != null) {
            if (!symbolScanInFlight.get()) {
                installSymbolDependent(module, app, cached, switches, bypassAllLimits)
            }
            return
        }

        // Cache miss: a DexKit scan of the host APK must not run on the IME main thread.
        // Settings already installed above; symbol-dependent hooks follow on the main
        // thread once the background scan lands.
        if (!symbolScanInFlight.compareAndSet(false, true)) {
            Log.i(TAG, "Symbol scan already in flight; skipping duplicate install for $packageName")
            return
        }
        Log.i(TAG, "Symbol cache miss for $packageName; scanning on background thread.")
        Thread {
            val fresh = runCatching { OplusInputSymbolResolver.scanFresh(module, app) }
                .getOrElse { t ->
                    Log.e(TAG, "Background symbol scan failed; symbol-dependent hooks fail closed.", t)
                    null
                }
            if (fresh == null) {
                symbolScanInFlight.set(false)
            } else {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    try {
                        installSymbolDependent(module, app, fresh, switches, bypassAllLimits)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Deferred symbol-dependent install failed", t)
                    } finally {
                        symbolScanInFlight.set(false)
                    }
                }
            }
        }.apply {
            name = "realos-oplus-symbol-scan"
            isDaemon = true
        }.start()
    }

    private fun installSymbolDependent(
        module: XposedModule,
        app: Application,
        symbols: OplusInputSymbols,
        switches: OplusInputConfig.Switches,
        bypassAllLimits: Boolean
    ) {
        val liquidGlassEnabled = switches.liquidGlass
        val keyboardEffectsEnabled = switches.keyboardEffects
        val enhancementsEnabled = switches.enhancements

        // ── 1. Install Inline Autofill & Toolbar Button ──
        if (enhancementsEnabled) {
            try {
                OplusInputAutofillHook.install(module, app, symbols)
            } catch (t: Throwable) {
                Log.e(TAG, "Error installing OplusInputAutofillHook", t)
            }
        }

        if (!liquidGlassEnabled && !keyboardEffectsEnabled) {
            return
        }

        // ── 2. Install Liquid Glass (Universal Whitelist + Blur Customization) ──
        if (liquidGlassEnabled) {
            // ── 2a. Universal Whitelist bypass (hot-reloadable) ──
            // initialize() always captures the host's original whitelist collection and field
            // reference, then applies the current switch value once: on → Universal container,
            // off → native collection. Capture and switch state stay independent.
            if (!symbols.isReadyForLiquidGlass()) {
                Log.w(
                    TAG,
                    "Whitelist bypass unavailable: whitelist symbol state is ${symbols.statusMap["whitelist"]}. " +
                        "Failing closed to prevent crashes."
                )
            } else {
                try {
                    val ok = OplusInputWhitelistBypass.initialize(app, symbols)
                    if (!ok) {
                        Log.w(TAG, "Whitlist bypass initialize returned false; live toggle unavailable.")
                    } else {
                        Log.i(TAG, "Universal whitelist bypass initialized (bypassAllLimits=$bypassAllLimits).")
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Error initializing universal whitelist bypass", t)
                }
            }

            // Install material blur parameter injections (Alpha, Tint, Radius, DayNight bypass).
            // Installed whenever liquid glass is enabled, independent of the whitelist bypass.
            try {
                OplusLiquidGlassHook.install(module, app, symbols)
            } catch (t: Throwable) {
                Log.e(TAG, "Error installing OplusLiquidGlassHook", t)
            }
        }

        // ── 3. Install Fold Check Bypass ──
        if (liquidGlassEnabled) {
            if (!symbols.isReadyForFoldBypass()) {
                Log.w(
                    TAG,
                    "Fold bypass requested, but fold check symbol state is ${symbols.statusMap["fold_check"]}. " +
                        "Failing closed."
                )
            } else {
                try {
                    val method = symbols.foldCheckMethod!!.restore(app.classLoader)
                    if (method == null) {
                        Log.w(TAG, "Failed to restore foldCheckMethod reflection target; fail closed.")
                    } else {
                        module.hook(method).intercept { false }
                        Log.i(
                            TAG,
                            "Fold check bypass hook installed on " +
                                "${symbols.foldCheckMethod.methodName}"
                        )
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Error installing fold check bypass hook", t)
                }
            }
        }

        // ── 4. Install Samsung-style key press flash MVP ──
        if (keyboardEffectsEnabled) {
            if (!symbols.isReadyForEffects()) {
                Log.w(
                    TAG,
                    "Effects requested, but touch/draw symbol state is " +
                        "${symbols.statusMap["effects_touch"]}/${symbols.statusMap["effects_draw"]}; failing closed."
                )
            } else {
                try {
                    OplusInputEffectsHook.install(module, app, symbols)
                } catch (t: Throwable) {
                    Log.e(TAG, "Error installing OplusInputEffectsHook", t)
                }
            }
        }
    }
}
