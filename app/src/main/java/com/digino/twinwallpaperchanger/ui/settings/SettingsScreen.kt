package com.digino.twinwallpaperchanger.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.digino.twinwallpaperchanger.R
import com.digino.twinwallpaperchanger.appContainer
import com.digino.twinwallpaperchanger.data.display.DisplaySizes
import com.digino.twinwallpaperchanger.data.media.MediaAccess
import com.digino.twinwallpaperchanger.domain.model.GestureAction
import com.digino.twinwallpaperchanger.domain.model.Interval
import com.digino.twinwallpaperchanger.domain.model.IntervalParseResult
import com.digino.twinwallpaperchanger.domain.model.IntervalUnit
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.ui.components.MainTopBar
import com.digino.twinwallpaperchanger.ui.components.WallpaperApplyBanner

/** 설정(plan.md §6.6). */
@Composable
fun SettingsScreen(onHelp: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val viewModel = viewModel { SettingsViewModel(container.settings) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var mediaAccess by remember { mutableStateOf(container.mediaPermission.current()) }
    LifecycleResumeEffect(Unit) {
        mediaAccess = container.mediaPermission.current()
        onPauseOrDispose { }
    }
    val sizes = remember { DisplaySizes.read(context) }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }

    Scaffold(topBar = { MainTopBar(stringResource(R.string.tab_settings), onHelp) }) { padding ->
        val current = settings ?: return@Scaffold
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.padding(padding)) {
            item { WallpaperApplyBanner(Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp)) }

            item { SectionHeader(R.string.settings_section_interval, divider = false) }
            item {
                IntervalRow(stringResource(R.string.settings_interval_outer), current.outerInterval) {
                    viewModel.setInterval(Screen.OUTER, it)
                }
            }
            item {
                IntervalRow(stringResource(R.string.settings_interval_inner), current.innerInterval) {
                    viewModel.setInterval(Screen.INNER, it)
                }
            }
            item {
                SwitchRow(
                    stringResource(R.string.settings_pause_while_screen_off),
                    current.pauseWhileScreenOff,
                    viewModel::setPauseWhileScreenOff,
                    summary = stringResource(R.string.settings_pause_while_screen_off_summary),
                )
            }
            item { Hint(R.string.settings_interval_hint) }

            item { SectionHeader(R.string.settings_section_gesture) }
            item {
                GestureRow(stringResource(R.string.settings_double_tap), current.doubleTapAction) {
                    viewModel.setGestureAction(2, it)
                }
            }
            item {
                GestureRow(stringResource(R.string.settings_triple_tap), current.tripleTapAction) {
                    viewModel.setGestureAction(3, it)
                }
            }
            item { Hint(R.string.settings_gesture_hint) }

            item { SectionHeader(R.string.settings_section_auto) }
            item {
                SwitchRow(stringResource(R.string.settings_advance_on_home), current.advanceOnHomeVisible, viewModel::setAdvanceOnHomeVisible)
            }
            item {
                SwitchRow(stringResource(R.string.settings_advance_on_unlock), current.advanceOnUnlock, viewModel::setAdvanceOnUnlock)
            }

            item { SectionHeader(R.string.settings_section_other) }
            item {
                val outer = stringResource(if (current.appliedOuter) R.string.settings_applied else R.string.settings_not_applied)
                val inner = stringResource(if (current.appliedInner) R.string.settings_applied else R.string.settings_not_applied)
                InfoRow(stringResource(R.string.settings_apply_status), stringResource(R.string.settings_apply_status_value, outer, inner))
            }
            item {
                val label = when (mediaAccess) {
                    MediaAccess.FULL -> R.string.settings_media_full
                    MediaAccess.PARTIAL -> R.string.settings_media_partial
                    MediaAccess.DENIED -> R.string.settings_media_denied
                }
                InfoRow(stringResource(R.string.settings_media_permission), stringResource(label)) {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                }
            }
            item {
                val outer = sizes.getValue(Screen.OUTER)
                val inner = sizes.getValue(Screen.INNER)
                InfoRow(
                    stringResource(R.string.settings_screen_info),
                    stringResource(R.string.settings_screen_info_value, outer.width, outer.height, inner.width, inner.height),
                )
            }
            item { InfoRow(stringResource(R.string.help_title), stringResource(R.string.settings_version, version), onClick = onHelp) }
        }
    }
}

