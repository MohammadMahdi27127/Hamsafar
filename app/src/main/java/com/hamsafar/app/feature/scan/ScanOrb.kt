package com.hamsafar.app.feature.scan

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.feature.calendar.CalendarEngine
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun ScanOrb(progress: Int, scanning: Boolean) {
    val motionAllowed = ValueAnimator.areAnimatorsEnabled()
    val target = progress.coerceIn(0, 100)
    val liquid by animateFloatAsState(target / 100f, tween(if (motionAllowed) 900 else 0), label = "orb-liquid")
    val transition = rememberInfiniteTransition(label = "scan-orb")
    val rotation by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(if (motionAllowed) 8000 else 1, easing = LinearEasing)), label = "ring-a")
    val rotationB by transition.animateFloat(360f, 0f, infiniteRepeatable(tween(if (motionAllowed) 10000 else 1, easing = LinearEasing)), label = "ring-b")
    val rotationC by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(if (motionAllowed) 14000 else 1, easing = LinearEasing)), label = "ring-c")
    val pulse by transition.animateFloat(.94f, 1.05f, infiniteRepeatable(tween(if (motionAllowed) 2200 else 1), RepeatMode.Reverse), label = "orb-pulse")
    val wave by transition.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(if (motionAllowed) 3200 else 1, easing = LinearEasing)), label = "orb-wave")
    val purple = Color(0xFF6D28D9); val pink = Color(0xFFBE185D); val blue = Color(0xFF38BDF8)
    val stage = when { target <= 25 -> "در حال بررسی حافظه…"; target <= 50 -> "جست‌وجوی فایل‌های اضافه…"; target <= 80 -> "تحلیل برنامه‌ها…"; else -> "اسکن انجام شد" }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(208.dp).semantics { contentDescription = "اسکن دستگاه، ${CalendarEngine.digits(target)} درصد" }) {
            val cx = size.width / 2f; val cy = size.height / 2f; val r = size.minDimension * .32f
            drawCircle(Brush.radialGradient(listOf(purple.copy(alpha=.28f), pink.copy(alpha=.13f), blue.copy(alpha=.08f), Color.Transparent), Offset(cx,cy), size.minDimension*.49f), size.minDimension*.49f, Offset(cx,cy))
            // Rear orbital ring
            rotate(rotation, Offset(cx,cy)) { drawOval(Brush.sweepGradient(listOf(purple, Color.Transparent, blue, Color.Transparent, purple)), Offset(cx-r*1.35f,cy-r*.38f), Size(r*2.7f,r*.76f), style=Stroke(4.dp.toPx())) }
            // Three orbital paths with distinct orientations
            rotate(-28f) { rotate(rotationB, Offset(cx,cy)) { drawOval(Brush.sweepGradient(listOf(pink, Color.Transparent, pink.copy(alpha=.2f), pink)), Offset(cx-r*1.17f,cy-r*.68f), Size(r*2.34f,r*1.36f), style=Stroke(3.5.dp.toPx())) } }
            rotate(32f) { rotate(rotationC, Offset(cx,cy)) { drawOval(Brush.sweepGradient(listOf(blue, Color.Transparent, blue.copy(alpha=.2f), blue)), Offset(cx-r*.92f,cy-r*.92f), Size(r*1.84f,r*1.84f), style=Stroke(3.dp.toPx())) } }
            val orbR = r * .88f
            drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFEDE4FA), Color(0xFFD8C6F0)), Offset(cx-orbR*.35f,cy-orbR*.45f), orbR*1.7f), orbR, Offset(cx,cy))
            drawCircle(Color.White.copy(alpha=.85f), orbR, Offset(cx,cy), style=Stroke(2.dp.toPx()))
            val path = Path().apply { addOval(androidx.compose.ui.geometry.Rect(cx-orbR,cy-orbR,cx+orbR,cy+orbR)) }
            clipPath(path) {
                val levelY = cy + orbR - (2*orbR*liquid)
                drawRect(Brush.verticalGradient(listOf(Color(0xFF3B1A8F), purple, Color(0xFF8B35D6)), startY=levelY, endY=cy+orbR), Offset(cx-orbR,levelY), Size(2*orbR,2*orbR*liquid))
                val wavePath = Path().apply { moveTo(cx-orbR, levelY); for (i in 0..48) { val x=cx-orbR+(2*orbR*i/48f); val y=levelY+(sin(i/48f*2*PI+wave)*5.0).toFloat(); lineTo(x,y) }; lineTo(cx+orbR,cy+orbR); lineTo(cx-orbR,cy+orbR); close() }
                drawPath(wavePath, Brush.horizontalGradient(listOf(blue.copy(alpha=.6f), purple.copy(alpha=.5f), pink.copy(alpha=.55f))))
                drawCircle(Brush.radialGradient(listOf(blue.copy(alpha=.35f), Color.Transparent), Offset(cx-orbR*.45f,cy+orbR*.15f),orbR*.6f),orbR*.6f,Offset(cx-orbR*.45f,cy+orbR*.15f))
            }
            // Soft upper-left specular highlight
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha=.85f),Color.Transparent),Offset(cx-orbR*.45f,cy-orbR*.55f),orbR*.55f),orbR*.55f,Offset(cx-orbR*.45f,cy-orbR*.55f))
            // Moving orbit particles
            if (motionAllowed) repeat(5) { i -> val a=(rotation+i*72f)*PI/180.0; val x=cx+kotlin.math.cos(a).toFloat()*size.minDimension*.44f; val y=cy+kotlin.math.sin(a).toFloat()*size.minDimension*.44f; drawCircle(listOf(purple,pink,blue,Color(0xFFE5B93C))[i%4], 3.2.dp.toPx(), Offset(x,y)) }
        }
        Spacer(Modifier.height(4.dp))
        Text("${CalendarEngine.digits(target)}٪", color=Color(0xFF2A1650), fontSize=36.sp, fontWeight=FontWeight.ExtraBold)
        AnimatedContent(stage, label="scan-stage") { label -> Text(label, color=Color(0xFF6A5A86), fontSize=12.sp, fontWeight=if (target==100) FontWeight.Bold else FontWeight.Medium) }
    }
}
