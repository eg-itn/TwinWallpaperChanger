package com.digino.twinwallpaperchanger.ui.viewer

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.AddToPhotos
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.digino.twinwallpaperchanger.R
import com.digino.twinwallpaperchanger.appContainer
import com.digino.twinwallpaperchanger.data.db.AlbumImageItem
import com.digino.twinwallpaperchanger.data.display.DisplaySizes
import com.digino.twinwallpaperchanger.data.media.MediaStoreSource
import com.digino.twinwallpaperchanger.domain.ApplyAction
import com.digino.twinwallpaperchanger.ui.components.AlbumPickerSheet
import com.digino.twinwallpaperchanger.ui.components.ConfirmDialog
import com.digino.twinwallpaperchanger.ui.components.CroppedImage
import com.digino.twinwallpaperchanger.ui.components.SendMessages
import com.digino.twinwallpaperchanger.ui.components.rememberApplyAfterPlay

/** 이미지 뷰어(plan.md §6.4, ui2.jpg). */
@Composable
fun ImageViewerScreen(albumId: Long, imageId: Long, onBack: () -> Unit, onEditCrop: (imageId: Long) -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val viewModel = viewModel(key = "viewer-$albumId") {
        ImageViewerViewModel(albumId, container.albums, container.playback, container.settings.settings)
    }
    val album by viewModel.album.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val setMessage = stringResource(R.string.viewer_set_done)
    val applyAfterPlay = rememberApplyAfterPlay()
    LaunchedEffect(viewModel) {
        viewModel.wallpaperSet.collect {
            // 배경이 적용되지 않았으면 적용 화면을 바로 연다. 그때는 스낵바를 생략한다(plan-1.1.0.md §5).
            val target = viewModel.album.value?.screen
            val action = if (target != null) applyAfterPlay.handle(target) else ApplyAction.NONE
            if (action != ApplyAction.OPEN_APPLY_SCREEN) snackbar.showSnackbar(setMessage)
        }
    }
    val targetAlbums by viewModel.targetAlbums.collectAsStateWithLifecycle()
    val sendMessages = SendMessages.load()
    LaunchedEffect(viewModel) {
        viewModel.sent.collect { (name, result) -> snackbar.showSnackbar(sendMessages.format(name, result)) }
    }

    val list = items
    val screen = album?.screen
    // 마지막 한 장을 지우면 앨범 상세로 돌아간다.
    LaunchedEffect(list) { if (list != null && list.isEmpty()) onBack() }
    if (list.isNullOrEmpty() || screen == null) return

    val aspect = remember(screen) { DisplaySizes.read(context).getValue(screen).aspect }
    val initialPage = remember { list.indexOfFirst { it.imageId == imageId }.coerceAtLeast(0) }
    val pagerState = rememberPagerState(initialPage) { list.size }
    val current = list[pagerState.currentPage.coerceIn(0, list.lastIndex)]
    var deleting by remember { mutableStateOf<AlbumImageItem?>(null) }
    // 보낼 이미지. 시트를 연 뒤 넘겨도 처음 고른 이미지를 보낸다.
    var sendingImageId by remember { mutableStateOf<Long?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // 배경: 현재 이미지를 흐리고 어둡게 깐다.
        AsyncImage(
            model = MediaStoreSource.uriOf(current.mediaId),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(40.dp),
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))

        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            ViewerTopBar(current, onBack)
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = 56.dp),
                pageSpacing = 16.dp,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { page ->
                val item = list[page]
                Box(Modifier.fillMaxSize().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .aspectRatio(aspect, matchHeightConstraintsFirst = true)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.DarkGray),
                    ) {
                        CroppedImage(
                            mediaId = item.mediaId,
                            imageWidth = item.width,
                            imageHeight = item.height,
                            crop = item.crop,
                            screenAspect = aspect,
                            contentDescription = item.displayName,
                            alpha = if (item.missing) 0.3f else 1f,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (item.missing) {
                            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
                                Text(stringResource(R.string.image_missing_title), color = Color.White)
                            }
                        }
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) {
                ViewerAction(Icons.Filled.PlayArrow, stringResource(R.string.viewer_set_wallpaper), enabled = !current.missing) {
                    viewModel.setAsWallpaper(current.imageId)
                }
                ViewerAction(Icons.Filled.Crop, stringResource(R.string.viewer_crop), enabled = !current.missing) {
                    onEditCrop(current.imageId)
                }
                ViewerAction(Icons.Filled.AddToPhotos, stringResource(R.string.send_to_album), enabled = !current.missing) {
                    sendingImageId = current.imageId
                }
                ViewerAction(Icons.Filled.Delete, stringResource(R.string.delete), enabled = true) {
                    deleting = current
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
    }

    sendingImageId?.let { imageId ->
        AlbumPickerSheet(
            albums = targetAlbums,
            sourceScreen = screen,
            imageCount = 1,
            onSend = { target -> viewModel.send(imageId, target) },
            onCreateAndSend = { targetScreen, name -> viewModel.sendToNewAlbum(imageId, targetScreen, name) },
            onDismiss = { sendingImageId = null },
        )
    }
    deleting?.let { item ->
        ConfirmDialog(
            title = stringResource(R.string.viewer_delete_title),
            message = stringResource(R.string.viewer_delete_message),
            confirmLabel = stringResource(R.string.image_remove_from_album),
            onConfirm = { viewModel.remove(item.imageId) },
            onDismiss = { deleting = null },
        )
    }
}

/** 상단: 뒤로, 폴더·파일명, 해상도·파일 크기, 원본 전체 썸네일. */
@Composable
private fun ViewerTopBar(item: AlbumImageItem, onBack: () -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = 12.dp)) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back), tint = Color.White)
        }
        Column(Modifier.weight(1f)) {
            Text(
                (item.relativePath ?: "") + item.displayName,
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val size = item.sizeBytes?.let { " · " + Formatter.formatShortFileSize(context, it) } ?: ""
            Text(
                "${item.width}×${item.height}$size",
                color = Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        AsyncImage(
            model = MediaStoreSource.uriOf(item.mediaId),
            contentDescription = stringResource(R.string.viewer_original),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .padding(start = 8.dp)
                .width(48.dp)
                .aspectRatio(0.66f)
                .border(1.dp, Color.White.copy(alpha = 0.6f)),
        )
    }
}

@Composable
private fun ViewerAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(36.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge)
    }
}
