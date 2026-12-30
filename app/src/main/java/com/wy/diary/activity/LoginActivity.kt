package com.wy.diary.activity

import android.app.ActivityOptions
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
import androidx.lifecycle.lifecycleScope
import com.wy.diary.R
import com.wy.diary.ui.theme.DiaryAndroidTheme
import com.wy.diary.ui.screen.LoginScreen
import com.wy.diary.viewmodel.LoginViewModel
import com.wy.diary.util.AnimationUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class LoginActivity : ComponentActivity() {
    
    private val syncViewModel: com.wy.diary.viewmodel.SyncViewModel by viewModels()
    private val viewModel: LoginViewModel by viewModels()
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // 使用 lifecycleScope 异步检查登录状态
//        lifecycleScope.launch {
//            viewModel.checkLoginStatus() // 调用无参数的检查方法，它会更新 uiState
//            // 不在这里直接导航，而是让 LaunchedEffect 监听状态变化
//        }
        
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
                        importButton = { com.wy.diary.ui.screen.ArchiveButton(syncViewModel) },
                        onLoginClick = { viewModel.performWeChatLogin() },
                        onTermsClick = { viewModel.openTermsOfService() },
                        onPrivacyClick = { viewModel.openPrivacyPolicy() }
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