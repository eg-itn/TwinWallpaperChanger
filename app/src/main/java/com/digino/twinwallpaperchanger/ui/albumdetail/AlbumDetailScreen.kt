package com.digino.twinwallpaperchanger.ui.albumdetail

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddToPhotos
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.digino.twinwallpaperchanger.R
import com.digino.twinwallpaperchanger.appContainer
import com.digino.twinwallpaperchanger.data.db.AlbumImageItem
import com.digino.twinwallpaperchanger.data.display.DisplaySizes
import com.digino.twinwallpaperchanger.data.media.MediaAccess
import com.digino.twinwallpaperchanger.domain.model.SortCriterion
import com.digino.twinwallpaperchanger.ui.components.AlbumPickerSheet
import com.digino.twinwallpaperchanger.ui.components.CenteredMessage
import com.digino.twinwallpaperchanger.ui.components.ConfirmDialog
import com.digino.twinwallpaperchanger.ui.components.CroppedImage
import com.digino.twinwallpaperchanger.ui.components.SendMessages
import com.digino.twinwallpaperchanger.ui.components.TextInputDialog
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

/** 앨범 상세(plan.md §6.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumDetailScreen(
    albumId: Long,
    openPickerOnStart: Boolean,
    onBack: () -> Unit,
    onOpenImage: (imageId: Long) -> Unit,
) {
    val context = LocalContext.current
    val container = context.appContainer
    val viewModel = viewModel(key = "album-$albumId") {
        AlbumDetailViewModel(albumId, container.albums, container.importer, container.settings.settings) {
            container.mediaPermission.current() == MediaAccess.FULL
        }
    }
    val album by viewModel.album.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val targetAlbums by viewModel.targetAlbums.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    var renaming by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var permissionProblem by remember { mutableStateOf<MediaAccess?>(null) }
    var brokenImage by remember { mutableStateOf<AlbumImageItem?>(null) }
    var sending by remember { mutableStateOf(false) }
    var deletingSelected by remember { mutableStateOf(false) }

    // 선택 모드에서 뒤로 가기는 선택 모드만 끝낸다(plan-1.1.0.md §3.2).
    BackHandler(enabled = selection != null) { viewModel.endSelection() }

    // 사진 추가: 권한 확인 → Photo Picker → 가져오기(plan.md §1.3)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        viewModel.importPicked(uris.map { it.toString() })
    }
    val launchPicker = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        when (val access = container.mediaPermission.current()) {
            MediaAccess.FULL -> launchPicker()
            else -> permissionProblem = access
        }
    }
    val requestAdd = {
        if (container.mediaPermission.current() == MediaAccess.FULL) {
            launchPicker()
        } else {
            permissionRequest.launch(container.mediaPermission.requestPermissions)
        }
    }
    var autoPickerDone by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (openPickerOnStart && !autoPickerDone) {
            autoPickerDone = true
            requestAdd()
        }
    }

    val messages = DetailMessages.load()
    val sendMessages = SendMessages.load()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is AlbumDetailEvent.Imported -> snackbar.showSnackbar(messages.imported(event))
                is AlbumDetailEvent.Sorted -> {
                    val result = snackbar.showSnackbar(messages.sorted, actionLabel = messages.undo)
                    if (result == SnackbarResult.ActionPerformed) viewModel.undoSort(event.previousOrder)
                }
                is AlbumDetailEvent.Sent -> snackbar.showSnackbar(sendMessages.format(event.albumName, event.result))
                is AlbumDetailEvent.Deleted -> snackbar.showSnackbar(messages.deleted(event.count))
            }
        }
    }

    val screenAspect = album?.screen?.let { screen ->
        remember(screen) { DisplaySizes.read(context).getValue(screen).aspect }
    }

    Scaffold(
        topBar = {
            Column {
                val selected = selection
                if (selected != null) {
                    SelectionTopBar(
                        count = selected.size,
                        allSelected = !items.isNullOrEmpty() && selected.size == items?.size,
                        onClose = viewModel::endSelection,
                        onToggleAll = viewModel::toggleSelectAll,
                        onSend = { sending = true },
                        onDelete = { deletingSelected = true },
                    )
                } else TopAppBar(
                    title = {
                        Text(
                            album?.name.orEmpty(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { renaming = true },
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                    actions = {
                        IconButton(onClick = { renaming = true }) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.album_rename))
                        }
                        IconButton(onClick = viewModel::startSelection, enabled = !items.isNullOrEmpty()) {
                            Icon(Icons.Filled.Checklist, contentDescription = stringResource(R.string.album_select))
                        }
                        IconButton(onClick = { sorting = true }, enabled = !items.isNullOrEmpty()) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.album_sort))
                        }
                        IconButton(onClick = requestAdd, enabled = !importing) {
                            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.album_add_images))
                        }
                    },
                )
                if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val list = items
        when {
            list == null || screenAspect == null -> Unit
            list.isEmpty() -> CenteredMessage(stringResource(R.string.album_detail_empty), Modifier.padding(padding))
            else -> ImageGrid(
                items = list,
                currentImageId = album?.currentImageId,
                aspect = screenAspect,
                contentPadding = padding,
                selection = selection,
                onReorder = viewModel::reorder,
                onClick = { item ->
                    when {
                        selection != null -> viewModel.toggleSelection(item.imageId)
                        item.missing -> brokenImage = item
                        else -> onOpenImage(item.imageId)
                    }
                },
            )
        }
    }

    val sourceScreen = album?.screen
    if (sending && sourceScreen != null) {
        AlbumPickerSheet(
            albums = targetAlbums,
            sourceScreen = sourceScreen,
            imageCount = selection?.size ?: 0,
            onSend = viewModel::sendSelected,
            onCreateAndSend = viewModel::sendSelectedToNewAlbum,
            onDismiss = { sending = false },
        )
    }
    if (renaming) {
        TextInputDialog(
            title = stringResource(R.string.album_rename),
            initial = album?.name.orEmpty(),
            placeholder = stringResource(R.string.album_name_hint),
            confirmLabel = stringResource(R.string.save),
            onConfirm = viewModel::rename,
            onDismiss = { renaming = false },
        )
    }
    if (sorting) {
        SortSheet(
            onSelect = { criterion, ascending -> viewModel.sort(criterion, ascending) },
            onDismiss = { sorting = false },
        )
    }
    if (deletingSelected) {
        val count = selection?.size ?: 0
        ConfirmDialog(
            title = stringResource(R.string.delete_selected_title, count),
            message = stringResource(R.string.viewer_delete_message),
            confirmLabel = stringResource(R.string.image_remove_from_album),
            onConfirm = viewModel::deleteSelected,
            onDismiss = { deletingSelected = false },
        )
    }
    brokenImage?.let { item ->
        ConfirmDialog(
            title = stringResource(R.string.image_missing_title),
            message = stringResource(R.string.image_missing_message),
            confirmLabel = stringResource(R.string.image_remove_from_album),
            onConfirm = { viewModel.remove(item.imageId) },
            onDismiss = { brokenImage = null },
        )
    }
    permissionProblem?.let { access ->
        PermissionDialog(
            partial = access == MediaAccess.PARTIAL,
            onOpenSettings = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            },
            onDismiss = { permissionProblem = null },
        )
    }
}

private const val GRID_COLUMNS = 3
private val GRID_SIDE = 8.dp
private val GRID_EDGE = 8.dp
private val GRID_SPACING = 6.dp

/** 썸네일은 대상 화면 비율. 길게 눌러 끌면 순서를 바꾼다(plan.md §6.3). */
@Composable
private fun ImageGrid(
    items: List<AlbumImageItem>,
    currentImageId: Long?,
    aspect: Float,
    contentPadding: PaddingValues,
    selection: Set<Long>?,
    onReorder: (List<Long>) -> Unit,
    onClick: (AlbumImageItem) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var ordered by remember(items) { mutableStateOf(items) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 처음 열 때 현재 이미지가 가운데쯤 보이게 한다(plan-autoscroll.md). 처음 위치는 상태를 처음 만들 때만 쓰이고,
        // 뒤로 가기로 돌아오면 저장된 스크롤 위치가 복원된다.
        val density = LocalDensity.current
        val topPadding = contentPadding.calculateTopPadding() + GRID_EDGE
        val bottomPadding = contentPadding.calculateBottomPadding() + GRID_EDGE
        val initialIndex = with(density) {
            val cellWidth = (maxWidth - GRID_SIDE * 2 - GRID_SPACING * (GRID_COLUMNS - 1)) / GRID_COLUMNS
            GridScroll.initialIndex(
                currentIndex = items.indexOfFirst { it.imageId == currentImageId },
                columns = GRID_COLUMNS,
                viewportPx = (maxHeight - topPadding - bottomPadding).toPx(),
                cellPx = cellWidth.toPx() / aspect,
                spacingPx = GRID_SPACING.toPx(),
            )
        }
        val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = initialIndex)
        val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
            ordered = ordered.toMutableList().apply { add(to.index, removeAt(from.index)) }
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(GRID_COLUMNS),
            state = gridState,
            contentPadding = PaddingValues(start = GRID_SIDE, top = topPadding, end = GRID_SIDE, bottom = bottomPadding),
            horizontalArrangement = Arrangement.spacedBy(GRID_SPACING),
            verticalArrangement = Arrangement.spacedBy(GRID_SPACING),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(ordered, key = { it.imageId }) { item ->
                ReorderableItem(reorderState, key = item.imageId) { dragging ->
                    val scale by animateFloatAsState(if (dragging) 1.06f else 1f, label = "dragScale")
                    Thumbnail(
                        item = item,
                        isCurrent = item.imageId == currentImageId,
                        selected = selection?.contains(item.imageId),
                        aspect = aspect,
                        modifier = Modifier
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            // 선택 모드에서는 드래그 정렬을 끈다.
                            .then(
                                if (selection != null) {
                                    Modifier
                                } else {
                                    Modifier.longPressDraggableHandle(
                                        onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                        onDragStopped = { onReorder(ordered.map { it.imageId }) },
                                    )
                                },
                            )
                            .clickable { onClick(item) },
                    )
                }
            }
        }
    }
}

