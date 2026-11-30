package io.github.ra1nify.realos.games

import io.github.ra1nify.realos.R

/** Constants shared between app side and hook side. */
object GamesContract {

    const val GAMES_PACKAGE = "com.oplus.games"

    /** Module-side preference file, also the remote preference group name. */
    const val PREFS_NAME = "games_config"

    /** Master switch: let the host skin picker list every bundled skin. */
    const val KEY_EXPAND_SKINS = "games_expand_skins"

    /** Directory inside the host APK that holds the skin packages. */
    const val SKIN_ASSET_DIR = "skins"
    const val SKIN_ASSET_SUFFIX = ".skin"

    /** Host class that owns the skin picker; unobfuscated and stable. */
    const val SKIN_SETTING_FRAGMENT = "business.theme.SkinSettingFragment"

    /** Host data class for one picker entry; unobfuscated and stable. */
    const val SKIN_ITEM_CLASS = "business.theme.SkinItem"

    /**
     * Skins the host only lists on limited-edition models, with the label to show.
     *
     * The host ships all of them under `assets/skins` and already maps each one to a preview
     * theme in `srf`, so only the picker list is missing them. `""` is the true default and is
     * absent from a limited-edition build, where the first row carries that model's own skin.
     */
    val EXTRA_SKINS: List<Pair<String, Int>> = listOf(
        "" to R.string.games_skin_default,
        "genshin-hutao" to R.string.games_skin_genshin_hutao,
        "genshin-keqing" to R.string.games_skin_genshin_keqing,
        "genshin-shenlilinghua" to R.string.games_skin_genshin_shenlilinghua,
        "genshin-xiangling" to R.string.games_skin_genshin_xiangling,
        "naruto" to R.string.games_skin_naruto,
    )
}
