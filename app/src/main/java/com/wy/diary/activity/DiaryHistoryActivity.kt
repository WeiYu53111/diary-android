package com.wy.diary.activity

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import com.wy.diary.R
import com.wy.diary.BuildConfig
import com.wy.diary.data.model.DiaryItem
import com.wy.diary.data.model.DiaryRecord
import com.wy.diary.ui.screen.DiaryHistoryScreen
import com.wy.diary.ui.theme.DiaryAndroidTheme
import com.wy.diary.viewmodel.DiaryHistoryViewModel
import com.wy.diary.util.AnimationUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class DiaryHistoryActivity : ComponentActivity() {
    // 使用带缓存的 ViewModel
    private val viewModel: DiaryHistoryViewModel by viewModels()

    private val syncCenter: com.wy.diary.viewmodel.SyncViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val started = android.os.SystemClock.elapsedRealtime()
        // 在首次 Compose 组合前启动本地查询。
        val localState = viewModel.uiState
        setContent {
            DiaryAndroidTheme {
                val uiState by localState.collectAsState()
                
                androidx.compose.runtime.LaunchedEffect(uiState.diaryItems.isNotEmpty()) {
                    if (BuildConfig.DEBUG && uiState.diaryItems.isNotEmpty()) {
                        androidx.compose.runtime.withFrameNanos { }
                        android.util.Log.d("JournalTiming", "local frame ms=" +
                            (android.os.SystemClock.elapsedRealtime() - started))
                    }
                }
                com.wy.diary.ui.screen.SyncHost(syncCenter,intent.getBooleanExtra("show_sync",false)) { openSync ->
                    DiaryHistoryScreen(
                        uiState = uiState,
                        onSync = openSync,
                        onRefresh = { viewModel.refreshData() },
                        onLoadMore = { viewModel.loadMoreData() },
                        onDiaryClick = { diary ->
                            if (diary.pendingSync) startActivity(Intent(this, WriteActivity::class.java)
                                .putExtra("pending_id",diary.diaryId))
                            else navigateToDiaryDetail(diary)
                        },
                        onDeleteClick = { diary -> viewModel.deleteDiary(diary) },
                        onImageClick = { imageUrls, clickedIndex -> navigateToImagePreview(imageUrls, clickedIndex) },
                        onWriteClick = { navigateToWriteDiary() },
                        onBackupClick = { navigateToDataBackup() },
                        onNavigateToTodo = { navigateToTodoPage() }
                    )
                }
            }
        }
        
        // 观察错误消息并显示 Toast
        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                state.errorMessage?.let { message ->
                    Toast.makeText(this@DiaryHistoryActivity, message.displayError(), Toast.LENGTH_SHORT).show()
                    viewModel.clearError() // 清除错误消息
                }
            }
        }
    }
    
    private fun navigateToDiaryDetail(diary:DiaryItem) {
        val intent = Intent(this, DiaryDetailActivity::class.java).apply {
            putExtra("DIARY_RECORD", diary)
        }
        // 详情页面使用从底部滑入的动画
        AnimationUtils.startActivityWithAnimation(
            this,
            intent,
            AnimationUtils.AnimationType.SLIDE_UP
        )
    }
    
    private fun navigateToImagePreview(imageUrls: List<String>, clickedIndex: Int) {
        val intent = Intent(this, ImagePreviewActivity::class.java).apply {
            putStringArrayListExtra("IMAGE_URLS", ArrayList(imageUrls))
            putExtra("CURRENT_POSITION", clickedIndex)
        }
        startActivity(intent)
    }
    
    private fun navigateToWriteDiary() {
        val intent = Intent(this, WriteActivity::class.java)
        // 主标签页切换，向左滑动
        AnimationUtils.startActivityWithAnimation(
            this,
            intent,
            AnimationUtils.AnimationType.SLIDE_LEFT_TO_RIGHT
        )
    }
    
    private val backupLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { if (it.resultCode == RESULT_OK) viewModel.refreshData() }

    private fun navigateToDataBackup() {
        backupLauncher.launch(Intent(this, DataBackupActivity::class.java))
    }

    private fun navigateToTodoPage() {
        val intent = Intent(this, TodoActivity::class.java)
        // 主标签页切换，向左滑动
        AnimationUtils.startActivityWithAnimation(
            this,
            intent,
            AnimationUtils.AnimationType.SLIDE_LEFT_TO_RIGHT
        )
    }

    // 重写 finish() 方法以添加返回动画
    override fun finish() {
        super.finish()
        // 返回时使用增强的左滑动画
        AnimationUtils.applyActivityTransition(this, AnimationUtils.AnimationType.SLIDE_LEFT_TO_RIGHT)
    }
}
