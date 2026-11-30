package io.github.ra1nify.realos.xposed.hooks.games

import io.github.ra1nify.realos.games.GamesContract
import io.github.ra1nify.realos.util.RealOSLog as Log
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
    /** Adapter constructor whose first parameter is the skin list. */
    val adapterCtor: Constructor<*>?,
    /** `SkinItem(String skinName, String displayName)`. */
    val skinItemCtor: Constructor<*>?,
    /** `SkinItem#getSkinName()`, used to skip entries already present. */
    val getSkinName: Method?,
) {
    val complete: Boolean
        get() = adapterCtor != null && skinItemCtor != null && getSkinName != null
}

/** Resolves [GamesSkinHandles] from the host class loader. */
internal object GamesSymbols {

    private const val TAG = "RealOS-GamesSymbols"

    fun resolve(loader: ClassLoader): GamesSkinHandles {
        val fragmentClass = loadClass(GamesContract.SKIN_SETTING_FRAGMENT, loader)
        val skinItemClass = loadClass(GamesContract.SKIN_ITEM_CLASS, loader)
        if (fragmentClass == null || skinItemClass == null) {
            Log.w(TAG, "HookPoint[games_skin_list] state=MISSING stable classes")
            return GamesSkinHandles(null, null, null)
        }

        val adapterClass = findAdapterClass(fragmentClass)
        if (adapterClass == null) {
            Log.w(TAG, "HookPoint[games_skin_list] state=MISSING adapter field")
            return GamesSkinHandles(null, null, null)
        }

        // The list parameter is generic, so accept any List parameter rather than an exact type.
        val adapterCtor = adapterClass.declaredConstructors.firstOrNull { ctor ->
            ctor.parameterTypes.any { List::class.java.isAssignableFrom(it) }
        }
        val skinItemCtor = runCatching {
            skinItemClass.getConstructor(String::class.java, String::class.java)
        }.getOrNull()
        val getSkinName = runCatching { skinItemClass.getMethod("getSkinName") }.getOrNull()

        adapterCtor?.isAccessible = true

        val handles = GamesSkinHandles(adapterCtor, skinItemCtor, getSkinName)
        if (handles.complete) {
            Log.i(TAG, "HookPoint[games_skin_list] state=FOUND adapter=${adapterClass.name}")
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

    private fun loadClass(name: String, loader: ClassLoader): Class<*>? =
        runCatching { Class.forName(name, false, loader) }.getOrNull()
}
