package com.digino.twinwallpaperchanger.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Grid3x3
import androidx.compose.material.icons.filled.Window
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.digino.twinwallpaperchanger.R
import com.digino.twinwallpaperchanger.appContainer
import com.digino.twinwallpaperchanger.data.db.AlbumImageItem
import com.digino.twinwallpaperchanger.data.display.DisplaySizes
import com.digino.twinwallpaperchanger.data.media.MediaStoreSource
import com.digino.twinwallpaperchanger.domain.CropMath
import com.digino.twinwallpaperchanger.domain.model.CropGuide
import com.digino.twinwallpaperchanger.domain.model.CropRect
import kotlin.math.min
import kotlin.math.roundToInt

/** 표시 범위 편집(plan.md §6.5). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropEditorScreen(albumId: Long, imageId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val viewModel = viewModel(key = "crop-$albumId-$imageId") {
        CropEditorViewModel(albumId, imageId, container.albums, container.crops)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()

    when (val current = state) {
        CropEditorState.Loading -> Box(Modifier.fillMaxSize().background(Color.Black))
        CropEditorState.NotFound -> LaunchedEffect(Unit) { onBack() }
        is CropEditorState.Ready -> {
            val aspect = remember(current.screen) { DisplaySizes.read(context).getValue(current.screen).aspect }
            CropEditorContent(
                item = current.item,
                aspect = aspect,
                onBack = onBack,
                onSave = { rect -> viewModel.save(rect, aspect, onBack) },
            )
        }
    }
}

private val CropRectSaver = listSaver<CropRect, Float>(
    save = { listOf(it.left, it.top, it.right, it.bottom) },
    restore = { CropRect(it[0], it[1], it[2], it[3]) },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CropEditorContent(
    item: AlbumImageItem,
    aspect: Float,
    onBack: () -> Unit,
    onSave: (CropRect) -> Unit,
) {
    val context = LocalContext.current
    val initial = remember(item) { CropMath.resolve(item.crop, item.width, item.height, aspect) }
    var crop by rememberSaveable(item.imageId, stateSaver = CropRectSaver) { mutableStateOf(initial) }
    var confirmDiscard by remember { mutableStateOf(false) }
    // 가이드는 편집 화면을 열 때마다 3×3으로 시작한다(저장하지 않음, plan-1.1.0.md §2).
    var guide by rememberSaveable { mutableStateOf(CropGuide.THIRDS) }
    val changed = !CropMath.isSame(crop, initial)
    val tryExit = { if (changed) confirmDiscard = true else onBack() }
    BackHandler(enabled = changed) { confirmDiscard = true }

    // 편집용 이미지. 실제 배경은 원본에서 다시 디코드하므로 여기서는 적당한 크기로 읽는다.
    val bitmap by produceState<ImageBitmap?>(null, item.mediaId) {
        val request = ImageRequest.Builder(context)
            .data(MediaStoreSource.uriOf(item.mediaId))
            .size(EDITOR_DECODE_SIZE)
            .build()
        value = (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = tryExit) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // 가이드 전환(plan-1.1.0.md §2). 아이콘은 지금 가이드 모양이다.
                    IconButton(onClick = { guide = if (guide == CropGuide.THIRDS) CropGuide.CENTER else CropGuide.THIRDS }) {
                        Icon(
                            if (guide == CropGuide.THIRDS) Icons.Filled.Grid3x3 else Icons.Filled.Window,
                            contentDescription = stringResource(
                                if (guide == CropGuide.THIRDS) R.string.crop_guide_thirds else R.string.crop_guide_center,
                            ),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
            )
        },
        bottomBar = {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 8.dp),
            ) {
                TextButton(onClick = { crop = CropMath.defaultCrop(item.width, item.height, aspect) }) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = null, tint = Color.White)
                    Text(stringResource(R.string.crop_reset), color = Color.White, modifier = Modifier.padding(start = 8.dp))
                }
                TextButton(onClick = { onSave(crop) }) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White)
                    Text(stringResource(R.string.save), color = Color.White, modifier = Modifier.padding(start = 8.dp))
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            val image = bitmap
            if (image == null) {
                CircularProgressIndicator()
            } else {
                CropCanvas(
                    image = image,
                    imageWidth = item.width,
                    imageHeight = item.height,
                    crop = crop,
                    aspect = aspect,
                    guide = guide,
                    onCropChange = { crop = it },
                )
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            text = { Text(stringResource(R.string.crop_discard_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onBack()
                }) { Text(stringResource(R.string.crop_discard)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * 크롭 박스(대상 화면 비율)는 가운데 고정이고, 이미지를 확대·축소·이동해서 맞춘다.
 * 이미지가 박스를 항상 덮도록, 그리고 기본 크롭의 8배까지만 확대되도록 계산할 때마다 제한한다(CropMath).
 */
