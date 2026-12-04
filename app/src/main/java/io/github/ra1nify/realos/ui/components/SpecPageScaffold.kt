package io.github.ra1nify.realos.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.restart.RestartExecutor
import io.github.ra1nify.realos.restart.RestartPolicy
import io.github.ra1nify.realos.restart.toastMessageRes
import io.github.ra1nify.realos.ui.theme.AppIcons
import kotlinx.coroutines.launch

/**
 * Spec page shell with a COUI overflow menu.
 *
 * The restart item is present only when [restartPolicy] resolves to at least
 * one non-NONE target. The command per host comes from RestartConfig.
 * [MenuMaterialPageRoot] applies the current solid, blur or glass material style.
 */
@Composable
fun SpecPageScaffold(
    title: String,
    onNavigateBack: () -> Unit,
    restartPolicy: RestartPolicy,
    modifier: Modifier = Modifier,
    restartContentDescription: String? = null,
    tipsTitle: String? = null,
    tipsMessage: String? = null,
    tipsIcon: ImageVector = AppIcons.Info,
    actions: @Composable (RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val canRestart = remember(restartPolicy) { RestartExecutor.supports(restartPolicy) }
    val restartLabel = restartContentDescription ?: stringResource(R.string.action_restart)
    val menuActions = buildList {
        if (canRestart) {
            add(
                SpecMenuAction(
                    label = restartLabel,
                    icon = AppIcons.Refresh,
                    onClick = {
                        scope.launch {
                            val result = RestartExecutor.restart(context, restartPolicy)
                            Toast.makeText(
                                context,
                                context.getString(result.toastMessageRes(restartPolicy)),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                )
            )
        }
    }

    MenuMaterialPageRoot(modifier = modifier.fillMaxSize()) {
        ModuleDetailScaffold(
            title = title,
            onNavigateBack = onNavigateBack,
            modifier = Modifier,
            actions = {
                SpecActionsButton(actions = menuActions)
                actions?.invoke(this)
            },
            tipsTitle = tipsTitle,
            tipsMessage = tipsMessage,
            tipsIcon = tipsIcon,
            content = content
        )
    }
}
