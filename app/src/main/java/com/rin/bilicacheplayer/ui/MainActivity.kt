package com.rin.bilicacheplayer.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rin.bilicacheplayer.BiliCacheApp
import com.rin.bilicacheplayer.io.ShizukuState
import com.rin.bilicacheplayer.player.PlaybackSessionStore
import com.rin.bilicacheplayer.player.PlayerActivity
import com.rin.bilicacheplayer.ui.theme.BiliCachePlayerTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val viewModel: LibraryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                splashScreenView.remove()
            }
        }
        enableEdgeToEdge()

        setContent {
            BiliCachePlayerTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val onlineInfoState by viewModel.onlineInfoState.collectAsStateWithLifecycle()

                var showSplash by remember { mutableStateOf(true) }
                var minTimeReached by remember { mutableStateOf(false) }

                LaunchedEffect(showSplash) {
                    val insetsController = WindowInsetsControllerCompat(window, window.decorView)
                    insetsController.isAppearanceLightStatusBars = showSplash
                    insetsController.isAppearanceLightNavigationBars = showSplash
                }

                LaunchedEffect(Unit) {
                    delay(1350L)
                    minTimeReached = true
                    delay(1650L)
                    showSplash = false
                }

                LaunchedEffect(
                    minTimeReached,
                    uiState.allGroups,
                    uiState.hasScannedOnce,
                    uiState.isScanning,
                    uiState.shizukuState
                ) {
                    val needsUserAction = uiState.shizukuState is ShizukuState.NotInstalled ||
                        uiState.shizukuState is ShizukuState.NotRunning ||
                        uiState.shizukuState is ShizukuState.PermissionDenied ||
                        uiState.shizukuState is ShizukuState.Error
                    val readyToReveal = uiState.allGroups.isNotEmpty() ||
                        (uiState.hasScannedOnce && !uiState.isScanning) ||
                        needsUserAction
                    if (minTimeReached && readyToReveal) {
                        showSplash = false
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    LibraryScreen(
                        uiState = uiState,
                        onlineInfoState = onlineInfoState,
                        resolveCoverModel = viewModel::resolveCoverModel,
                        onRequestShizuku = viewModel::requestShizukuPermission,
                        onRefreshShizuku = { viewModel.refreshShizukuStatus(forceRetry = true) },
                        onScanLibrary = viewModel::scanLibrary,
                        onSearchChange = viewModel::updateSearchQuery,
                        onCategoryChange = viewModel::updateCategory,
                        onSortChange = viewModel::updateSort,
                        onToggleIncomplete = viewModel::toggleShowIncomplete,
                        onUpdateRootPath = viewModel::updateRootPath,
                        onFetchOnlineInfo = viewModel::fetchOnlineInfo,
                        onClearOnlineInfo = viewModel::clearOnlineInfo,
                        onPlayEpisode = { group, epIndex ->
                            val app = application as BiliCacheApp
                            val needsShizuku = uiState.rootPath.contains("Android/data/", ignoreCase = true)
                            if (needsShizuku && !app.shizukuManager.isReady()) {
                                Toast.makeText(this@MainActivity, "正在连接缓存通道，请稍候再试", Toast.LENGTH_SHORT).show()
                            } else {
                                PlaybackSessionStore.setSession(group, epIndex)
                                startActivity(Intent(this@MainActivity, PlayerActivity::class.java))
                            }
                        }
                    )

                    NostalgicSplashOverlay(visible = showSplash)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshShizukuStatus()
    }
}
