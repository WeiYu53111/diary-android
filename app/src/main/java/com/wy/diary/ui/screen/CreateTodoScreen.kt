package com.wy.diary.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wy.diary.components.TagChip
import com.wy.diary.components.PriorityIndicator
import com.wy.diary.data.model.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 创建/编辑待办事项页面
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateTodoScreen(
    uiState: CreateTodoUiState,
    tagInput: String,
    isEditMode: Boolean = false,
    onTitleChange: (String) -> Unit = {},
    onDescriptionChange: (String) -> Unit = {},
    onPriorityChange: (TodoPriority) -> Unit = {},
    onPlanChange: (String?) -> Unit = {},
    onDueDateChange: (String?) -> Unit = {},
    onTagInputChange: (String) -> Unit = {},
    onAddTag: () -> Unit = {},
    onRemoveTag: (String) -> Unit = {},
    onCategoryChange: (String) -> Unit = {},
    onSave: () -> Unit = {},
    onCancel: () -> Unit = {},
    onTemplateSelect: (TodoTemplate) -> Unit = {}
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(if (isEditMode) "编辑待办事项" else "创建待办事项")
                },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = "关闭")
                    }
                },
                actions = {
                    TextButton(
                        onClick = onSave,
                        enabled = uiState.title.isNotBlank() && !uiState.isSaving && !uiState.isLoading
                    ) {
                        if (uiState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(if (isEditMode) "更新" else "保存")
                        }
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 快速模板选择（仅创建模式）
            if (!isEditMode) {
                QuickTemplateSection(onTemplateSelect = onTemplateSelect)
            }

            // 标题输入
            OutlinedTextField(
                value = uiState.title,
                onValueChange = onTitleChange,
                label = { Text("待办事项标题") },
                placeholder = { Text("接下来要做什么？") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = uiState.title.isBlank() && uiState.showValidation
            )

            // 描述输入
            OutlinedTextField(
                value = uiState.description,
                onValueChange = onDescriptionChange,
                label = { Text("描述（可选）") },
                placeholder = { Text("补充细节或备注") },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 112.dp),
                maxLines = 5
            )

            // 优先级选择
            PrioritySelectionSection(
                selectedPriority = uiState.priority,
                onPriorityChange = onPriorityChange
            )

            // 到期日期选择
            DueDateSelectionSection("计划日期", uiState.plannedDate, onPlanChange)
            Spacer(Modifier.height(14.dp))
            DueDateSelectionSection("截止日期",
                selectedDate = uiState.dueDate,
                onDateChange = onDueDateChange
            )

            // 标签输入
            TagInputSection(
                tags = uiState.tags,
                tagInput = tagInput,
                onTagInputChange = onTagInputChange,
                onAddTag = onAddTag,
                onRemoveTag = onRemoveTag
            )

            // 分类选择
            CategorySelectionSection(
                selectedCategory = uiState.category,
                onCategoryChange = onCategoryChange
            )

            // 底部空间，避免被键盘遮挡
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun QuickTemplateSection(
    onTemplateSelect: (TodoTemplate) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = "快速模板",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(TodoTemplate.values()) { template ->
                    AssistChip(
                        onClick = { onTemplateSelect(template) },
                        label = { Text(template.displayName) },
                        leadingIcon = {
                            Icon(
                                imageVector = template.icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PrioritySelectionSection(
    selectedPriority: TodoPriority,
    onPriorityChange: (TodoPriority) -> Unit
) {
    Column {
        Text(
            text = "优先级",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(TodoPriority.values()) { priority ->
                FilterChip(
                    selected = selectedPriority == priority,
                    onClick = { onPriorityChange(priority) },
                    label = { Text(priority.displayName) },
                    leadingIcon = {
                        PriorityIndicator(
                            priority = priority,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun DueDateSelectionSection(
    heading: String,
    selectedDate: String?,
    onDateChange: (String?) -> Unit
) {
    val today = LocalDate.now()
    val quickDates = listOf(
        "今天" to today.format(DateTimeFormatter.ISO_LOCAL_DATE),
        "明天" to today.plusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE),
        "7 天后" to today.plusDays(7).format(DateTimeFormatter.ISO_LOCAL_DATE),
        "14 天后" to today.plusDays(14).format(DateTimeFormatter.ISO_LOCAL_DATE)
    )

    Column {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 无日期选项
            item {
                FilterChip(
                    selected = selectedDate == null,
                    onClick = { onDateChange(null) },
                    label = { Text("无日期") }
                )
            }

            item {
                val context = androidx.compose.ui.platform.LocalContext.current
                TextButton(onClick = {
                    val start = selectedDate?.let { LocalDate.parse(it) } ?: today
                    android.app.DatePickerDialog(context, { _, y, m, d ->
                        onDateChange(LocalDate.of(y, m + 1, d).toString())
                    }, start.year, start.monthValue - 1, start.dayOfMonth).show()
                }) { Text("选择日期") }
            }
            // 快速日期选项
            items(quickDates) { (label, date) ->
                FilterChip(
                    selected = selectedDate == date,
                    onClick = { onDateChange(date) },
                    label = { Text(label) }
                )
            }
        }

        // 显示选中的具体日期
        selectedDate?.let { date ->
            val formattedDate = try {
                val parsedDate = LocalDate.parse(date, DateTimeFormatter.ISO_LOCAL_DATE)
                parsedDate.format(DateTimeFormatter.ofPattern("yyyy年MM月dd日"))
            } catch (e: Exception) {
                null
            }

            formattedDate?.let { formatted ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "选中日期: $formatted",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TagInputSection(
    tags: List<String>,
    tagInput: String,
    onTagInputChange: (String) -> Unit,
    onAddTag: () -> Unit,
    onRemoveTag: (String) -> Unit
) {
    Column {
        Text(
            text = "标签",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(8.dp))

        // 标签输入框
        OutlinedTextField(
            value = tagInput,
            onValueChange = onTagInputChange,
            label = { Text("添加标签") },
            placeholder = { Text("输入标签名称") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            trailingIcon = {
                if (tagInput.isNotBlank()) {
                    IconButton(onClick = onAddTag) {
                        Icon(Icons.Default.Add, contentDescription = "添加标签")
                    }
                }
            }
        )

        // 已添加的标签
        if (tags.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(tags) { tag ->
                    InputChip(
                        selected = false,
                        onClick = { },
                        label = { Text(tag) },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "删除标签",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onRemoveTag(tag) }
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CategorySelectionSection(
    selectedCategory: String,
    onCategoryChange: (String) -> Unit
) {
    val categories = listOf("工作", "生活", "学习", "健康", "购物", "其他")

    Column {
        Text(
            text = "分类",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(categories) { category ->
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { onCategoryChange(if (selectedCategory == category) "" else category) },
                    label = { Text(category) }
                )
            }
        }
    }
}