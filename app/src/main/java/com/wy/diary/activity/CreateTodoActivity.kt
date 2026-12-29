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
import com.wy.diary.ui.screen.CreateTodoScreen
import com.wy.diary.ui.theme.DiaryAndroidTheme
import com.wy.diary.viewmodel.CreateTodoViewModel
import com.wy.diary.util.AnimationUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@AndroidEntryPoint
class CreateTodoActivity : ComponentActivity() {

    private val createTodoViewModel: CreateTodoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // 检查是否是编辑模式
        val todoId = intent.getStringExtra("todo_id")
        val isEditMode = !todoId.isNullOrBlank()

        createTodoViewModel.prepare(todoId, intent.getStringExtra("title").orEmpty(),
            if (intent.hasExtra("plan")) intent.getStringExtra("plan") else LocalDate.now().toString(),
            intent.getStringExtra("source_diary_id"))

        setContent {
            com.wy.diary.ui.screen.JournalTheme {
                val uiState by createTodoViewModel.uiState.collectAsState()
                val tagInput by createTodoViewModel.tagInput.collectAsState()

                CreateTodoScreen(
                    uiState = uiState,
                    tagInput = tagInput,
                    isEditMode = isEditMode,
                    onTitleChange = { createTodoViewModel.updateTitle(it) },
                    onDescriptionChange = { createTodoViewModel.updateDescription(it) },
                    onPriorityChange = { createTodoViewModel.updatePriority(it) },
                    onPlanChange = createTodoViewModel::plan,
                    onDueDateChange = { dateString ->
                        val localDate = dateString?.let {
                            try {
                                LocalDate.parse(it, DateTimeFormatter.ISO_LOCAL_DATE)
                            } catch (e: Exception) {
                                null
                            }
                        }
                        createTodoViewModel.updateDueDate(localDate)
                    },
                    onTagInputChange = { createTodoViewModel.updateTagInput(it) },
                    onAddTag = { createTodoViewModel.addCurrentTag() },
                    onRemoveTag = { createTodoViewModel.removeTag(it) },
                    onCategoryChange = { createTodoViewModel.updateCategory(it) },
                    onSave = { createTodoViewModel.saveTodo() },
                    onCancel = { finishWithAnimation() },
                    onTemplateSelect = { createTodoViewModel.loadTemplate(it) }
                )
            }
        }

        // 观察保存状态
        lifecycleScope.launch {
            createTodoViewModel.uiState.collect { state ->
                when {
                    state.isSaveSuccess -> {
                        val message = if (isEditMode) "待办事项更新成功" else "待办事项创建成功"
                        Toast.makeText(this@CreateTodoActivity, message, Toast.LENGTH_SHORT).show()

                        // 设置结果并返回
                        setResult(RESULT_OK)
                        finishWithAnimation()
                    }
                    !state.errorMessage.isNullOrBlank() -> {
                        Toast.makeText(this@CreateTodoActivity, state.errorMessage.displayError(), Toast.LENGTH_LONG).show()
                        createTodoViewModel.clearError()
                    }
                }
            }
        }
    }

    /**
     * 带动画的结束Activity
     */
    private fun finishWithAnimation() {
        finish()
        // 创建页面关闭时使用向底部滑出的动画
        AnimationUtils.applyActivityTransition(this, AnimationUtils.AnimationType.SLIDE_DOWN)
    }

    override fun onBackPressed() {
        super.onBackPressed()
        finishWithAnimation()
    }
}