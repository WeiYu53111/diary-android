package com.wy.diary.activity

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.wy.diary.ui.theme.DiaryAndroidTheme
import com.wy.diary.ui.screen.LoginScreen
import com.wy.diary.viewmodel.LoginViewModel
import com.wy.diary.util.AnimationUtils
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class LoginActivity : ComponentActivity() {
    
    private val syncViewModel: com.wy.diary.viewmodel.SyncViewModel by viewModels()
    private val viewModel: LoginViewModel by viewModels()
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        enableEdgeToEdge()
        setContent {
            DiaryAndroidTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val uiState by viewModel.uiState.collectAsState()
                    
                    LoginScreen(
                        uiState = uiState,
                        importButton = { com.wy.diary.ui.screen.ArchiveButton(syncViewModel,!uiState.isLoading) },
                        onOffline = viewModel::startOffline,
                        onLoginClick = viewModel::pair
                    )
                    
                    // 监听登录状态，登录成功后跳转
                    LaunchedEffect(uiState.isLoginSuccess) {
                        if (uiState.isLoginSuccess) {
                            navigateToMainActivity()
                        }
                    }
                }
            }
        }
    }
    
    /**
     * 导航到主页面
     */
    private fun navigateToMainActivity() {
        // 创建 Intent
        val intent = Intent(this, WriteActivity::class.java)

        if (viewModel.justPaired) {
            val settings = Intent(this, DiaryHistoryActivity::class.java).putExtra("show_sync",true)
            startActivities(arrayOf(intent,settings))
            finish()
            return
        }

        // 登录成功后使用缩放淡入动画，给用户更好的体验
        AnimationUtils.startActivityWithAnimation(
            this,
            intent,
            AnimationUtils.AnimationType.FADE_SCALE
        )

        // 结束当前页面，防止用户按返回键返回登录页
        finish()
    }
}