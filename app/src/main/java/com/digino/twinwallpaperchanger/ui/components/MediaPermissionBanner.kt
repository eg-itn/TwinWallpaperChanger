package com.digino.twinwallpaperchanger.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.digino.twinwallpaperchanger.R
import com.digino.twinwallpaperchanger.appContainer
import com.digino.twinwallpaperchanger.data.media.MediaAccess

/**
 * 사진 권한이 없거나 일부만 허용됐을 때의 안내(plan.md §7). 이 상태에서는 배경이 검게 나오므로 이유를 알려 준다.
 * [visible]이 false면(보여 줄 사진이 없으면) 표시하지 않는다.
 */
@Composable
fun MediaPermissionBanner(visible: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val permission = context.appContainer.mediaPermission
    var access by remember { mutableStateOf(permission.current()) }
    LifecycleResumeEffect(Unit) {
        access = permission.current()
        onPauseOrDispose { }
    }
    if (!visible || access == MediaAccess.FULL) return

    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
        ) {
            Icon(Icons.Filled.NoPhotography, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(
                stringResource(if (access == MediaAccess.PARTIAL) R.string.banner_media_partial else R.string.banner_media_denied),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            }) { Text(stringResource(R.string.open_settings)) }
        }
    }
}
