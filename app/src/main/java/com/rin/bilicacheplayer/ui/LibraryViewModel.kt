package com.rin.bilicacheplayer.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rin.bilicacheplayer.BiliCacheApp
import com.rin.bilicacheplayer.data.BiliDirectoryScanner
import com.rin.bilicacheplayer.data.BiliOnlineInfoFetcher
import com.rin.bilicacheplayer.data.OnlineInfoResult
import com.rin.bilicacheplayer.data.SettingsStore
import com.rin.bilicacheplayer.io.ShizukuState
import com.rin.bilicacheplayer.model.BiliMediaGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

enum class CategoryFilter(val label: String) {
    ALL("全部"),
    VIDEO("视频"),
    BANGUMI("番剧")
}

enum class SortOption(val label: String) {
    LATEST("最新缓存"),
    OLDEST("最早缓存"),
    SIZE_DESC("体积最大"),
    TITLE("标题")
}

data class LibraryUiState(
    val shizukuState: ShizukuState = ShizukuState.NotRunning,
    val rootPath: String = SettingsStore.DEFAULT_BILI_DOWNLOAD_PATH,
    val isScanning: Boolean = false,
    val scanError: String? = null,
    val allGroups: List<BiliMediaGroup> = emptyList(),
    val visibleGroups: List<BiliMediaGroup> = emptyList(),
    val searchQuery: String = "",
    val categoryFilter: CategoryFilter = CategoryFilter.ALL,
    val sortOption: SortOption = SortOption.LATEST,
    val showIncomplete: Boolean = false,
    val hasScannedOnce: Boolean = false
)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BiliCacheApp
    private val scanCacheFile = File(app.filesDir, "library_scan_cache_v2.json")

    @Volatile
    private var hasLiveScanned = false

    @Volatile
    private var activeOnlineGroupId: String? = null

    private val _onlineInfoState = MutableStateFlow<OnlineInfoResult>(OnlineInfoResult.Idle)
    val onlineInfoState: StateFlow<OnlineInfoResult> = _onlineInfoState.asStateFlow()

    private val _uiState = MutableStateFlow(
        LibraryUiState(
            shizukuState = app.shizukuManager.state.value,
            rootPath = app.settingsStore.getCacheRootPath()
        )
    )
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        loadCachedLibraryAsync()
        viewModelScope.launch {
            app.shizukuManager.state.collect { shizukuState ->
                _uiState.update { it.copy(shizukuState = shizukuState) }
                if (shizukuState is ShizukuState.Ready && !hasLiveScanned) {
                    scanLibrary()
                }
            }
        }
    }

    private fun loadCachedLibraryAsync() {
        viewModelScope.launch {
            val expectedRoot = _uiState.value.rootPath
            val cachedGroups = withContext(Dispatchers.IO) {
                try {
                    if (!scanCacheFile.isFile) return@withContext emptyList()
                    val obj = JSONObject(scanCacheFile.readText(Charsets.UTF_8))
                    if (obj.optString("rootPath") != expectedRoot) return@withContext emptyList()
                    val groupsJson = obj.optString("groupsJson", "")
                    if (groupsJson.isBlank()) emptyList() else BiliDirectoryScanner.parseScanJson(groupsJson)
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            if (cachedGroups.isNotEmpty() && !hasLiveScanned) {
                _uiState.update { state ->
                    val next = state.copy(
                        allGroups = cachedGroups,
                        hasScannedOnce = true
                    )
                    next.copy(visibleGroups = applyFilters(next))
                }
            }
        }
    }

    private fun saveCachedLibrary(rootPath: String, groupsJson: String) {
        try {
            val payload = JSONObject().apply {
                put("rootPath", rootPath)
                put("groupsJson", groupsJson)
            }.toString()
            val tmpFile = File(scanCacheFile.parentFile, "${scanCacheFile.name}.tmp")
            tmpFile.writeText(payload, Charsets.UTF_8)
            if (!tmpFile.renameTo(scanCacheFile)) {
                scanCacheFile.writeText(payload, Charsets.UTF_8)
                tmpFile.delete()
            }
        } catch (_: Throwable) {
        }
    }

    fun requestShizukuPermission() {
        app.shizukuManager.requestPermission()
    }

    fun refreshShizukuStatus(forceRetry: Boolean = false) {
        app.shizukuManager.refreshStatus(forceRetry = forceRetry)
    }

    fun scanLibrary() {
        val currentRoot = _uiState.value.rootPath
        val provider = app.activeFileProvider()
        val isDefaultBiliPath = currentRoot.contains("Android/data/", ignoreCase = true)
        if (isDefaultBiliPath && !app.shizukuManager.isReady()) {
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, scanError = null) }
            val result = withContext(Dispatchers.IO) {
                try {
                    if (!provider.directoryExists(currentRoot)) {
                        Result.failure(IllegalStateException("目录不存在或无法访问：$currentRoot"))
                    } else {
                        val json = provider.scanDownloadDir(currentRoot)
                        val groups = BiliDirectoryScanner.parseScanJson(json)
                        saveCachedLibrary(currentRoot, json)
                        Result.success(groups)
                    }
                } catch (t: Throwable) {
                    Result.failure(t)
                }
            }

            result.fold(
                onSuccess = { groups ->
                    hasLiveScanned = true
                    _uiState.update { state ->
                        val next = state.copy(
                            isScanning = false,
                            scanError = null,
                            allGroups = groups,
                            hasScannedOnce = true
                        )
                        next.copy(visibleGroups = applyFilters(next))
                    }
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        state.copy(
                            isScanning = false,
                            scanError = err.message ?: "扫描失败",
                            hasScannedOnce = true
                        )
                    }
                }
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { state ->
            val next = state.copy(searchQuery = query)
            next.copy(visibleGroups = applyFilters(next))
        }
    }

    fun updateCategory(category: CategoryFilter) {
        _uiState.update { state ->
            val next = state.copy(categoryFilter = category)
            next.copy(visibleGroups = applyFilters(next))
        }
    }

    fun updateSort(sort: SortOption) {
        _uiState.update { state ->
            val next = state.copy(sortOption = sort)
            next.copy(visibleGroups = applyFilters(next))
        }
    }

    fun toggleShowIncomplete() {
        _uiState.update { state ->
            val next = state.copy(showIncomplete = !state.showIncomplete)
            next.copy(visibleGroups = applyFilters(next))
        }
    }

    fun updateRootPath(path: String) {
        val prevPath = _uiState.value.rootPath
        app.settingsStore.saveCacheRootPath(path)
        val saved = app.settingsStore.getCacheRootPath()
        hasLiveScanned = false
        if (saved != prevPath) {
            _uiState.update {
                it.copy(
                    rootPath = saved,
                    allGroups = emptyList(),
                    visibleGroups = emptyList(),
                    hasScannedOnce = false
                )
            }
        } else {
            _uiState.update { it.copy(rootPath = saved, hasScannedOnce = false) }
        }
        scanLibrary()
    }

    fun resolveCoverModel(group: BiliMediaGroup): Any? {
        val local = group.localCoverPath
        if (!local.isNullOrBlank()) {
            return app.resolveMediaUrl(local)
        }
        return group.remoteCoverUrl
    }

    fun fetchOnlineInfo(group: BiliMediaGroup, forceRefresh: Boolean = false) {
        activeOnlineGroupId = group.groupId
        _onlineInfoState.value = OnlineInfoResult.Loading
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                BiliOnlineInfoFetcher.fetch(group, forceRefresh = forceRefresh)
            }
            if (activeOnlineGroupId == group.groupId) {
                _onlineInfoState.value = result
            }
        }
    }

    fun clearOnlineInfo() {
        activeOnlineGroupId = null
        _onlineInfoState.value = OnlineInfoResult.Idle
    }

    private fun applyFilters(state: LibraryUiState): List<BiliMediaGroup> {
        val q = state.searchQuery.trim()
        val filtered = state.allGroups.filter { g ->
            val incompleteOk = state.showIncomplete || g.hasPlayableEpisode
            val categoryOk = when (state.categoryFilter) {
                CategoryFilter.ALL -> true
                CategoryFilter.VIDEO -> !g.isBangumi
                CategoryFilter.BANGUMI -> g.isBangumi
            }
            val queryOk = if (q.isEmpty()) {
                true
            } else {
                g.title.contains(q, ignoreCase = true) ||
                    g.ownerName.contains(q, ignoreCase = true) ||
                    g.groupId.contains(q, ignoreCase = true) ||
                    g.episodes.any { it.episodeLabel.contains(q, ignoreCase = true) }
            }
            incompleteOk && categoryOk && queryOk
        }

        return when (state.sortOption) {
            SortOption.LATEST -> filtered.sortedByDescending { it.latestUpdateStamp }
            SortOption.OLDEST -> filtered.sortedBy { it.latestUpdateStamp }
            SortOption.SIZE_DESC -> filtered.sortedByDescending { it.totalBytes }
            SortOption.TITLE -> filtered.sortedBy { it.title.lowercase() }
        }
    }
}