@Composable
/** [selected]가 null이면 선택 모드가 아니다. */
private fun Thumbnail(item: AlbumImageItem, isCurrent: Boolean, selected: Boolean?, aspect: Float, modifier: Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier
            .aspectRatio(aspect)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (selected == true) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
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
            Icon(
                Icons.Filled.Warning,
                contentDescription = stringResource(R.string.image_missing_title),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.Center).size(32.dp),
            )
        }
        if (isCurrent) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.image_current),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (selected == true) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = stringResource(R.string.image_selected),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onPrimary),
            )
        }
    }
}

/** 선택 모드 상단바(plan-1.1.0.md §3.2): 닫기, "N장 선택", 전체 선택/해제, 보내기. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    count: Int,
    allSelected: Boolean,
    onClose: () -> Unit,
    onToggleAll: () -> Unit,
    onSend: () -> Unit,
    onDelete: () -> Unit,
) {
    TopAppBar(
        title = { Text(stringResource(R.string.selection_count, count)) },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.selection_close))
            }
        },
        actions = {
            IconButton(onClick = onToggleAll) {
                if (allSelected) {
                    Icon(Icons.Filled.Deselect, contentDescription = stringResource(R.string.deselect_all))
                } else {
                    Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all))
                }
            }
            IconButton(onClick = onSend, enabled = count > 0) {
                Icon(Icons.Filled.AddToPhotos, contentDescription = stringResource(R.string.send_to_album))
            }
            IconButton(onClick = onDelete, enabled = count > 0) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortSheet(onSelect: (SortCriterion, Boolean) -> Unit, onDismiss: () -> Unit) {
    val options = listOf(
        Triple(SortCriterion.NAME, true, R.string.sort_name_asc),
        Triple(SortCriterion.NAME, false, R.string.sort_name_desc),
        Triple(SortCriterion.DATE_TAKEN, true, R.string.sort_taken_asc),
        Triple(SortCriterion.DATE_TAKEN, false, R.string.sort_taken_desc),
        Triple(SortCriterion.DATE_ADDED, true, R.string.sort_added_asc),
        Triple(SortCriterion.DATE_ADDED, false, R.string.sort_added_desc),
    )
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.album_sort),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        options.forEach { (criterion, ascending, label) ->
            ListItem(
                modifier = Modifier.clickable {
                    onSelect(criterion, ascending)
                    onDismiss()
                },
            ) { Text(stringResource(label)) }
        }
        Box(Modifier.padding(bottom = 24.dp))
    }
}

@Composable
private fun PermissionDialog(partial: Boolean, onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (partial) R.string.permission_partial_title else R.string.permission_denied_title))
        },
        text = {
            Text(stringResource(if (partial) R.string.permission_partial_message else R.string.permission_denied_message))
        },
        confirmButton = {
            TextButton(onClick = {
                onOpenSettings()
                onDismiss()
            }) { Text(stringResource(R.string.open_settings)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 스낵바 문구. 컴포지션 밖(이벤트 수집)에서 쓰려고 미리 읽어 둔다. */
private class DetailMessages(
    private val addedFormat: String,
    private val skippedFormat: String,
    private val failedFormat: String,
    val sorted: String,
    val undo: String,
    private val deletedFormat: String,
) {
    fun deleted(count: Int): String = deletedFormat.format(count)

    fun imported(event: AlbumDetailEvent.Imported): String = buildList {
        add(addedFormat.format(event.added))
        if (event.skipped > 0) add(skippedFormat.format(event.skipped))
        if (event.failed > 0) add(failedFormat.format(event.failed))
    }.joinToString(", ")

    companion object {
        @Composable
        fun load() = DetailMessages(
            addedFormat = stringResource(R.string.import_added),
            skippedFormat = stringResource(R.string.import_skipped),
            failedFormat = stringResource(R.string.import_failed),
            sorted = stringResource(R.string.sort_done),
            undo = stringResource(R.string.undo),
            deletedFormat = stringResource(R.string.delete_selected_done),
        )
    }
}
