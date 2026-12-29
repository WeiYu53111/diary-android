package com.wy.diary.util

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.wy.diary.R

/**
 * 页面转场动画工具类
 * 提供统一的页面跳转动画效果
 */
object AnimationUtils {

    /**
     * 动画类型枚举
     */
    enum class AnimationType {
        SLIDE_LEFT_TO_RIGHT,    // 从左向右滑入（返回导航）
        SLIDE_RIGHT_TO_LEFT,    // 从右向左滑入（前进导航）
        FADE_SCALE,            // 淡入淡出加缩放（模态页面）
        SLIDE_UP,              // 从底部滑入（详情页面）
        SLIDE_DOWN             // 向底部滑出
    }

    /**
     * 根据导航方向应用合适的转场动画
     * @param activity 当前Activity
     * @param animationType 动画类型
     */
    fun applyActivityTransition(activity: Activity, animationType: AnimationType) {
        when (animationType) {
            AnimationType.SLIDE_RIGHT_TO_LEFT -> {
                activity.overridePendingTransition(
                    R.anim.slide_in_right_enhanced,
                    R.anim.slide_out_left_enhanced
                )
            }
            AnimationType.SLIDE_LEFT_TO_RIGHT -> {
                activity.overridePendingTransition(
                    R.anim.slide_in_left_enhanced,
                    R.anim.slide_out_right_enhanced
                )
            }
            AnimationType.FADE_SCALE -> {
                activity.overridePendingTransition(
                    R.anim.fade_in_scale,
                    R.anim.fade_out_scale
                )
            }
            AnimationType.SLIDE_UP -> {
                activity.overridePendingTransition(
                    R.anim.slide_in_up,
                    R.anim.fade_out_scale
                )
            }
            AnimationType.SLIDE_DOWN -> {
                activity.overridePendingTransition(
                    R.anim.fade_in_scale,
                    R.anim.slide_out_down
                )
            }
        }
    }

    /**
     * 启动Activity并应用动画
     * @param currentActivity 当前Activity
     * @param intent 目标Intent
     * @param animationType 动画类型
     * @param options 额外的ActivityOptions
     */
    fun startActivityWithAnimation(
        currentActivity: Activity,
        intent: Intent,
        animationType: AnimationType,
        options: Bundle? = null
    ) {
        if (options != null) {
            currentActivity.startActivity(intent, options)
        } else {
            currentActivity.startActivity(intent)
        }
        applyActivityTransition(currentActivity, animationType)
    }

    /**
     * 根据页面层级关系自动选择合适的动画
     * @param fromLevel 来源页面层级
     * @param toLevel 目标页面层级
     * @return 推荐的动画类型
     */
    fun getRecommendedAnimation(fromLevel: Int, toLevel: Int): AnimationType {
        return when {
            toLevel > fromLevel -> AnimationType.SLIDE_RIGHT_TO_LEFT  // 深入导航
            toLevel < fromLevel -> AnimationType.SLIDE_LEFT_TO_RIGHT  // 返回导航
            else -> AnimationType.FADE_SCALE                          // 同级切换
        }
    }

    /**
     * 页面层级定义
     */
    object PageLevel {
        const val LOGIN = 0          // 登录页面
        const val MAIN_TAB = 1       // 主标签页面 (写日记、待办、历史、个人)
        const val DETAIL = 2         // 详情页面 (日记详情、待办详情)
        const val EDIT = 3           // 编辑页面 (创建/编辑)
        const val SETTINGS = 2       // 设置页面
        const val BACKUP = 3         // 备份页面
    }
}

/**
 * Activity扩展函数，简化动画使用
 */
fun Activity.startActivityWithSlideAnimation(
    intent: Intent,
    goingForward: Boolean = true,
    options: Bundle? = null
) {
    val animationType = if (goingForward) {
        AnimationUtils.AnimationType.SLIDE_RIGHT_TO_LEFT
    } else {
        AnimationUtils.AnimationType.SLIDE_LEFT_TO_RIGHT
    }
    AnimationUtils.startActivityWithAnimation(this, intent, animationType, options)
}

fun Activity.startActivityWithFadeAnimation(intent: Intent, options: Bundle? = null) {
    AnimationUtils.startActivityWithAnimation(this, intent, AnimationUtils.AnimationType.FADE_SCALE, options)
}

fun Activity.finishWithAnimation(animationType: AnimationUtils.AnimationType = AnimationUtils.AnimationType.SLIDE_LEFT_TO_RIGHT) {
    finish()
    AnimationUtils.applyActivityTransition(this, animationType)
}