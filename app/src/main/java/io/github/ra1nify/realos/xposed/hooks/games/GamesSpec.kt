package io.github.ra1nify.realos.xposed.hooks.games

import android.app.Application
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.ra1nify.realos.xposed.loader.SpecLoader
import io.github.ra1nify.realos.xposed.loader.SpecPackages

/** SpecLoader entry point for com.oplus.games (ColorOS Game Assistant). */
object GamesSpec : SpecLoader {

    private const val TAG = "RealOS-GamesSpec"

    override val packageNames: Set<String> = SpecPackages.OPLUS_GAMES_VARIANTS

    override fun onAppStart(module: XposedModule, app: Application) {
        Log.i(TAG, "onAppStart: ${app.packageName}")
        GamesOptionHook.install(module, app)
    }

    override fun onHotReloadCleanup() {
        GamesOptionHook.reset()
    }

    override fun onHotReload(module: XposedModule, app: Application) {
        GamesOptionHook.reset()
        onAppStart(module, app)
    }
}
