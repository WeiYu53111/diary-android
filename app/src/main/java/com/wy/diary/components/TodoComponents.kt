package com.wy.diary.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wy.diary.data.model.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 待办列表项组件
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TodoListItem(
    todo: TodoItem,
    isSelected: Boolean = false,
    isMultiSelectMode: Boolean = false,
    onToggleComplete: (Boolean) -> Unit = {},
    onItemClick: () -> Unit = {},
    onLongClick: () -> Unit = {},
    onEditClick: () -> Unit = {},
    onDeleteClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val backgroundColor by animateColorAsState(
        targetValue = when {
            isSelected -> MaterialTheme.colorScheme.primaryContainer
            todo.isCompleted -> MaterialTheme.colorScheme.surfaceVariant
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(300),
        label = "backgroundColor"
    )

    val contentAlpha = if (todo.isCompleted) 0.6f else 1f

    Card(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onItemClick,
                onLongClick = onLongClick
            )
            .animateContentSize(),
        colors = CardDefaults.cardColors(containerColor = backgroundColor),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isSelected) 2.dp else 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, top = 8.dp, end = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // 完成状态复选框或选择框
            if (isMultiSelectMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onItemClick() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary
                    )
                )
            } else {
                Checkbox(
                    checked = todo.isCompleted,
                    onCheckedChange = onToggleComplete,
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary
                    )
                )
            }

            // 主要内容
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 标题行
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = todo.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                        textDecoration = if (todo.isCompleted) TextDecoration.LineThrough else null,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    // 优先级指示器
                    PriorityIndicator(
                        priority = todo.priority,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }

                // 描述
                if (!todo.description.isNullOrBlank()) {
                    Text(
                        text = todo.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 标签
                val labels = (listOfNotNull(todo.category) + todo.tags).distinct()
                if (labels.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(labels.take(3)) { tag -> // 最多显示3个标签
                            TagChip(
                                text = tag,
                                modifier = Modifier
                            )
                        }

                        if (labels.size > 3) {
                            item {
                                TagChip(
                                    text = "+${labels.size - 3}",
                                    isMore = true
                                )
                            }
                        }
                    }
                }

                // 底部信息行
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // 到期日期
                    todo.dueDate?.let { dueDate ->
                        DueDateChip(
                            dueDate = dueDate,
                            isCompleted = todo.isCompleted
                        )
                    }

                    Spacer(Modifier.weight(1f))
                    // 操作按钮（非多选模式）
                    if (!isMultiSelectMode) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = onEditClick,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "编辑",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            IconButton(
                                onClick = onDeleteClick,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "删除",
                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 优先级指示器
 */
@Composable
fun PriorityIndicator(
    priority: TodoPriority,
    modifier: Modifier = Modifier
) {
    val color = Color(priority.colorValue)
    val icon = when (priority) {
        TodoPriority.LOW -> Icons.Outlined.KeyboardArrowDown
        TodoPriority.MEDIUM -> Icons.Outlined.Remove
        TodoPriority.HIGH -> Icons.Outlined.KeyboardArrowUp
        TodoPriority.URGENT -> Icons.Filled.PriorityHigh
    }

    Box(
        modifier = modifier
            .size(28.dp)
            .background(
                color = color.copy(alpha = 0.1f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = priority.displayName,
            tint = color,
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * 标签芯片
 */
@Composable
fun TagChip(
    text: String,
    isMore: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (isMore)
            MaterialTheme.colorScheme.outline.copy(alpha = 0.1f)
        else
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (isMore)
                MaterialTheme.colorScheme.onSurfaceVariant
            else
                MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * 到期日期芯片
 */
@Composable
fun DueDateChip(
    dueDate: String,
    isCompleted: Boolean = false,
    modifier: Modifier = Modifier
) {
    val today = LocalDate.now()
    val dueDateParsed = try {
        LocalDate.parse(dueDate, DateTimeFormatter.ISO_LOCAL_DATE)
    } catch (e: Exception) {
        null
    }

    val (color, icon, text) = dueDateParsed?.let { date ->
        when {
            isCompleted -> Triple(
                MaterialTheme.colorScheme.outline,
                Icons.Default.CheckCircle,
                "已完成"
            )
            date.isBefore(today) -> Triple(
                MaterialTheme.colorScheme.error,
                Icons.Default.Warning,
                "已逾期"
            )
            date.isEqual(today) -> Triple(
                MaterialTheme.colorScheme.primary,
                Icons.Default.Today,
                "今天"
            )
            date.isEqual(today.plusDays(1)) -> Triple(
                MaterialTheme.colorScheme.secondary,
                Icons.Default.Schedule,
                "明天"
            )
            else -> Triple(
                MaterialTheme.colorScheme.onSurfaceVariant,
                Icons.Default.CalendarToday,
                date.format(DateTimeFormatter.ofPattern("MM/dd"))
            )
        }
    } ?: Triple(
        MaterialTheme.colorScheme.onSurfaceVariant,
        Icons.Default.CalendarToday,
        dueDate
    )

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.1f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color
            )
        }
    }
}

/**
 * 筛选标签栏
 */
@Composable
fun TodoFilterTabs(
    currentFilter: TodoFilterType,
    onFilterChanged: (TodoFilterType) -> Unit,
    modifier: Modifier = Modifier
) {
    ScrollableTabRow(
        selectedTabIndex = TodoFilterType.values().indexOf(currentFilter),
        modifier = modifier,
        edgePadding = 0.dp
    ) {
        TodoFilterType.values().forEach { filterType ->
            Tab(
                selected = currentFilter == filterType,
                onClick = { onFilterChanged(filterType) },
                text = {
                    Text(
                        text = filterType.displayName,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            )
        }
    }
}

/**
 * 搜索栏
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodoSearchBar(
    searchQuery: String,
    onSearchQueryChanged: (String) -> Unit,
    placeholder: String = "搜索...",
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchQueryChanged,
        placeholder = { Text(placeholder) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "搜索"
            )
        },
        trailingIcon = {
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { onSearchQueryChanged("") }) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = "清除搜索"
                    )
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier
    )
}

/**
 * 空状态视图
 */
@Composable
fun EmptyTodoView(
    filterType: TodoFilterType,
    onCreateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (icon, title, subtitle) = when (filterType) {
        TodoFilterType.ALL -> Triple(
            Icons.Default.Assignment,
            "暂无待办事项",
            "记下想做的事，完成后就能勾选。"
        )
        TodoFilterType.ACTIVE -> Triple(
            Icons.Default.CheckCircleOutline,
            "没有待完成的事项",
            "所有事项都已完成，真棒！"
        )
        TodoFilterType.COMPLETED -> Triple(
            Icons.Default.TaskAlt,
            "暂无已完成事项",
            "完成待办事项后会出现在这里"
        )
        TodoFilterType.HIGH_PRIORITY -> Triple(
            Icons.Default.PriorityHigh,
            "没有高优先级事项",
            "高优先级的待办事项会显示在这里"
        )
        TodoFilterType.DUE_TODAY -> Triple(
            Icons.Default.Today,
            "今天没有到期事项",
            "今天到期的待办事项会显示在这里"
        )
        TodoFilterType.OVERDUE -> Triple(
            Icons.Default.Warning,
            "没有逾期事项",
            "逾期的待办事项会显示在这里"
        )
    }

    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )

        if (filterType == TodoFilterType.ALL) {
            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onCreateClick,
                modifier = Modifier
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("创建待办事项")
            }
        }
    }
}