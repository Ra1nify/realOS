package io.github.ra1nify.realos.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Palette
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
import io.github.ra1nify.realos.launcher.LauncherConfig
import io.github.ra1nify.realos.restart.RestartPolicies
import io.github.ra1nify.realos.ui.components.SpecPageScaffold
import io.github.ra1nify.realos.xposed.loader.SpecPackages
import io.github.ra1nify.realos.ui.components.BasicComponentGroup
import io.github.ra1nify.realos.ui.components.HorizontalDivider
import io.github.ra1nify.realos.ui.components.Icon
import io.github.ra1nify.realos.ui.components.preference.SwitchPreference

/**
 * System launcher detail page.
 *
 * The feature switches are install gates: they are read once when the launcher
 * process starts, and off means no hooks are installed for that feature.
 * Feature-specific tuning lives in the host launcher: combination groups in
 * the Combination page menu, dock background in launcher settings, and recents
 * styles in the stock style picker.
 */
@Composable
fun LauncherDetailScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var memoryHooksEnabled by remember {
        mutableStateOf(LauncherConfig.isMemoryHooksEnabledForUi(context))
    }
    var recentsExtraStylesEnabled by remember {
        mutableStateOf(LauncherConfig.isRecentsExtraStylesEnabledForUi(context))
    }
    var colorFilterEnabled by remember {
        mutableStateOf(LauncherConfig.isColorFilterEnabledForUi(context))
    }
    var categoryModeEnabled by remember {
        mutableStateOf(LauncherConfig.isCategoryModeEnabledForUi(context))
    }
    var dockerBgEnabled by remember {
        mutableStateOf(LauncherConfig.isDockerBgEnabledForUi(context))
    }

    LaunchedEffect(Unit) {
        LauncherConfig.syncToRemote(context)
    }

    SpecPageScaffold(
        title = rememberHostAppName(SpecPackages.LAUNCHER, stringResource(R.string.launcher_app_name)),
        onNavigateBack = onNavigateBack,
        restartPolicy = RestartPolicies.launcher,
        modifier = modifier
    ) {
        BasicComponentGroup(
            title = stringResource(R.string.launcher_section_features_title),
            footer = stringResource(R.string.launcher_features_footer)
        ) {
            SwitchPreference(
                title = stringResource(R.string.launcher_memory_hooks_title),
                summary = stringResource(R.string.launcher_memory_hooks_summary),
                startAction = { Icon(Icons.Outlined.Memory, null) },
                checked = memoryHooksEnabled,
                onCheckedChange = { enabled ->
                    memoryHooksEnabled = enabled
                    LauncherConfig.setMemoryHooksEnabled(context, enabled)
                }
            )
            HorizontalDivider()
            SwitchPreference(
                title = stringResource(R.string.launcher_recents_extra_styles_title),
                summary = stringResource(R.string.launcher_recents_extra_styles_summary),
                startAction = { Icon(Icons.Outlined.Dashboard, null) },
                checked = recentsExtraStylesEnabled,
                onCheckedChange = { enabled ->
                    recentsExtraStylesEnabled = enabled
                    LauncherConfig.setRecentsExtraStylesEnabled(context, enabled)
                }
            )
            HorizontalDivider()
            SwitchPreference(
                title = stringResource(R.string.launcher_color_filter_title),
                summary = stringResource(R.string.launcher_color_filter_summary),
                startAction = { Icon(Icons.Outlined.Palette, null) },
                checked = colorFilterEnabled,
                onCheckedChange = { enabled ->
                    colorFilterEnabled = enabled
                    LauncherConfig.setColorFilterEnabled(context, enabled)
                }
            )
            HorizontalDivider()
            SwitchPreference(
                title = stringResource(R.string.launcher_category_enhanced_title),
                summary = stringResource(R.string.launcher_category_mode_summary),
                startAction = { Icon(Icons.Outlined.Widgets, null) },
                checked = categoryModeEnabled,
                onCheckedChange = { enabled ->
                    categoryModeEnabled = enabled
                    LauncherConfig.setCategoryModeEnabled(context, enabled)
                }
            )
            HorizontalDivider()
            SwitchPreference(
                title = stringResource(R.string.launcher_docker_bg_title),
                summary = stringResource(R.string.launcher_docker_bg_summary),
                startAction = { Icon(Icons.Outlined.Layers, null) },
                checked = dockerBgEnabled,
                onCheckedChange = { enabled ->
                    dockerBgEnabled = enabled
                    LauncherConfig.setDockerBgEnabled(context, enabled)
                }
            )
        }
    }
}
