package io.github.ra1nify.realos.xposed.hooks.games

import android.app.Application
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.games.GamesContract
import io.github.ra1nify.realos.util.RealOSLog as Log
import org.luckypray.dexkit.DexKitBridge
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Method

/**
 * Reflection handles for the host skin picker.
 *
 * The fragment and the item class are unobfuscated, so they are named directly. The adapter class
 * is obfuscated and its base class is renamed too, so it is found through the fragment field plus
 * the adapter contract (`getItemCount`), not through a framework type name. A missing handle fails
 * the feature closed.
 */
internal data class GamesSkinHandles(
    /** Adapter constructors (legacy and v2 pickers) whose first parameter is the skin list. */
    val adapterCtors: List<Constructor<*>>,
    /** SkinItem constructor: legacy (String, String) or current (String, String, SkinItemType). */
    val skinItemCtor: Constructor<*>?,
    /** SkinItemType.SKIN constant when [skinItemCtor] takes a type argument; null on legacy. */
    val skinItemSkinType: Any?,
    /** `SkinItem#getSkinName()`, used to skip entries already present. */
    val getSkinName: Method?,
) {
    val complete: Boolean
        get() = adapterCtors.isNotEmpty() && skinItemCtor != null && getSkinName != null &&
            (skinItemCtor.parameterTypes.size == 2 || skinItemSkinType != null)
}

/** Resolves [GamesSkinHandles] from the host class loader. */
internal object GamesSymbols {

    private const val TAG = "RealOS-GamesSymbols"

    fun resolve(module: XposedModule, app: Application): GamesSkinHandles {
        val loader = app.classLoader
        val fragmentClass = loadClass(GamesContract.SKIN_SETTING_FRAGMENT, loader)
        val skinItemClass = loadClass(GamesContract.SKIN_ITEM_CLASS, loader)
        if (skinItemClass == null) {
            Log.w(TAG, "HookPoint[games_skin_list] state=MISSING stable classes")
            return GamesSkinHandles(emptyList(), null, null, null)
        }

        // Both pickers may exist across host versions (legacy fragment and v2 fragment);
        // collect every adapter constructor that passes the adapter contract.
        val adapterCtors = mutableListOf<Constructor<*>>()
        fragmentClass?.let { findAdapterClass(it) }?.let { adapterClass ->
            listCtorOf(adapterClass)?.let { adapterCtors.add(it) }
        }
        findV2FragmentClass(module, app)?.let { v2Fragment ->
            findAdapterClass(v2Fragment)?.let { adapterClass ->
                listCtorOf(adapterClass)?.let { if (it !in adapterCtors) adapterCtors.add(it) }
            }
        }
        if (adapterCtors.isEmpty()) {
            Log.w(TAG, "HookPoint[games_skin_list] state=MISSING adapter field")
            return GamesSkinHandles(emptyList(), null, null, null)
        }
        // SkinItem shape varies by host version: legacy (name, label), current
        // (name, label, type) with the type defaulted to SKIN. The synthetic
        // default-args constructor (5 params) matches neither shape.
        val skinItemCtor = skinItemClass.declaredConstructors.firstOrNull { ctor ->
            val p = ctor.parameterTypes
            p.size >= 2 && p[0] == String::class.java && p[1] == String::class.java &&
                (p.size == 2 || (p.size == 3 && p[2].isEnum))
        }
        val skinItemSkinType = if (
            skinItemCtor != null && skinItemCtor.parameterTypes.size == 3
        ) {
            runCatching { skinItemCtor.parameterTypes[2].getField("SKIN").get(null) }.getOrNull()
        } else {
            null
        }
        val getSkinName = runCatching { skinItemClass.getMethod("getSkinName") }.getOrNull()

        adapterCtors.forEach { it.isAccessible = true }
        skinItemCtor?.isAccessible = true

        val handles = GamesSkinHandles(adapterCtors, skinItemCtor, skinItemSkinType, getSkinName)
        if (handles.complete) {
            Log.i(
                TAG,
                "HookPoint[games_skin_list] state=FOUND adapters=" +
                    adapterCtors.joinToString { it.declaringClass.name }
            )
        } else {
            Log.w(TAG, "HookPoint[games_skin_list] state=MISSING adapter members")
        }
        return handles
    }

    /**
     * Finds the picker adapter among the fragment fields.
     *
     * `RecyclerView.Adapter` is renamed by R8, so the field is matched on the adapter contract
     * instead: a class that declares `getItemCount` and has a constructor taking the skin list.
     * Requiring both keeps the lookup independent of obfuscated names and rejects helpers that
     * only call into an adapter.
     */
    private fun findAdapterClass(fragmentClass: Class<*>): Class<*>? =
        fragmentClass.declaredFields
            .map { it.type }
            .firstOrNull { type ->
                runCatching { type.getDeclaredMethod("getItemCount") }.isSuccess &&
                    type.declaredConstructors.any { ctor ->
                        ctor.parameterTypes.any { List::class.java.isAssignableFrom(it) }
                    }
            }

    /** First constructor taking a List parameter (the skin list). */
    private fun listCtorOf(adapterClass: Class<*>): Constructor<*>? =
        adapterClass.declaredConstructors.firstOrNull { ctor ->
            ctor.parameterTypes.any { List::class.java.isAssignableFrom(it) }
        }

    /**
     * Finds the v2 picker fragment. Its outer class may be R8-renamed to a short name,
     * so scan the exact v2 package with DexKit and accept an outer class only when it
     * owns a contract-matching adapter field.
     */
    private fun findV2FragmentClass(module: XposedModule, app: Application): Class<*>? {
        val loader = app.classLoader
        loadClass(SKIN_SETTING_V2_FRAGMENT, loader)?.let { direct ->
            if (findAdapterClass(direct) != null) return direct
        }
        return runCatching {
            loadDexKitNative(module)
            DexKitBridge.create(app.applicationInfo.sourceDir).use { bridge ->
                val outers = bridge.findClass { searchPackages(SKIN_SETTING_V2_PACKAGE) }
                    .map { it.name }
                    .filter { !it.contains('$') && it.substringBeforeLast('.') == SKIN_SETTING_V2_PACKAGE }
                    .distinct()
                module.log(
                    android.util.Log.INFO, TAG,
                    "v2 scan outer candidates=$outers"
                )
                outers.firstNotNullOfOrNull { name ->
                    val cls = loadClass(name, loader) ?: return@firstNotNullOfOrNull null
                    if (findAdapterClass(cls) != null) cls else null
                }
            }
        }.onFailure {
            module.log(android.util.Log.WARN, TAG, "v2 fragment scan failed", it)
        }.getOrNull()
    }

    private fun loadDexKitNative(module: XposedModule) {
        try {
            System.loadLibrary("dexkit")
        } catch (t: Throwable) {
            val soFile = File(module.getModuleApplicationInfo().nativeLibraryDir, "libdexkit.so")
            if (soFile.exists()) {
                System.load(soFile.absolutePath)
            } else {
                throw t
            }
        }
    }

    private fun loadClass(name: String, loader: ClassLoader): Class<*>? =
        runCatching { Class.forName(name, false, loader) }.getOrNull()

    private const val SKIN_SETTING_V2_FRAGMENT = "business.theme.v2.SkinSettingV2Fragment"
    private const val SKIN_SETTING_V2_PACKAGE = "business.theme.v2"
}
