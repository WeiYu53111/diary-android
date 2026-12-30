package com.wy.diary.activity

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import com.wy.diary.R
import com.wy.diary.ui.screen.DiaryScreen
import com.wy.diary.ui.theme.DiaryAndroidTheme
import com.wy.diary.viewmodel.DiaryViewModel
import com.wy.diary.viewmodel.LoginViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import com.wy.diary.util.AnimationUtils
import com.wy.diary.util.startActivityWithSlideAnimation
import com.wy.diary.util.finishWithAnimation

@AndroidEntryPoint
class WriteActivity : ComponentActivity() {
    // 创建一个共享的 ViewModel
    private val diaryViewModel: DiaryViewModel by viewModels()

    // 创建一个共享的 ViewModel
    private val loginViewModel: LoginViewModel by viewModels()

    // 定义照片选择启动器
    private lateinit var photoPickerLauncher: ActivityResultLauncher<PickVisualMediaRequest>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 初始化界面
        initializeUI()
    }

    private fun initializeUI() {
        // 初始化照片选择器
        photoPickerLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let {
                diaryViewModel.addPhoto(it)
            }
        }

        enableEdgeToEdge()
        setContent {
            DiaryAndroidTheme {
                val uiState by diaryViewModel.uiState.collectAsState()

                DiaryScreen(
                    uiState = uiState,
                    onAddPhotoClick = { openPhotoPicker() },
                    onRemovePhoto = { diaryViewModel.removePhoto(it) },
                    onEditorContentChange = { diaryViewModel.updateEditorContent(it) },
                    onAddressChange = { diaryViewModel.updateAddress(it) },
                    onSaveClick = { 
                        // 保存日记
                        diaryViewModel.saveDiary()
                    },
                    onNavigateToHistory = { navigateToHistoryPage() },
                    onNavigateToTodo = { navigateToTodoPage() }
                )
            }
        }
        
        // 观察保存状态并显示提示
        lifecycleScope.launch {
            diaryViewModel.uiState.collect { state ->
                if (state.isSaveSuccess) {
                    Toast.makeText(this@WriteActivity, "已保存到本机，联网后自动同步", Toast.LENGTH_SHORT).show()
                    if (state.editing) finish()
                    diaryViewModel.clearSaveSuccessFlag() // 清除保存成功标志
                }
                
                state.error?.let { error ->
                    Toast.makeText(this@WriteActivity, error.displayError(), Toast.LENGTH_LONG).show()
                    diaryViewModel.clearError() // 清除错误信息
                }
            }
        }
    }

    override fun onStop() {
        diaryViewModel.flush()
        super.onStop()
    }

    private fun openPhotoPicker() {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(PickVisualMedia.ImageOnly)
        )
    }

    // 添加导航到历史页面的方法
    private fun navigateToHistoryPage() {
        val intent = Intent(this, DiaryHistoryActivity::class.java)
        // 使用增强的滑动动画，从左到右表示平级切换
        AnimationUtils.startActivityWithAnimation(
            this,
            intent,
            AnimationUtils.AnimationType.SLIDE_RIGHT_TO_LEFT
        )
    }

    // 添加导航到待办列表页面的方法
    private fun navigateToTodoPage() {
        val intent = Intent(this, TodoActivity::class.java)
        // 使用增强的滑动动画，从右到左表示平级切换
        AnimationUtils.startActivityWithAnimation(
            this,
            intent,
            AnimationUtils.AnimationType.SLIDE_RIGHT_TO_LEFT
        )
    }

    // 重写back按钮方法添加动画
    override fun onBackPressed() {
        super.onBackPressed()
        // 返回时使用向左滑出的增强动画
        AnimationUtils.applyActivityTransition(this, AnimationUtils.AnimationType.SLIDE_LEFT_TO_RIGHT)
    }
}