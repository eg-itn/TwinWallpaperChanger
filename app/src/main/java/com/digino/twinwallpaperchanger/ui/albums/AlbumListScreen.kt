package com.digino.twinwallpaperchanger.ui.albums

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Card
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.digino.twinwallpaperchanger.R
import com.digino.twinwallpaperchanger.appContainer
import com.digino.twinwallpaperchanger.data.db.AlbumSummary
import com.digino.twinwallpaperchanger.data.display.DisplaySizes
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.ui.components.CenteredMessage
import com.digino.twinwallpaperchanger.ui.components.ConfirmDialog
import com.digino.twinwallpaperchanger.ui.components.CroppedImage
import com.digino.twinwallpaperchanger.ui.components.MainTopBar
import com.digino.twinwallpaperchanger.ui.components.MediaPermissionBanner
import com.digino.twinwallpaperchanger.ui.components.TextInputDialog
import com.digino.twinwallpaperchanger.ui.components.WallpaperApplyBanner
import com.digino.twinwallpaperchanger.ui.components.rememberApplyAfterPlay
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** 앨범 탭(외부/내부, plan.md §6.2). */
@Composable
fun AlbumListScreen(
    screen: Screen,
    onOpenAlbum: (albumId: Long, openPicker: Boolean) -> Unit,
    onHelp: () -> Unit,
) {
    val container = LocalContext.current.appContainer
    val viewModel = viewModel(key = "albums-$screen") {
        AlbumListViewModel(screen, container.albums, container.playback, container.settings.settings)
    }
    val albums by viewModel.albumList.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val screenAspect = remember(screen) { DisplaySizes.read(context).getValue(screen).aspect }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<AlbumSummary?>(null) }
    val applyAfterPlay = rememberApplyAfterPlay()
    LaunchedEffect(viewModel) {
        viewModel.started.collect { applyAfterPlay.handle(screen) }
    }

    val title = stringResource(if (screen == Screen.OUTER) R.string.tab_outer_albums else R.string.tab_inner_albums)
    Scaffold(
        topBar = { MainTopBar(title, onHelp) },
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.album_create))
            }
        },
        floatingActionButtonPosition = FabPosition.Center,
    ) { padding ->
        Column(Modifier.padding(padding)) {
            WallpaperApplyBanner(Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp))
            MediaPermissionBanner(
                visible = albums.orEmpty().any { it.imageCount > 0 },
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp),
            )
            AlbumList(
                albums = albums,
                screenAspect = screenAspect,
                onOpenAlbum = onOpenAlbum,
                onStartOrNext = { album ->
                    if (album.isActive) viewModel.nextImage() else viewModel.startAlbum(album.id)
                },
                onDelete = { deleting = it },
                onReorder = viewModel::reorder,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (creating) {
        TextInputDialog(
            title = stringResource(R.string.album_create),
            initial = "",
            placeholder = stringResource(R.string.album_name_hint),
            confirmLabel = stringResource(R.string.album_create_confirm),
            onConfirm = { name -> viewModel.createAlbum(name) { id -> onOpenAlbum(id, true) } },
            onDismiss = { creating = false },
        )
    }
    deleting?.let { album ->
        ConfirmDialog(
            title = stringResource(R.string.album_delete_title, album.name),
            message = if (album.isActive) stringResource(R.string.album_delete_active_warning) else null,
            confirmLabel = stringResource(R.string.delete),
            onConfirm = { viewModel.deleteAlbum(album.id) },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun AlbumList(
    albums: List<AlbumSummary>?,
    screenAspect: Float,
    onOpenAlbum: (albumId: Long, openPicker: Boolean) -> Unit,
    onStartOrNext: (AlbumSummary) -> Unit,
    onDelete: (AlbumSummary) -> Unit,
    onReorder: (List<Long>) -> Unit,
    modifier: Modifier,
) {
    val haptic = LocalHapticFeedback.current
    var ordered by remember(albums) { mutableStateOf(albums.orEmpty()) }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        ordered = ordered.toMutableList().apply { add(to.index, removeAt(from.index)) }
        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    Box(modifier) {
        when {
            albums == null -> Unit
            albums.isEmpty() -> CenteredMessage(stringResource(R.string.album_list_empty))
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(ordered, key = { it.id }) { album ->
                    ReorderableItem(reorderState, key = album.id) { dragging ->
                        val scale by animateFloatAsState(if (dragging) 1.03f else 1f, label = "dragScale")
                        AlbumCard(
                            album = album,
                            screenAspect = screenAspect,
                            onClick = { onOpenAlbum(album.id, false) },
                            onStartOrNext = { onStartOrNext(album) },
                            onDelete = { onDelete(album) },
                            // 카드를 길게 눌러 끌면 순서를 바꾼다(plan-1.1.0.md §4). 클릭은 핸들 뒤에 붙인다.
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .longPressDraggableHandle(
                                    onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                    onDragStopped = { onReorder(ordered.map { it.id }) },
                                ),
                        )
                    }
                }
            }
        }
    }
}

/** ui.jpg를 참고한 앨범 카드. 배경은 앨범의 현재 이미지. */
@Composable
private fun AlbumCard(
    album: AlbumSummary,
    screenAspect: Float,
    onClick: () -> Unit,
    onStartOrNext: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Card(
        shape = shape,
        modifier = modifier
            .clip(shape)
            .clickable(onClick = onClick)
            .fillMaxWidth()
            .aspectRatio(2.4f)
            .then(
                if (album.isActive) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), shape) else Modifier,
            ),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (album.coverMediaId != null) {
                // 표시 범위(화면 비율)를 적용한 뒤 카드 비율로 가운데를 채운다.
                CroppedImage(
                    mediaId = album.coverMediaId,
                    imageWidth = album.coverWidth ?: 0,
                    imageHeight = album.coverHeight ?: 0,
                    crop = album.coverCrop,
                    screenAspect = screenAspect,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.2f), Color.Black.copy(alpha = 0.55f)),
                        ),
                    ),
            )
            Column(Modifier.align(Alignment.TopStart).padding(16.dp)) {
                Text(
                    album.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.album_image_count, album.imageCount),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }
            if (album.isActive) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                ) {
                    Text(
                        stringResource(R.string.album_active_badge),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Row(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                CardAction(
                    icon = if (album.isActive) Icons.Filled.SkipNext else Icons.Filled.PlayArrow,
                    label = stringResource(if (album.isActive) R.string.album_next_image else R.string.album_start),
                    enabled = album.imageCount > 0,
                    onClick = onStartOrNext,
                )
                CardAction(Icons.Filled.Delete, stringResource(R.string.delete), enabled = true, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun CardAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val tint = if (enabled) Color.White else Color.White.copy(alpha = 0.4f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(32.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge)
    }
}
