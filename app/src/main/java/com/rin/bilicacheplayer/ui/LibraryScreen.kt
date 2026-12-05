package com.rin.bilicacheplayer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.rin.bilicacheplayer.data.BiliOnlineInfoFetcher
import com.rin.bilicacheplayer.data.OnlineInfoResult
import com.rin.bilicacheplayer.data.SettingsStore
import com.rin.bilicacheplayer.io.ShizukuState
import com.rin.bilicacheplayer.model.BiliEpisode
import com.rin.bilicacheplayer.model.BiliMediaGroup
import com.rin.bilicacheplayer.model.StreamType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    onlineInfoState: OnlineInfoResult,
    resolveCoverModel: (BiliMediaGroup) -> Any?,
    onRequestShizuku: () -> Unit,
    onRefreshShizuku: () -> Unit,
    onScanLibrary: () -> Unit,
    onSearchChange: (String) -> Unit,
    onCategoryChange: (CategoryFilter) -> Unit,
    onSortChange: (SortOption) -> Unit,
    onToggleIncomplete: () -> Unit,
    onUpdateRootPath: (String) -> Unit,
    onFetchOnlineInfo: (BiliMediaGroup, Boolean) -> Unit,
    onClearOnlineInfo: () -> Unit,
    onPlayEpisode: (BiliMediaGroup, Int) -> Unit
) {
    var showSearchBar by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showPathDialog by remember { mutableStateOf(false) }
    var selectedGroupForSheet by remember { mutableStateOf<BiliMediaGroup?>(null) }
    var selectedGroupForInfo by remember { mutableStateOf<BiliMediaGroup?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    if (showSearchBar) {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = onSearchChange,
                            placeholder = { Text("搜索标题 / UP主 / av号", fontSize = 14.sp) },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(onClick = {
                                    onSearchChange("")
                                    showSearchBar = false
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "关闭搜索")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column {
                            Text(
                                text = "Cache All Clear",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold
                            )
                            val playableCount = uiState.allGroups.count { it.hasPlayableEpisode }
                            if (uiState.hasScannedOnce) {
                                Text(
                                    text = "已发现 $playableCount 个可播项目",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (!showSearchBar) {
                        IconButton(onClick = { showSearchBar = true }) {
                            Icon(Icons.Default.Search, contentDescription = "搜索")
                        }
                    }
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "排序")
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            SortOption.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.label,
                                            color = if (option == uiState.sortOption) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    },
                                    onClick = {
                                        showSortMenu = false
                                        onSortChange(option)
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = { showPathDialog = true }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "目录设置")
                    }
                    IconButton(onClick = {
                        onRefreshShizuku()
                        onScanLibrary()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Shizuku status card when not ready (hidden during transient reconnect if cached list is visible)
            val hideConnectingBanner = uiState.shizukuState is ShizukuState.Connecting && uiState.allGroups.isNotEmpty()
            if (uiState.shizukuState !is ShizukuState.Ready && !hideConnectingBanner) {
                ShizukuStatusBanner(
                    state = uiState.shizukuState,
                    onRequestPermission = onRequestShizuku,
                    onRefresh = onRefreshShizuku
                )
            }

            if (uiState.isScanning && uiState.allGroups.isNotEmpty()) {
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                )
            }

            // Filter chips row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CategoryFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = uiState.categoryFilter == filter,
                        onClick = { onCategoryChange(filter) },
                        label = { Text(filter.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
                FilterChip(
                    selected = uiState.showIncomplete,
                    onClick = onToggleIncomplete,
                    label = { Text("显示未完整缓存") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondary,
                        selectedLabelColor = Color.White
                    )
                )
            }

            when {
                uiState.isScanning && uiState.allGroups.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "正在只读扫描缓存目录...",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                uiState.scanError != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = uiState.scanError,
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 14.sp
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = onScanLibrary) {
                                Text("重试扫描")
                            }
                        }
                    }
                }
                uiState.visibleGroups.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (uiState.hasScannedOnce) {
                                "没有找到匹配的缓存视频"
                            } else {
                                "等待 Shizuku 授权后自动扫描 B站离线目录"
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    val listState = rememberLazyListState()
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(start = 12.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(uiState.visibleGroups, key = { it.groupId }) { group ->
                                MediaGroupCard(
                                    group = group,
                                    coverModel = resolveCoverModel(group),
                                    onClick = {
                                        if (group.episodes.size == 1) {
                                            onPlayEpisode(group, 0)
                                        } else {
                                            selectedGroupForSheet = group
                                        }
                                    },
                                    onLongClick = {
                                        selectedGroupForInfo = group
                                    }
                                )
                            }
                        }
                        LazyColumnFastScrollbar(
                            listState = listState,
                            totalItems = uiState.visibleGroups.size,
                            modifier = Modifier.align(Alignment.CenterEnd)
                        )
                    }
                }
            }
        }
    }

    // Episode Picker Bottom Sheet for multi-P / bangumi
    val sheetGroup = selectedGroupForSheet
    if (sheetGroup != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedGroupForSheet = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            EpisodeSheetContent(
                group = sheetGroup,
                onSelectEpisode = { idx ->
                    selectedGroupForSheet = null
                    onPlayEpisode(sheetGroup, idx)
                }
            )
        }
    }

    if (showPathDialog) {
        PathConfigDialog(
            currentPath = uiState.rootPath,
            onDismiss = { showPathDialog = false },
            onConfirm = { newPath ->
                showPathDialog = false
                onUpdateRootPath(newPath)
            }
        )
    }

    val infoGroup = selectedGroupForInfo
    if (infoGroup != null) {
        LaunchedEffect(infoGroup.groupId) {
            onFetchOnlineInfo(infoGroup, false)
        }
        val infoSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                selectedGroupForInfo = null
                onClearOnlineInfo()
            },
            sheetState = infoSheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            MediaInfoBottomSheetContent(
                group = infoGroup,
                rootPath = uiState.rootPath,
                coverModel = resolveCoverModel(infoGroup),
                onlineInfo = onlineInfoState,
                onRefreshOnline = { onFetchOnlineInfo(infoGroup, true) }
            )
        }
    }
}