@Composable
private fun SectionHeader(@StringRes title: Int, divider: Boolean = true) {
    Column {
        if (divider) HorizontalDivider(Modifier.padding(top = 12.dp))
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun Hint(@StringRes text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** 숫자 직접 입력 + 단위 선택(plan.md §4.2). 올바른 값일 때만 저장하고, 아니면 오류를 표시한다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IntervalRow(label: String, interval: Interval, onChange: (Interval) -> Unit) {
    // 처음 불러온 값으로 한 번만 초기화한다. 저장값에 맞춰 다시 초기화하면 입력 중인 글자가 덮어써진다.
    var text by rememberSaveable { mutableStateOf(interval.value.toString()) }
    var unit by rememberSaveable { mutableStateOf(interval.unit) }
    val result = Interval.parse(text, unit)
    val save: (String, IntervalUnit) -> Unit = { newText, newUnit ->
        val parsed = Interval.parse(newText, newUnit)
        if (parsed is IntervalParseResult.Valid) onChange(parsed.interval)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    save(it, unit)
                },
                singleLine = true,
                isError = result !is IntervalParseResult.Valid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(96.dp).semantics { contentDescription = label },
            )
            Dropdown(
                selected = unit,
                options = IntervalUnit.entries,
                label = { stringResource(it.labelRes()) },
                onSelect = {
                    unit = it
                    save(text, it)
                },
                description = label,
                modifier = Modifier.width(120.dp),
            )
        }
        val error = when (result) {
            IntervalParseResult.NotANumber -> R.string.settings_interval_error_number
            IntervalParseResult.OutOfRange -> R.string.settings_interval_error_range
            is IntervalParseResult.Valid -> if (result.interval.isOff) R.string.settings_interval_off else null
        }
        if (error != null) {
            Text(
                stringResource(error),
                style = MaterialTheme.typography.bodySmall,
                color = if (result is IntervalParseResult.Valid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun GestureRow(label: String, action: GestureAction, onChange: (GestureAction) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Dropdown(
            selected = action,
            options = GestureAction.entries,
            label = { stringResource(it.labelRes()) },
            onSelect = onChange,
            description = label,
            modifier = Modifier.width(180.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Dropdown(
    selected: T,
    options: List<T>,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = label(selected),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .semantics { contentDescription = description },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.exposedDropdownSize(),
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** 행 전체가 하나의 스위치로 읽히고 눌린다. [summary]가 있으면 제목 아래에 설명을 보여 준다. */
@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, summary: String? = null) {
    ListItem(
        supportingContent = if (summary == null) null else { { Text(summary) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    ) { Text(label) }
}

@Composable
private fun InfoRow(label: String, value: String, onClick: (() -> Unit)? = null) {
    ListItem(
        supportingContent = { Text(value) },
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    ) { Text(label) }
}

@StringRes
private fun IntervalUnit.labelRes(): Int = when (this) {
    IntervalUnit.SECONDS -> R.string.unit_seconds
    IntervalUnit.MINUTES -> R.string.unit_minutes
    IntervalUnit.HOURS -> R.string.unit_hours
    IntervalUnit.DAYS -> R.string.unit_days
}

@StringRes
private fun GestureAction.labelRes(): Int = when (this) {
    GestureAction.NONE -> R.string.gesture_none
    GestureAction.NEXT_IMAGE -> R.string.gesture_next
    GestureAction.PREVIOUS_IMAGE -> R.string.gesture_previous
}
