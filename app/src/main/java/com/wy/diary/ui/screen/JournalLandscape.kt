package com.wy.diary.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform

/** 右侧的山脊和倒影按同一坐标系绘制，左侧留给日期。 */
@Composable
internal fun JournalLandscape(modifier: Modifier, paper: Color, dark: Boolean, sunrise: Boolean = false) {
    Canvas(modifier) {
        val sky = if (dark) Color(0xFF243D3D) else if (sunrise) Color(0xFFFFE7CF) else Color(0xFFE1EEE6)
        val sun = if (dark) Color(0xFFFFEDC1) else Color(0xFFEF985E)
        val pine = if (dark) Color(0xFF102F30) else Color(0xFF256154)
        drawRect(Brush.verticalGradient(listOf(paper, sky, paper)))
        val scale = size.height / 160f
        withTransform({
            translate(size.width - 400 * scale, 0f)
            scale(scale, scale, Offset.Zero)
        }) {
            drawCircle(sun.copy(alpha = .12f), 32f, Offset(308f, if (sunrise) 65f else 49f))
            drawCircle(sun, 22f, Offset(308f, if (sunrise) 65f else 49f))
            fun ridge(color: Color, top: Path.() -> Unit) {
                val path = Path().apply {
                    moveTo(0f, 119f)
                    top()
                    lineTo(400f, 120f)
                    close()
                }
                drawPath(path, color)
            }
            ridge(if (dark) Color(0xFF466060) else Color(0xFFBFD8CD)) {
                lineTo(135f, 103f)
                cubicTo(189f, 105f, 198f, 71f, 223f, 77f)
                cubicTo(246f, 82f, 263f, 49f, 280f, 59f)
                cubicTo(317f, 84f, 330f, 69f, 369f, 38f)
                lineTo(400f, 45f)
            }
            ridge(if (dark) Color(0xFF345453) else Color(0xFF8FB8AB)) {
                lineTo(160f, 111f)
                cubicTo(189f, 109f, 225f, 77f, 240f, 85f)
                cubicTo(280f, 105f, 315f, 69f, 338f, 74f)
                lineTo(400f, 52f)
            }
            ridge(if (dark) Color(0xFF224644) else Color(0xFF548D7F)) {
                lineTo(181f, 116f)
                cubicTo(236f, 111f, 257f, 91f, 289f, 98f)
                cubicTo(316f, 103f, 361f, 61f, 400f, 69f)
            }
            ridge(pine) {
                lineTo(253f, 119f)
                cubicTo(305f, 112f, 323f, 92f, 347f, 96f)
                lineTo(400f, 76f)
            }
            for (i in 0..51) {
                val x = 281f + i * 2.4f
                val y = 119f - (x - 281f) * .31f
                val h = (6 + i * 17 % 13) * (.24f + i / 50f)
                drawPath(Path().apply {
                    moveTo(x, y - h)
                    lineTo(x - h * .19f, y + 2f)
                    lineTo(x + h * .19f, y + 2f)
                    close()
                }, pine)
            }
            for (i in 0..6) {
                val x = 310f + (i * 23 % 44)
                val y = 123f + i * 4f
                drawLine(pine.copy(alpha = .32f - .04f * i), Offset(x - 40f, y),
                    Offset(x + 65f - i * 9f, y), 1.4f, StrokeCap.Round)
                drawLine(sun.copy(alpha = .65f - .08f * i), Offset(252f + i * 3, y),
                    Offset(279f + i % 3 * 4, y), 1.5f, StrokeCap.Round)
            }
            for ((x, y) in listOf(236f to 36f, 251f to 29f, 261f to 42f)) {
                drawPath(Path().apply {
                    moveTo(x - 5f, y - 2f)
                    quadraticBezierTo(x - 2f, y - 2f, x, y + 1f)
                    quadraticBezierTo(x + 2f, y - 3f, x + 5f, y - 3f)
                }, if (dark) Color.White else pine, style = Stroke(1.2f, cap = StrokeCap.Round))
            }
        }
        drawRect(Brush.horizontalGradient(0f to paper, .36f to paper, .67f to paper.copy(alpha = 0f)))
        drawRect(Brush.verticalGradient(.72f to paper.copy(alpha = 0f), 1f to paper))
    }
}
