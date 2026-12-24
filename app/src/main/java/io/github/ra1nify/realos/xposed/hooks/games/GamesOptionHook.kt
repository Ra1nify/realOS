package io.github.ra1nify.realos.xposed.hooks.games

import android.app.Application
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.games.GamesContract
import io.github.ra1nify.realos.util.ModuleResources
import io.github.ra1nify.realos.util.RealOSLog as Log

/**
 * Adds the skins the host already ships but only lists on limited-edition models.
 *
 * The host builds its picker list from fixed literals in `SkinSettingFragment.setupSkinList()`,
 * yet `assets/skins` carries more packages than it lists and already maps them to preview
 * themes. The adapter therefore accepts any `SkinItem`; only the list is short. The constructor
 * receives that list, so the extra entries are appended to a copy passed in its place.
 */
object GamesOptionHook {

    private const val TAG = "RealOS-GamesOptionHook"

    private var labels: Map<String, String> = emptyMap()
    private var installed = false
    private var moduleRef: XposedModule? = null

    fun install(module: XposedModule, app: Application) {
        if (installed) return
        moduleRef = module
        val resolved = GamesSymbols.resolve(module, app)
        module.log(
            android.util.Log.INFO, TAG,
            "install complete=${resolved.complete} adapterCtors=${resolved.adapterCtors.size} " +
                "skinCtor=${resolved.skinItemCtor != null} skinType=${resolved.skinItemSkinType != null} " +
                "getSkinName=${resolved.getSkinName != null}"
        )
        if (!resolved.complete) return
        labels = resolveLabels(app)
        Log.i(TAG, "labels resolved=${labels.size}/${GamesContract.EXTRA_SKINS.size}")
        hookAdapter(module, resolved)
    }

    fun reset() {
        installed = false
        labels = emptyMap()
        moduleRef = null
    }

    /** Reads the module labels once; the host process cannot reach the module resources per row. */
    private fun resolveLabels(app: Application): Map<String, String> =
        GamesContract.EXTRA_SKINS.associate { (skin, resId) ->
            skin to ModuleResources.string(app, resId)
        }.filterValues { it.isNotBlank() }

    private fun isEnabled(module: XposedModule): Boolean = runCatching {
        module.getRemotePreferences(GamesContract.PREFS_NAME)
            .getBoolean(GamesContract.KEY_EXPAND_SKINS, false)
    }.getOrDefault(false)

    private fun hookAdapter(module: XposedModule, resolved: GamesSkinHandles) {
        for (ctor in resolved.adapterCtors) {
            runCatching {
                ctor.isAccessible = true
                module.hook(ctor).intercept { chain -> onAdapterCreated(chain, resolved) }
                installed = true
                module.log(android.util.Log.INFO, TAG, "adapter hook installed on ${ctor.declaringClass.name}")
            }.onFailure { Log.e(TAG, "Adapter hook failed", it) }
        }
    }

    /**
     * Replaces the list the adapter is constructed with by one that also carries the extra skins.
     *
     * The host passes an immutable list, so the entries cannot be added in place; the constructor is
     * re-entered with a mutable copy instead. Extra entries are appended so the index the host
     * already computed for the selected skin stays valid.
     */
    private fun onAdapterCreated(
        chain: XposedInterface.Chain,
        resolved: GamesSkinHandles,
    ): Any? {
        // Live gate: the switch is read when the picker adapter is created, so toggling
        // it takes effect without waiting for the host process to restart.
        val module = moduleRef
        val enabled = module != null && isEnabled(module)
        moduleRef?.log(
            android.util.Log.INFO, TAG,
            "adapter created enabled=$enabled arg0=${chain.args.getOrNull(0)?.javaClass?.name}"
        )
        if (!enabled) return chain.proceed()
        val original = chain.args.getOrNull(0) as? List<*>
        if (original == null) {
            moduleRef?.log(
                android.util.Log.WARN, TAG,
                "adapter arg0 is not a List: ${chain.args.getOrNull(0)?.javaClass?.name}"
            )
            return chain.proceed()
        }
        val expanded = expand(original, resolved) ?: return chain.proceed()
        val args = chain.args.toTypedArray()
        args[0] = expanded
        return chain.proceed(args)
    }

    /** Returns a mutable copy with the missing skins appended, or null when nothing is missing. */
    private fun expand(original: List<*>, resolved: GamesSkinHandles): MutableList<Any?>? {
        val skinItemCtor = resolved.skinItemCtor ?: return null
        val skinType = resolved.skinItemSkinType
        val getSkinName = resolved.getSkinName ?: return null
        val present = original.mapNotNull { item ->
            runCatching { getSkinName.invoke(item) as? String }.getOrNull()
        }.toSet()
        val expanded = original.toMutableList()
        var added = 0
        for ((skin, _) in GamesContract.EXTRA_SKINS) {
            if (skin in present) continue
            val label = labels[skin] ?: skin
            runCatching {
                val item = if (skinType != null) {
                    skinItemCtor.newInstance(skin, label, skinType)
                } else {
                    skinItemCtor.newInstance(skin, label)
                }
                expanded.add(item)
                added++
            }.onFailure {
                moduleRef?.log(android.util.Log.WARN, TAG, "Failed to add skin=$skin", it)
            }
        }
        if (added == 0) return null
        moduleRef?.log(
            android.util.Log.INFO, TAG,
            "skins appended=$added total=${expanded.size} orig=${original.size}"
        )
        return expanded
    }
}
