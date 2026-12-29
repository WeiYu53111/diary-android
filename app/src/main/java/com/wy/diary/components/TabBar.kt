package com.wy.diary.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.wy.diary.ui.theme.DiaryAndroidTheme

/**
 * 增强的标签项数据模型
 * @param id 唯一标识符，用于区分不同的标签页
 * @param icon 未选中状态的图标
 * @param selectedIcon 选中状态的图标，默认与icon相同
 * @param label 标签文本
 * @param route 路由路径，用于导航
 * @param badgeCount Badge数量，0表示不显示Badge
 * @param isEnabled 是否可点击
 */
data class TabItemData(
    val id: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
    val label: String,
    val route: String,
    val badgeCount: Int = 0,
    val isEnabled: Boolean = true
)

/**
 * 标签导航事件封装
 */
sealed class TabNavigationEvent {
    data class Navigate(val route: String, val tabId: String) : TabNavigationEvent()
    data class Refresh(val tabId: String) : TabNavigationEvent()
}

/**
 * 灵活的底部导航栏，支持动态标签配置和路由导航
 * @param currentRoute 当前激活的路由
 * @param tabItems 标签项列表
 * @param onNavigationEvent 导航事件回调
 * @param modifier 修饰符
 * @param showLabels 是否显示标签文本
 * @param animationEnabled 是否启用动画效果
 */
