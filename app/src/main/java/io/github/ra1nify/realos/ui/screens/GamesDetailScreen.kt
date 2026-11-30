package io.github.ra1nify.realos.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.games.GamesConfig
import io.github.ra1nify.realos.restart.RestartPolicies
import io.github.ra1nify.realos.ui.components.BasicComponentGroup
import io.github.ra1nify.realos.ui.components.Icon
import io.github.ra1nify.realos.ui.components.SpecPageScaffold
import io.github.ra1nify.realos.ui.components.preference.SwitchPreference
import io.github.ra1nify.realos.xposed.loader.SpecPackages

/**
 * Skin-list expansion for com.oplus.games.
 *
 * The host only lists three skins although it ships seven; this switch lets its own picker list
 * all of them. The choice itself stays in the host's panel settings.
 */
@Composable
fun GamesDetailScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var expandEnabled by remember { mutableStateOf(GamesConfig.isExpandEnabled(context)) }

    LaunchedEffect(Unit) {
        GamesConfig.syncToRemote(context)
    }

    SpecPageScaffold(
        title = rememberHostAppName(SpecPackages.OPLUS_GAMES, stringResource(R.string.games_app_name)),
        onNavigateBack = onNavigateBack,
        restartPolicy = RestartPolicies.games,
        modifier = modifier,
        restartContentDescription = stringResource(R.string.games_restart_action),
        tipsTitle = stringResource(R.string.games_page_tips_title),
        tipsMessage = stringResource(R.string.games_page_tips_message),
    ) {
        BasicComponentGroup(title = stringResource(R.string.games_skin_section_title)) {
            SwitchPreference(
                title = stringResource(R.string.games_skin_master_title),
                summary = stringResource(R.string.games_skin_master_summary),
                startAction = { Icon(Icons.Outlined.Widgets, null) },
                checked = expandEnabled,
                onCheckedChange = { enabled ->
                    expandEnabled = enabled
                    GamesConfig.setExpandEnabled(context, enabled)
                },
            )
        }
    }
}
