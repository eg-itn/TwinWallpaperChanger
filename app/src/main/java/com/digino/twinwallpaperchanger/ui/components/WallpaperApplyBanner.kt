package com.digino.twinwallpaperchanger.ui.components

import android.widget.Toast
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
import com.digino.twinwallpaperchanger.domain.ApplyAction
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.wallpaper.WallpaperStatus
import kotlinx.coroutines.flow.first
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

    moveTo?.let { target -> FoldToApplyDialog(target) { moveTo = null } }
}

/** [target] 화면의 배경은 그 화면에서 적용해야 한다는 접기/펴기 안내. */
@Composable
fun FoldToApplyDialog(target: Screen, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Text(stringResource(if (target == Screen.OUTER) R.string.banner_fold_to_apply else R.string.banner_unfold_to_apply))
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

/**
 * 시작·배경으로 설정 뒤 배경이 적용되지 않았으면 적용 화면을 바로 열거나 접기/펴기를 안내한다(plan-1.1.0.md §5).
 * 라이브 배경은 앱이 직접 적용할 수 없어서 시스템 적용 화면까지만 연다.
 */
class ApplyAfterPlay internal constructor(private val context: android.content.Context) {
    internal var askFor by mutableStateOf<Screen?>(null)

    suspend fun handle(target: Screen): ApplyAction {
        val settings = context.appContainer.settings.settings.first()
        val action = WallpaperStatus.applyActionAfterPlay(context, target, settings)
        when (action) {
            ApplyAction.NONE -> Unit
            ApplyAction.OPEN_APPLY_SCREEN -> {
                Toast.makeText(context, R.string.banner_choose_home_and_lock, Toast.LENGTH_LONG).show()
                WallpaperStatus.openApplyScreen(context)
            }
            ApplyAction.ASK_FOLD -> askFor = Screen.OUTER
            ApplyAction.ASK_UNFOLD -> askFor = Screen.INNER
        }
        return action
    }
}

@Composable
fun rememberApplyAfterPlay(): ApplyAfterPlay {
    val context = LocalContext.current
    val state = remember(context) { ApplyAfterPlay(context) }
    state.askFor?.let { target -> FoldToApplyDialog(target) { state.askFor = null } }
    return state
}