@Composable
private fun CropCanvas(
    image: ImageBitmap,
    imageWidth: Int,
    imageHeight: Int,
    crop: CropRect,
    aspect: Float,
    guide: CropGuide,
    onCropChange: (CropRect) -> Unit,
) {
    val margin = with(LocalDensity.current) { 24.dp.toPx() }
    val borderWidth = with(LocalDensity.current) { 2.dp.toPx() }
    val guideWidth = with(LocalDensity.current) { 1.dp.toPx() }
    val currentCrop by rememberUpdatedState(crop)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val areaWidth = with(density) { maxWidth.toPx() } - margin * 2
        val areaHeight = with(density) { maxHeight.toPx() } - margin * 2
        val boxWidth = min(areaWidth, areaHeight * aspect)
        val boxHeight = boxWidth / aspect
        val boxLeft = margin + (areaWidth - boxWidth) / 2f
        val boxTop = margin + (areaHeight - boxHeight) / 2f

        val description = stringResource(R.string.crop_area_description)
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = description }
                .pointerInput(boxWidth, boxHeight, imageWidth, imageHeight, aspect) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        var rect = currentCrop
                        if (zoom != 1f) {
                            // 손가락 사이 지점을 이미지 정규화 좌표로 바꿔 그 점을 고정한 채 확대한다.
                            val focusX = rect.left + (centroid.x - boxLeft) / boxWidth * rect.width
                            val focusY = rect.top + (centroid.y - boxTop) / boxHeight * rect.height
                            rect = CropMath.zoom(rect, zoom, focusX, focusY, imageWidth, imageHeight, aspect)
                        }
                        if (pan != Offset.Zero) {
                            // 손가락을 오른쪽으로 끌면 이미지가 따라오므로 크롭 창은 왼쪽으로 간다.
                            rect = CropMath.pan(rect, -pan.x / boxWidth * rect.width, -pan.y / boxHeight * rect.height)
                        }
                        onCropChange(rect)
                    }
                },
        ) {
            val transform = CropMath.viewTransform(crop, image.width, image.height, boxWidth)
            drawImage(
                image = image,
                dstOffset = IntOffset((boxLeft + transform.offsetX).roundToInt(), (boxTop + transform.offsetY).roundToInt()),
                dstSize = IntSize((image.width * transform.scale).roundToInt(), (image.height * transform.scale).roundToInt()),
                filterQuality = FilterQuality.Medium,
            )
            // 박스 밖은 어둡게
            val scrim = Color.Black.copy(alpha = 0.6f)
            drawRect(scrim, Offset.Zero, Size(size.width, boxTop))
            drawRect(scrim, Offset(0f, boxTop + boxHeight), Size(size.width, size.height - boxTop - boxHeight))
            drawRect(scrim, Offset(0f, boxTop), Size(boxLeft, boxHeight))
            drawRect(scrim, Offset(boxLeft + boxWidth, boxTop), Size(size.width - boxLeft - boxWidth, boxHeight))
            // 가이드(plan-1.1.0.md §2): 밝은 사진에서도 보이도록 검은 선을 먼저 넓게 깔고 흰 선을 얹는다. 테두리보다 약하게.
            for (i in 1 until guide.divisions) {
                val x = boxLeft + boxWidth * i / guide.divisions
                val y = boxTop + boxHeight * i / guide.divisions
                for ((color, width) in listOf(Color.Black.copy(alpha = 0.25f) to guideWidth * 2, Color.White.copy(alpha = 0.5f) to guideWidth)) {
                    drawLine(color, Offset(x, boxTop), Offset(x, boxTop + boxHeight), strokeWidth = width)
                    drawLine(color, Offset(boxLeft, y), Offset(boxLeft + boxWidth, y), strokeWidth = width)
                }
            }
            drawRect(Color.White, Offset(boxLeft, boxTop), Size(boxWidth, boxHeight), style = Stroke(borderWidth))
        }
    }
}

private const val EDITOR_DECODE_SIZE = 2048