@Composable
private fun ShizukuStatusBanner(
    state: ShizukuState,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit
) {
    val (title, desc, actionLabel) = when (state) {
        ShizukuState.NotInstalled -> Triple(
            "未检测到 Shizuku",
            "Android 14 需要通过 Shizuku 只读访问 B站 Android/data 目录，请先安装并启动 Shizuku。",
            null
        )
        ShizukuState.NotRunning -> Triple(
            "Shizuku 服务未运行",
            "请先打开 Shizuku 并启动服务，然后点击刷新。",
            null
        )
        ShizukuState.PermissionDenied -> Triple(
            "需要授权 Shizuku 访问",
            "用于以只读方式读取 tv.danmaku.bili/download 缓存文件（不会修改原目录）。",
            "授权 Shizuku"
        )
        ShizukuState.Connecting -> Triple(
            "正在连接 Shizuku 服务...",
            "请稍候，正在建立只读文件通道。",
            null
        )
        is ShizukuState.Error -> Triple(
            "Shizuku 连接异常",
            state.message,
            "重试授权"
        )
        ShizukuState.Ready -> Triple("", "", null)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(text = title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = desc,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (actionLabel != null) {
                    Button(
                        onClick = onRequestPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text(actionLabel)
                    }
                }
                OutlinedButton(onClick = onRefresh) {
                    Text("刷新状态")
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaGroupCard(
    group: BiliMediaGroup,
    coverModel: Any?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(104.dp)
                    .height(64.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Movie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(26.dp)
                )
                if (coverModel != null) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = group.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (group.episodes.size > 1) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                    ) {
                        Text(
                            text = "${group.episodes.size}P",
                            color = Color.White,
                            fontSize = 9.5.sp,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = group.title,
                    fontSize = 13.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val firstEp = group.episodes.firstOrNull()
                val firstQuality = firstEp?.qualities?.firstOrNull()
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BadgePill(
                        text = if (group.isBangumi) "番剧" else "视频",
                        bgColor = if (group.isBangumi) Color(0xFF00AEEC) else Color(0xFFFB7299)
                    )
                    if (firstQuality != null) {
                        BadgePill(
                            text = "${firstQuality.codecHint} ${firstQuality.qualityLabel}".trim(),
                            bgColor = MaterialTheme.colorScheme.surfaceVariant,
                            textColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!group.hasPlayableEpisode) {
                        BadgePill(
                            text = "未完成",
                            bgColor = MaterialTheme.colorScheme.errorContainer,
                            textColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }

                val metaLine = buildString {
                    if (group.ownerName.isNotBlank()) {
                        append(group.ownerName).append(" · ")
                    }
                    append(formatSize(group.totalBytes))
                    val totalDm = group.episodes.sumOf { it.danmakuCount }
                    if (totalDm > 0) {
                        append(" · ${totalDm}弹幕")
                    }
                }
                Text(
                    text = metaLine,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BadgePill(
    text: String,
    bgColor: Color,
    textColor: Color = Color.White
) {
    Surface(
        color = bgColor.copy(alpha = 0.9f),
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun LazyColumnFastScrollbar(
    listState: LazyListState,
    totalItems: Int,
    modifier: Modifier = Modifier
) {
    val visibleCount by remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.size }
    }
    if (totalItems <= 1 || (visibleCount > 0 && totalItems <= visibleCount)) return

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var showThumb by remember { mutableStateOf(false) }
    var trackHeightPx by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(listState.isScrollInProgress, isDragging) {
        if (listState.isScrollInProgress || isDragging) {
            showThumb = true
        } else {
            delay(1800L)
            showThumb = false
        }
    }

    val thumbAlpha by animateFloatAsState(
        targetValue = if (showThumb) 1f else 0f,
        label = "fastScrollbarAlpha"
    )

    val density = LocalDensity.current
    val fallbackStridePx = remember(density) { with(density) { 82.dp.toPx() } }
    val thumbHeightPx = remember(density) { with(density) { 56.dp.toPx() } }
    val verticalPadPx = remember(density) { with(density) { 8.dp.toPx() } }

    val scrollMetrics by remember(listState, totalItems, fallbackStridePx) {
        derivedStateOf {
            val info = listState.layoutInfo
            val itemsInfo = info.visibleItemsInfo
            val avgItemSize = if (itemsInfo.isNotEmpty()) {
                itemsInfo.sumOf { it.size }.toFloat() / itemsInfo.size.toFloat()
            } else {
                fallbackStridePx - info.mainAxisItemSpacing
            }
            val stride = (avgItemSize + info.mainAxisItemSpacing).coerceAtLeast(1f)
            val viewportH = (info.viewportEndOffset - info.viewportStartOffset).toFloat().coerceAtLeast(1f)
            val totalScrollable = (totalItems * stride - viewportH).coerceAtLeast(1f)
            val currentOffset = listState.firstVisibleItemIndex * stride + listState.firstVisibleItemScrollOffset
            val fraction = (currentOffset / totalScrollable).coerceIn(0f, 1f)
            Triple(stride, totalScrollable, fraction)
        }
    }

    val latestMetrics by rememberUpdatedState(scrollMetrics)

    // Coalesce drag updates cleanly on every frame without stacking coroutines
    LaunchedEffect(isDragging, totalItems) {
        if (!isDragging) return@LaunchedEffect
        snapshotFlow { dragFraction }.collectLatest { f ->
            val (stride, totalScrollable, _) = latestMetrics
            val targetPx = (f * totalScrollable).coerceIn(0f, totalScrollable)
            val targetIdx = (targetPx / stride).toInt().coerceIn(0, totalItems - 1)
            val targetOffset = (targetPx - targetIdx * stride).roundToInt().coerceAtLeast(0)
            listState.scrollToItem(targetIdx, targetOffset)
        }
    }

    val activeFraction = if (isDragging) dragFraction else scrollMetrics.third
    val usableRangePx = (trackHeightPx - thumbHeightPx - verticalPadPx * 2f).coerceAtLeast(1f)
    val thumbOffsetY = (verticalPadPx + activeFraction * usableRangePx).roundToInt()

    Box(
        modifier = modifier
            .fillMaxHeight()
            .alpha(thumbAlpha)
    ) {
        if (isDragging) {
            val previewIdx = (dragFraction * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
            Surface(
                color = Color(0xDD1A1D24),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(x = with(density) { -36.dp.roundToPx() }, y = thumbOffsetY) }
            ) {
                Text(
                    text = "${previewIdx + 1} / $totalItems",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(32.dp)
                .onSizeChanged { sz -> trackHeightPx = sz.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(totalItems) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val liveTrackH = size.height.toFloat().coerceAtLeast(1f)
                        val liveUsable = (liveTrackH - thumbHeightPx - verticalPadPx * 2f).coerceAtLeast(1f)
                        val currentThumbTop = verticalPadPx + latestMetrics.third * liveUsable
                        val grabOffsetInThumb = if (
                            down.position.y >= currentThumbTop &&
                            down.position.y <= currentThumbTop + thumbHeightPx
                        ) {
                            down.position.y - currentThumbTop
                        } else {
                            thumbHeightPx * 0.5f
                        }

                        dragFraction = ((down.position.y - verticalPadPx - grabOffsetInThumb) / liveUsable)
                            .coerceIn(0f, 1f)
                        isDragging = true

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                if (!change.pressed) break
                                change.consume()
                                dragFraction = ((change.position.y - verticalPadPx - grabOffsetInThumb) / liveUsable)
                                    .coerceIn(0f, 1f)
                            }
                        } finally {
                            isDragging = false
                        }
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 4.dp)
                    .offset { IntOffset(x = 0, y = thumbOffsetY) }
                    .width(if (isDragging) 9.dp else 6.dp)
                    .height(56.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(
                        if (isDragging) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.White.copy(alpha = 0.55f)
                        }
                    )
            )
        }
    }
}

@Composable
private fun EpisodeSheetContent(
    group: BiliMediaGroup,
    onSelectEpisode: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = group.title,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "共 ${group.episodes.size} 个分集，点击直接播放",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.height(360.dp)
        ) {
            itemsIndexed(group.episodes) { idx, ep: BiliEpisode ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = ep.hasPlayableMedia) { onSelectEpisode(idx) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ep.episodeLabel,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (ep.hasPlayableMedia) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                }
                            )
                            val detail = buildString {
                                val q = ep.qualities.firstOrNull()
                                if (q != null) {
                                    append(q.qualityLabel).append(" (").append(q.codecHint).append(")")
                                    if (ep.qualities.size > 1) {
                                        append(" 等${ep.qualities.size}个画质")
                                    }
                                    append(" · ").append(formatSize(q.totalBytes))
                                } else {
                                    append("无可用视频文件（未完成缓存）")
                                }
                                if (ep.danmakuPath != null && ep.danmakuCount > 0) {
                                    append(" · ${ep.danmakuCount}弹幕")
                                }
                            }
                            Text(
                                text = detail,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (ep.hasPlayableMedia) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "播放",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PathConfigDialog(
    currentPath: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var pathInput by remember { mutableStateOf(currentPath) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("缓存根目录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "默认为 B站官方离线缓存目录（需 Shizuku 只读权限）：",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pathInput,
                    onValueChange = { pathInput = it },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = { pathInput = SettingsStore.DEFAULT_BILI_DOWNLOAD_PATH },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("恢复默认 B站路径")
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(pathInput) }) {
                Text("保存并扫描")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        "%.2f GB".format(mb / 1024.0)
    } else {
        "%.1f MB".format(mb)
    }
}

@Composable
private fun MediaInfoBottomSheetContent(
    group: BiliMediaGroup,
    rootPath: String,
    coverModel: Any?,
    onlineInfo: OnlineInfoResult,
    onRefreshOnline: () -> Unit
) {
    val context = LocalContext.current
    val biliUrl = remember(group.groupId) { BiliOnlineInfoFetcher.buildBilibiliUrl(group) }
    val localDir = remember(rootPath, group.groupId) {
        rootPath.trimEnd('/') + "/" + group.groupId
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header with thumbnail and title
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(60.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Movie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )
                if (coverModel != null) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = group.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (group.isBangumi) "番剧 · ${group.episodes.size} 集" else "UP主视频 · ${group.episodes.size} P",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Quick action chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (biliUrl != null) {
                OutlinedButton(
                    onClick = {
                        copyTextToClipboard(context, "B站链接", biliUrl)
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("复制链接", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(biliUrl)))
                        } catch (_: Throwable) {
                            Toast.makeText(context, "无法打开浏览器或B站客户端", Toast.LENGTH_SHORT).show()
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("打开原页面", fontSize = 12.sp)
                }
            }
            OutlinedButton(
                onClick = {
                    copyTextToClipboard(context, "本地路径", localDir)
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("复制路径", fontSize = 12.sp)
            }
        }

        // Section 1: Local Cache Metadata
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "本地缓存信息",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                InfoRow("缓存目录", localDir)
                val idText = buildList {
                    if (group.isBangumi) add("ss${group.groupId.removePrefix("s_")}")
                    if (group.avid > 0L) add("av${group.avid}")
                    if (group.bvid.isNotBlank()) add(group.bvid)
                }.joinToString(" · ").ifEmpty { group.groupId }
                InfoRow("视频标识", idText)

                if (group.ownerName.isNotBlank()) {
                    InfoRow("缓存UP主", group.ownerName)
                }
                if (group.typeTag.isNotBlank()) {
                    InfoRow("缓存标记", group.typeTag)
                }

                val firstEp = group.episodes.firstOrNull()
                val totalDurationMs = group.episodes.sumOf { it.totalTimeMillis }
                val totalDm = group.episodes.sumOf { it.danmakuCount }
                val hasDanmakuFile = group.episodes.any { it.danmakuPath != null }
                val allCompleted = group.episodes.all { it.isCompleted }

                InfoRow("占用体积", formatSize(group.totalBytes))
                if (totalDurationMs > 0L) {
                    InfoRow("总时长", formatTimeMs(totalDurationMs))
                }
                InfoRow("完成状态", if (allCompleted) "完整缓存" else "存在未完成分集")

                if (group.createTimeStamp > 0L) {
                    InfoRow("首次缓存", formatTimestampMs(group.createTimeStamp))
                }
                if (group.latestUpdateStamp > 0L) {
                    InfoRow("最近更新", formatTimestampMs(group.latestUpdateStamp))
                }

                val allQualities = group.episodes.flatMap { it.qualities }
                if (allQualities.isNotEmpty()) {
                    val sampleQ = firstEp?.qualities?.firstOrNull() ?: allQualities.first()
                    val formatDesc = when (sampleQ.streamType) {
                        StreamType.DASH -> {
                            val hasAudio = sampleQ.audioPath != null
                            if (hasAudio) "DASH (video.m4s + audio.m4s)" else "DASH (仅视频)"
                        }
                        StreamType.SEGMENTED -> {
                            "旧版分段 (${sampleQ.segmentPaths.size} 段 ${sampleQ.codecHint})"
                        }
                    }
                    InfoRow("媒体格式", formatDesc)
                    val qualityDesc = allQualities
                        .map { "${it.qualityLabel}(${it.codecHint})" }
                        .distinct()
                        .joinToString(" / ")
                    InfoRow("可用画质", qualityDesc)
                    if (allQualities.any { it.isDrmProtected }) {
                        InfoRow("DRM 加密", "检测到加密标记")
                    }
                } else {
                    InfoRow("媒体格式", "无有效媒体文件")
                }

                InfoRow(
                    "弹幕文件",
                    if (hasDanmakuFile) "有 danmaku.xml（${totalDm} 条）" else "无"
                )
                InfoRow(
                    "本地封面",
                    if (group.localCoverPath != null) "有（cover.jpg）" else "无（使用在线/占位）"
                )
            }
        }

        // Section 2: Online Bilibili Metadata
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "线上 B站信息",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    IconButton(
                        onClick = onRefreshOnline,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "重新查询",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                when (onlineInfo) {
                    OnlineInfoResult.Idle, OnlineInfoResult.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "正在查询 B站线上状态与数据...",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    is OnlineInfoResult.VideoOnline -> {
                        BadgePill(text = "线上正常可访问", bgColor = Color(0xFF2E7D32))
                        Spacer(Modifier.height(2.dp))
                        InfoRow("线上标题", onlineInfo.title)
                        val onlineIds = buildList {
                            if (onlineInfo.bvid.isNotBlank()) add(onlineInfo.bvid)
                            if (onlineInfo.avid > 0L) add("av${onlineInfo.avid}")
                        }.joinToString(" · ")
                        if (onlineIds.isNotBlank()) InfoRow("视频编号", onlineIds)
                        if (onlineInfo.ownerName.isNotBlank()) {
                            val uidPart = if (onlineInfo.ownerMid > 0L) " (UID:${onlineInfo.ownerMid})" else ""
                            InfoRow("UP主", "${onlineInfo.ownerName}$uidPart")
                        }
                        if (onlineInfo.tname.isNotBlank()) InfoRow("分区", onlineInfo.tname)
                        if (onlineInfo.pubDateSec > 0L) {
                            InfoRow("发布时间", formatTimestampMs(onlineInfo.pubDateSec * 1000L))
                        }
                        InfoRow(
                            "互动数据",
                            "播放 ${formatStatCount(onlineInfo.view)} · 弹幕 ${formatStatCount(onlineInfo.danmaku)} · 点赞 ${formatStatCount(onlineInfo.like)} · 投币 ${formatStatCount(onlineInfo.coin)} · 收藏 ${formatStatCount(onlineInfo.favorite)}"
                        )
                        if (onlineInfo.desc.isNotBlank()) {
                            InfoRow("视频简介", onlineInfo.desc)
                        }
                    }
                    is OnlineInfoResult.BangumiOnline -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BadgePill(text = "线上正常可访问", bgColor = Color(0xFF2E7D32))
                            if (onlineInfo.badge.isNotBlank()) {
                                BadgePill(text = onlineInfo.badge, bgColor = Color(0xFFFB7299))
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        InfoRow("番剧名称", onlineInfo.title)
                        if (onlineInfo.score > 0.0) {
                            InfoRow("评分", "${onlineInfo.score} 分（${formatStatCount(onlineInfo.scoreCount)} 人评分）")
                        }
                        if (onlineInfo.statusText.isNotBlank()) {
                            InfoRow("连载状态", onlineInfo.statusText)
                        }
                        InfoRow(
                            "播放追番",
                            "总播放 ${formatStatCount(onlineInfo.views)} · 追番 ${formatStatCount(onlineInfo.favorites)}"
                        )
                        if (onlineInfo.episodeCount > 0) {
                            InfoRow("线上正片", "${onlineInfo.episodeCount} 集")
                        }
                        if (onlineInfo.evaluate.isNotBlank()) {
                            InfoRow("番剧简介", onlineInfo.evaluate)
                        }
                    }
                    is OnlineInfoResult.Unavailable -> {
                        BadgePill(text = "线上已失效 / 不可见", bgColor = Color(0xFFD84315))
                        Spacer(Modifier.height(2.dp))
                        InfoRow("接口返回", "code ${onlineInfo.code}（${onlineInfo.reason}）")
                        Text(
                            text = "该视频线上可能已下架、设为仅自己可见或区域受限，当前仅保留在本机离线缓存中。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    is OnlineInfoResult.Error -> {
                        Text(
                            text = onlineInfo.message,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                        OutlinedButton(onClick = onRefreshOnline) {
                            Text("重试查询", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp)
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
}

private fun formatTimestampMs(tsMs: Long): String {
    if (tsMs <= 0L) return "-"
    return try {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(tsMs))
    } catch (_: Throwable) {
        tsMs.toString()
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private fun formatStatCount(count: Long): String {
    return when {
        count >= 100_000_000L -> "%.2f亿".format(count / 100_000_000.0)
        count >= 10_000L -> "%.1f万".format(count / 10_000.0)
        else -> count.toString()
    }
}
