package com.wy.diary.activity

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.wy.diary.R
import com.wy.diary.ui.screen.TodoListScreen
import com.wy.diary.ui.theme.DiaryAndroidTheme
import com.wy.diary.viewmodel.TodoListViewModel
import com.wy.diary.util.AnimationUtils
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class TodoActivity : ComponentActivity() {

    private val todoListViewModel: TodoListViewModel by viewModels()

    private var resumed = false
    private val editor = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { if (it.resultCode == RESULT_OK) todoListViewModel.draft("") }

    override fun onResume() {
        super.onResume()
        if (resumed) todoListViewModel.refresh()
        resumed = true
    }

    private val syncCenter: com.wy.diary.viewmodel.SyncViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            DiaryAndroidTheme {
                com.wy.diary.ui.screen.SyncHost(syncCenter) { openSync ->
                    TodoListScreen(
                        viewModel = todoListViewModel,
                        onSync = openSync,
                        onNavigateToCreate = { title, plan ->
                            editor.launch(Intent(this, CreateTodoActivity::class.java)
                                .putExtra("title", title).putExtra("plan", plan))
                        },
                        onSource = { entry ->
                            startActivity(Intent(this, DiaryDetailActivity::class.java).putExtra("DIARY_RECORD", entry))
                        },
                        onNavigateToEdit = { todo ->
                            navigateToEditTodo(todo.todoId)
                        },
                        onNavigateToWrite = {
                            navigateToWritePage()
                        },
                        onNavigateToHistory = {
                            navigateToHistoryPage()
                        },
                    )
                }
            }
        }
    }

    /**
     * 导航到写日记页面
     */
    private fun navigateToWritePage() {
        val intent = Intent(this, WriteActivity::class.java)
        // 平级页面切换，向左滑动
        AnimationUtils.startActivityWithAnimation(
            this,
            intent,
            AnimationUtils.AnimationType.SLIDE_LEFT_TO_RIGHT
        )
    }

    /**
     * 导航到历史页面
     */
    private fun navigateToHistoryPage() {
        val intent = Intent(this, DiaryHistoryActivity::class.java)
        // 平级页面切换，向右滑动
        AnimationUtils.startActivityWithAnimation(
            this,
            intent,
            AnimationUtils.AnimationType.SLIDE_RIGHT_TO_LEFT
        )
    }

    /**
     * 导航到编辑待办页面
     */
    private fun navigateToEditTodo(todoId: String) {
        val intent = Intent(this, CreateTodoActivity::class.java)
        intent.putExtra("todo_id", todoId)
        // 编辑页面使用从底部滑入的动画
        AnimationUtils.startActivityWithAnimation(
            this,
            intent,
            AnimationUtils.AnimationType.SLIDE_UP
        )
    }

    override fun onBackPressed() {
        super.onBackPressed()
        // 返回时使用增强的左滑动画
        AnimationUtils.applyActivityTransition(this, AnimationUtils.AnimationType.SLIDE_LEFT_TO_RIGHT)
    }
}
