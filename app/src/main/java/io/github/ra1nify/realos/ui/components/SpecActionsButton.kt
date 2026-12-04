package io.github.ra1nify.realos.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.menu.couiMenuAnchor
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.topappbar.TopAppBarButton as CouiTopAppBarButton
import io.github.ra1nify.realos.R
import io.github.ra1nify.realos.ui.theme.AppIcons
import io.github.ra1nify.realos.ui.theme.AppTheme

/** One action in a spec page overflow menu. */
data class SpecMenuAction(
    val label: String,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** Hamburger action backed by a COUI popup menu. */
@Composable
fun SpecActionsButton(
    actions: List<SpecMenuAction>,
    modifier: Modifier = Modifier,
    contentDescription: String = stringResource(R.string.action_spec_actions),
    icon: ImageVector = AppIcons.Menu,
) {
    if (actions.isEmpty()) return

    var expanded by remember { mutableStateOf(false) }
    val anchor = rememberCouiMenuAnchor()

    Box(modifier = modifier) {
        CouiTopAppBarButton(
            modifier = Modifier.couiMenuAnchor(anchor),
            onClick = { anchor.open { expanded = true } },
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = AppTheme.colorScheme.onSurface,
            )
        }

        Menu(
            items = actions.mapIndexed { index, action ->
                CouiMenuItem(
                    value = index,
                    text = action.label,
                    icon = action.icon,
                    enabled = action.enabled,
                )
            },
            expanded = expanded,
            onDismissRequest = { expanded = false },
            onItemClick = { item ->
                expanded = false
                actions.getOrNull(item.value)?.onClick?.invoke()
            },
            anchor = anchor,
        )
    }
}
