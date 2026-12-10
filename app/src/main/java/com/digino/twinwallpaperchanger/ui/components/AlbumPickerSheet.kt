package com.digino.twinwallpaperchanger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.digino.twinwallpaperchanger.R
import com.digino.twinwallpaperchanger.data.db.AlbumSummary
import com.digino.twinwallpaperchanger.data.display.DisplaySizes
import com.digino.twinwallpaperchanger.data.repo.CopyImagesResult
import com.digino.twinwallpaperchanger.domain.model.Screen

/**
 * 보낼 앨범 시트(plan-1.1.0.md §3.2). 앨범 상세(여러 장)와 뷰어(한 장)가 함께 쓴다.
 * 외부·내부 구역으로 나누고 지금 앨범의 화면 종류를 먼저 보여 준다. 구역마다 끝에 "새 앨범"이 있다.
 * 앨범을 고르면 확인을 받은 뒤 [onSend], 새 앨범은 이름을 받은 뒤 [onCreateAndSend]를 부르고 시트를 닫는다.
 *
 * @param albums 보낼 수 있는 앨범(지금 앨범은 뺀 것)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumPickerSheet(
    albums: List<AlbumSummary>,
    sourceScreen: Screen,
    imageCount: Int,
    onSend: (AlbumSummary) -> Unit,
    onCreateAndSend: (Screen, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val aspects = remember { DisplaySizes.read(context).mapValues { it.value.aspect } }
    var confirming by remember { mutableStateOf<AlbumSummary?>(null) }
    var creatingOn by remember { mutableStateOf<Screen?>(null) }
    val sections = listOf(sourceScreen) + Screen.entries.filter { it != sourceScreen }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.send_sheet_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth()) {
            for (screen in sections) {
                item(key = "header-$screen") { SectionHeader(screen) }
                items(albums.filter { it.screen == screen }, key = { it.id }) { album ->
                    AlbumRow(album, aspects.getValue(screen)) { confirming = album }
                }
                item(key = "new-$screen") {
                    ListItem(
                        leadingContent = {
                            Box(Modifier.size(width = 40.dp, height = 48.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Add, contentDescription = null)
                            }
                        },
                        modifier = Modifier.clickable { creatingOn = screen },
                    ) { Text(stringResource(R.string.album_create)) }
                }
            }
            item { Box(Modifier.height(24.dp)) }
        }
    }

    confirming?.let { album ->
        ConfirmDialog(
            title = stringResource(R.string.send_confirm_title),
            message = stringResource(R.string.send_confirm_message, album.name, imageCount),
            confirmLabel = stringResource(R.string.send_to_album),
            onConfirm = {
                onSend(album)
                onDismiss()
            },
            onDismiss = { confirming = null },
        )
    }
    creatingOn?.let { screen ->
        TextInputDialog(
            title = stringResource(R.string.album_create),
            initial = "",
            placeholder = stringResource(R.string.album_name_hint),
            confirmLabel = stringResource(R.string.album_create_confirm),
            onConfirm = { name ->
                onCreateAndSend(screen, name)
                onDismiss()
            },
            onDismiss = { creatingOn = null },
        )
    }
}

@Composable
private fun SectionHeader(screen: Screen) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 4.dp),
    ) {
        Icon(
            if (screen == Screen.OUTER) Icons.Outlined.PhoneAndroid else Icons.Outlined.TabletAndroid,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Text(
            stringResource(if (screen == Screen.OUTER) R.string.send_section_outer else R.string.send_section_inner),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun AlbumRow(album: AlbumSummary, screenAspect: Float, onClick: () -> Unit) {
    val count = stringResource(R.string.album_image_count, album.imageCount)
    val active = stringResource(R.string.album_active_badge)
    ListItem(
        leadingContent = {
            Box(
                Modifier
                    .height(48.dp)
                    .aspectRatio(screenAspect)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (album.coverMediaId != null) {
                    CroppedImage(
                        mediaId = album.coverMediaId,
                        imageWidth = album.coverWidth ?: 0,
                        imageHeight = album.coverHeight ?: 0,
                        crop = album.coverCrop,
                        screenAspect = screenAspect,
                        contentDescription = null,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        },
        supportingContent = { Text(if (album.isActive) "$count · $active" else count) },
        modifier = Modifier.clickable(onClick = onClick),
    ) { Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** 보내기 결과 문구(plan-1.1.0.md §3.2). 컴포지션 밖(이벤트 수집)에서 쓰려고 미리 읽어 둔다. */
class SendMessages private constructor(
    private val addedFormat: String,
    private val allExistFormat: String,
    private val none: String,
    private val duplicatesFormat: String,
    private val missingFormat: String,
) {
    fun format(albumName: String, result: CopyImagesResult): String {
        val head = when {
            result.added > 0 -> addedFormat.format(albumName, result.added)
            result.skippedDuplicates > 0 -> allExistFormat.format(albumName)
            else -> none
        }
        return buildList {
            add(head)
            if (result.added > 0 && result.skippedDuplicates > 0) add(duplicatesFormat.format(result.skippedDuplicates))
            if (result.skippedMissing > 0) add(missingFormat.format(result.skippedMissing))
        }.joinToString(", ")
    }

    companion object {
        @Composable
        fun load() = SendMessages(
            addedFormat = stringResource(R.string.send_result_added),
            allExistFormat = stringResource(R.string.send_result_all_exist),
            none = stringResource(R.string.send_result_none),
            duplicatesFormat = stringResource(R.string.send_result_duplicates),
            missingFormat = stringResource(R.string.send_result_missing),
        )
    }
}
