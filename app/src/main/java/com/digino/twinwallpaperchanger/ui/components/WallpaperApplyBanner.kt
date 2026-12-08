package com.digino.twinwallpaperchanger.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.digino.twinwallpaperchanger.R
import com.digino.twinwallpaperchanger.appContainer
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.wallpaper.WallpaperStatus
import kotlinx.coroutines.launch

/**
 * 배경이 적용되지 않은 화면이 있을 때만 보이는 배너(plan.md §6.1).
 * One UI는 외부/내부 화면의 배경을 따로 저장하고, 적용은 지금 켜진 화면에만 된다.
 */
@Composable
fun WallpaperApplyBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val container = context.appContainer
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    var currentScreen by remember { mutableStateOf<Screen?>(null) }
    var moveTo by remember { mutableStateOf<Screen?>(null) }

    // 적용 화면에서 돌아올 때마다 지금 켜진 화면의 적용 여부를 다시 확인한다.
    LifecycleResumeEffect(Unit) {
        val screen = WallpaperStatus.currentScreen(context)
        currentScreen = screen
        if (screen != null) {
            val applied = WallpaperStatus.isAppliedOnCurrentScreen(context)
            scope.launch { container.settings.setApplied(screen, applied) }
        }
        onPauseOrDispose { }
    }

    val current = settings ?: return
    val missing = Screen.entries.filter { !current.applied(it) }
    if (missing.isEmpty()) return

    val title = when {
        missing.size == 2 -> stringResource(R.string.banner_not_applied_both)
        missing.single() == Screen.OUTER -> stringResource(R.string.banner_not_applied_outer)
        else -> stringResource(R.string.banner_not_applied_inner)
    }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.banner_choose_home_and_lock),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = {
                if (currentScreen in missing) {
                    WallpaperStatus.openApplyScreen(context)
                } else {
                    moveTo = missing.first()
                }
            }) { Text(stringResource(R.string.banner_apply)) }
        }
    }

    moveTo?.let { target ->
        AlertDialog(
            onDismissRequest = { moveTo = null },
            text = {
                Text(stringResource(if (target == Screen.OUTER) R.string.banner_fold_to_apply else R.string.banner_unfold_to_apply))
            },
            confirmButton = { TextButton(onClick = { moveTo = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}