@Composable
fun FlexibleTabBar(
    currentRoute: String,
    tabItems: List<TabItemData>,
    onNavigationEvent: (TabNavigationEvent) -> Unit,
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
    animationEnabled: Boolean = true
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 0.dp,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(WindowInsets.navigationBars.asPaddingValues())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (showLabels) 64.dp else 48.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            tabItems.forEach { item ->
                val isSelected = currentRoute == item.route
                val onClick = {
                    if (item.isEnabled) {
                        if (isSelected) {
                            // 如果点击的是当前页面，触发刷新事件
                            onNavigationEvent(TabNavigationEvent.Refresh(item.id))
                        } else {
                            // 否则导航到新页面
                            onNavigationEvent(TabNavigationEvent.Navigate(item.route, item.id))
                        }
                    }
                }
                
                FlexibleTabItem(
                    tabData = item,
                    isSelected = isSelected,
                    onClick = onClick,
                    showLabel = showLabels,
                    animationEnabled = animationEnabled,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * 兼容性包装器 - 保持向后兼容
 * @deprecated 请使用 FlexibleTabBar 替代
 */
@Deprecated(
    message = "请使用 FlexibleTabBar 以获得更好的灵活性",
    replaceWith = ReplaceWith("FlexibleTabBar")
)
@Composable
fun CustomTabBar(
    activeIndex: Int,
    onTabSelected: (Int) -> Unit,
    onWriteClick: () -> Unit = {},
    onHistoryClick: () -> Unit = {},
    items: List<TabItemData> = TabConfigurations.LEGACY_TABS
) {
    // 转换为新的格式
    val legacyItems = items.mapIndexed { index, item ->
        TabItemData(
            id = "tab_$index",
            icon = item.icon,
            selectedIcon = item.selectedIcon,
            label = item.label,
            route = "route_$index",
            badgeCount = item.badgeCount,
            isEnabled = item.isEnabled
        )
    }

    FlexibleTabBar(
        currentRoute = "route_$activeIndex",
        tabItems = legacyItems,
        onNavigationEvent = { event ->
            when (event) {
                is TabNavigationEvent.Navigate -> {
                    val index = event.tabId.removePrefix("tab_").toIntOrNull() ?: 0
                    onTabSelected(index)
                    when (index) {
                        0 -> onWriteClick()
                        1 -> onHistoryClick()
                    }
                }
                is TabNavigationEvent.Refresh -> {
                    val index = event.tabId.removePrefix("tab_").toIntOrNull() ?: 0
                    when (index) {
                        0 -> onWriteClick()
                        1 -> onHistoryClick()
                    }
                }
            }
        }
    )
}

/**
 * 增强的标签项组件，支持Badge和禁用状态
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FlexibleTabItem(
    tabData: TabItemData,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    animationEnabled: Boolean = true
) {
    val icon = if (isSelected) tabData.selectedIcon else tabData.icon
    val alpha = if (tabData.isEnabled) 1f else 0.6f

    // 使用动画平滑过渡颜色变化
    val backgroundColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                      else androidx.compose.ui.graphics.Color.Transparent,
        animationSpec = if (animationEnabled) tween(300) else tween(0),
        label = "backgroundColor"
    )
    
    val textColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primary 
                      else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = if (animationEnabled) tween(300) else tween(0),
        label = "textColor"
    )
    
    // 创建语义化的无障碍描述
    val stateDescription = if (isSelected) "已选择" else "未选择"
    val enabledDescription = if (!tabData.isEnabled) "，已禁用" else ""
    val badgeDescription = if (tabData.badgeCount > 0) "，有 ${tabData.badgeCount} 个通知" else ""
    val tabDescription = "${tabData.label}$stateDescription$enabledDescription$badgeDescription"
    
    // 添加涟漪效果
    val interactionSource = remember { MutableInteractionSource() }
    
    Box(
        modifier = modifier
            .fillMaxHeight()
            .semantics {
                contentDescription = tabDescription
                role = Role.Tab
            }
            .combinedClickable(
                onClick = onClick,
                enabled = tabData.isEnabled,
                indication = if (tabData.isEnabled) rememberRipple(bounded = true) else null,
                interactionSource = interactionSource
            )
            .padding(horizontal = 4.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(backgroundColor)
                .padding(
                    horizontal = 6.dp,
                    vertical = 8.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            if (showLabel) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    // Badge支持的图标
                    BadgedBox(
                        badge = {
                            if (tabData.badgeCount > 0) {
                                Badge {
                                    Text(
                                        text = if (tabData.badgeCount > 99) "99+" else tabData.badgeCount.toString(),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = textColor.copy(alpha = alpha),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Text(
                        text = tabData.label,
                        maxLines = 1,
                        color = textColor.copy(alpha = alpha),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            } else {
                // 只显示图标模式
                BadgedBox(
                    badge = {
                        if (tabData.badgeCount > 0) {
                            Badge {
                                Text(
                                    text = if (tabData.badgeCount > 99) "99+" else tabData.badgeCount.toString(),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = tabData.label,
                        tint = textColor.copy(alpha = alpha),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

/**
 * 兼容性标签项组件
 * @deprecated 请使用 FlexibleTabItem 替代
 */
@Deprecated(
    message = "请使用 FlexibleTabItem 以获得更好的功能",
    replaceWith = ReplaceWith("FlexibleTabItem")
)
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TabItem(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    badgeCount: Int = 0,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tabData = TabItemData(
        id = "legacy_tab",
        icon = icon,
        label = label,
        route = "legacy_route",
        badgeCount = badgeCount
    )

    FlexibleTabItem(
        tabData = tabData,
        isSelected = isSelected,
        onClick = onClick,
        modifier = modifier
    )
}

/**
 * 预定义的标签配置
 */
object TabConfigurations {
    /**
     * 传统的双标签配置（兼容性）
     */
    val LEGACY_TABS = listOf(
        TabItemData(
            id = "write",
            icon = Icons.Outlined.Edit,
            selectedIcon = Icons.Filled.Edit,
            label = "写日记",
            route = "write"
        ),
        TabItemData(
            id = "history",
            icon = Icons.Outlined.Person,
            selectedIcon = Icons.Filled.Person,
            label = "我的日记",
            route = "history"
        )
    )

    /**
     * 扩展的四标签配置（包含待办功能）
     */
    val EXTENDED_TABS = listOf(
        TabItemData(
            id = "write",
            icon = Icons.Outlined.Edit,
            selectedIcon = Icons.Filled.Edit,
            label = "写日记",
            route = "write"
        ),
        TabItemData(
            id = "todo",
            icon = Icons.Outlined.CheckCircle,
            selectedIcon = Icons.Filled.CheckCircle,
            label = "待办",
            route = "todo",
            badgeCount = 0 // 可动态更新
        ),
        TabItemData(
            id = "history",
            icon = Icons.Outlined.History,
            selectedIcon = Icons.Filled.History,
            label = "历史",
            route = "history"
        ),
        TabItemData(
            id = "profile",
            icon = Icons.Outlined.Person,
            selectedIcon = Icons.Filled.Person,
            label = "我的",
            route = "profile"
        )
    )

    /**
     * 紧凑模式配置（只显示图标）
     */
    val COMPACT_TABS = EXTENDED_TABS

    /**
     * 获取带有动态Badge数量的扩展标签配置
     */
    fun getExtendedTabsWithBadge(todoBadgeCount: Int = 0): List<TabItemData> {
        return EXTENDED_TABS.map { tab ->
            if (tab.id == "todo") {
                tab.copy(badgeCount = todoBadgeCount)
            } else {
                tab
            }
        }
    }
}

@Preview(name = "Flexible Tab Bar - Legacy", showBackground = true)
@Composable
fun FlexibleTabBarLegacyPreview() {
    DiaryAndroidTheme {
        FlexibleTabBar(
            currentRoute = "write",
            tabItems = TabConfigurations.LEGACY_TABS,
            onNavigationEvent = { }
        )
    }
}

@Preview(name = "Flexible Tab Bar - Extended", showBackground = true)
@Composable
fun FlexibleTabBarExtendedPreview() {
    DiaryAndroidTheme {
        FlexibleTabBar(
            currentRoute = "todo",
            tabItems = TabConfigurations.getExtendedTabsWithBadge(todoBadgeCount = 5),
            onNavigationEvent = { }
        )
    }
}

@Preview(name = "Flexible Tab Bar - Compact", showBackground = true)
@Composable
fun FlexibleTabBarCompactPreview() {
    DiaryAndroidTheme {
        FlexibleTabBar(
            currentRoute = "history",
            tabItems = TabConfigurations.COMPACT_TABS,
            onNavigationEvent = { },
            showLabels = false
        )
    }
}

@Preview(name = "Custom Tab Bar", showBackground = true)
@Composable
fun CustomTabBarPreview() {
    DiaryAndroidTheme {
        CustomTabBar(
            activeIndex = 0,
            onTabSelected = {},
            onWriteClick = {},
            onHistoryClick = {}
        )
    }
}

@Preview(name = "Custom Tab Bar With Badge", showBackground = true)
@Composable
fun CustomTabBarWithBadgePreview() {
    DiaryAndroidTheme {
        CustomTabBar(
            activeIndex = 0,
            onTabSelected = {},
            onWriteClick = {},
            onHistoryClick = {},
            items = listOf(
                TabItemData(
                    id = "write",
                    icon = Icons.Default.Edit,
                    label = "写日记",
                    route = "write"
                ),
                TabItemData(
                    id = "history",
                    icon = Icons.Default.Person,
                    label = "我的日记",
                    route = "history",
                    badgeCount = 5
                )
            )
        )
    }
}

@Preview(name = "Tab Items", showBackground = true)
@Composable
fun TabItemsPreview() {
    DiaryAndroidTheme {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TabItem(
                icon = Icons.Default.Edit,
                label = "写日记",
                isSelected = false,
                onClick = {},
                modifier = Modifier.weight(1f)
            )
            
            TabItem(
                icon = Icons.Default.Person,
                label = "我的日记",
                isSelected = true,
                badgeCount = 3,
                onClick = {},
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun DiaryNavigation(
    route: String,
    onWrite: () -> Unit = {},
    onTodo: () -> Unit = {},
    onHistory: () -> Unit = {},
    onRefresh: () -> Unit = {}
) {
    val destinations = remember { TabConfigurations.EXTENDED_TABS.filter { it.route != "profile" } }
    FlexibleTabBar(
        currentRoute = route,
        tabItems = destinations,
        onNavigationEvent = { event ->
            when (event) {
                is TabNavigationEvent.Refresh -> onRefresh()
                is TabNavigationEvent.Navigate -> when (event.route) {
                    "write" -> onWrite()
                    "todo" -> onTodo()
                    "history" -> onHistory()
                }
            }
        }
    )
}
