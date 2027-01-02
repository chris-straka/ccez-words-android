package uk.ccez.words

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.PathParser

val Night = Color(0xFF101117)
val Panel = Color(0xFF1E202A)
val Raised = Color(0xFF2B2E3B)
val Ink = Color(0xFFF6F4FA)
val Muted = Color(0xFFB1B3C4)
val Rose = Color(0xFFFFABC2)
val Mint = Color(0xFF9DE5C8)
val Lilac = Color(0xFFC7B4FC)
val Sky = Color(0xFFA6CFFF)
val Honey = Color(0xFFFFCE91)
val Heavy = FontWeight.SemiBold
val LocalStudy = staticCompositionLocalOf<Study> { error("Missing study state") }

enum class Mark(val data: String) {
    MORE("M12 5v.6 M12 11.7v.6 M12 18.4v.6"),
    IMAGE("M5 3H19Q21 3 21 5V19Q21 21 19 21H5Q3 21 3 19V5Q3 3 5 3 M3 17L9 11L14 16L17 13L21 17 M15 7a1 1 0 1 0 2 0a1 1 0 1 0 -2 0"),
    CARDS("M6 17L3 16Q2 16 2 14L5 3Q5 2 7 2L14 4 M10 7H20Q22 7 22 9V20Q22 22 20 22H10Q8 22 8 20V9Q8 7 10 7Z M12 12H18 M12 16H16"),
    BOOK("M3 4Q7 3 12 6Q17 3 21 4V20Q17 19 12 21Q7 19 3 20Z M12 6V21"),
    GEAR("M3 7H7 M11 7H21 M3 17H13 M17 17H21 M7 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0 M13 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0"),
    CHAT("M5 3H19Q21 3 21 5V15Q21 17 19 17H9L3 22V5Q3 3 5 3Z M7 8H17 M7 12H14"),
    SEND("M3 3L22 12L3 21L6 12Z M6 12H15"),
    AUDIO("M3 9H7L12 5V19L7 15H3Z M16 8Q20 12 16 16 M19 5Q26 12 19 19"),
    REVERSE("M3 8H21L16 3 M21 16H3L8 21"),
    WRITE("M4 16L16 4Q18 2 20 4Q22 6 20 8L8 20L3 21Z M14 6L18 10"),
    MIC("M12 3Q9 3 9 6V11Q9 14 12 14Q15 14 15 11V6Q15 3 12 3Z M5 11Q5 18 12 18Q19 18 19 11 M12 18V22"),
    UP("M12 20V4 M5 11L12 4L19 11"),
    COMPARE("M3 5H8C12 5 12 19 16 19H21L18 16 M3 19H8L10 16 M14 8L16 5H21L18 8"),
    GRAMMAR("M3 19L9 4L15 19 M5 14H13 M17 13L19 15L23 10"),
    AGAIN("M3 10Q6 3 14 5C24 8 20 23 9 19 M3 4V10H9"),
    EASY("M2 12L7 17L18 6 M11 15L14 18L23 8"),
    CHECK("M4 12L10 18L21 6"),
    CROSS("M5 5L19 19 M5 19L19 5"),
    DOWN("M6 9L12 15L18 9"),
    BACK("M20 12H4L11 5 M4 12L11 19"),
    PLUS("M4 12H20 M12 4V20"),
    SEARCH("M17 10A7 7 0 1 1 3 10A7 7 0 1 1 17 10 M15 15L21 21"),
    STAR("M12 2Q13 11 22 12Q13 13 12 22Q11 13 2 12Q11 11 12 2Z"),
    DELETE("M3 6H21 M9 6V3H15V6 M6 6L7 21H17L18 6 M10 10V17 M14 10V17"),
}

val Mode.color get() = when(this) {
    Mode.REVERSE -> Lilac
    Mode.GRAMMAR -> Sky
    Mode.DAILY, Mode.ALL -> Rose
}

@Composable fun Glyph(icon: Mark, tint: Color = Ink, size: Int = 23) {
    val shape = remember(icon) { PathParser.createPathFromPathData(icon.data).asComposePath() }
    Canvas(Modifier.size(size.dp)) {
        val scale = this.size.width / 24
        drawContext.canvas.save()
        drawContext.canvas.scale(scale, scale)
        drawPath(shape, tint, style = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawContext.canvas.restore()
    }
}

enum class Touch { TICK, SELECT, DONE, MISS, SILENT }
@Composable fun feedback(): (Touch) -> Unit {
    val view = LocalView.current
    val state = LocalStudy.current
    return { kind ->
        if (state.haptics && kind != Touch.SILENT) view.performHapticFeedback(when (kind) {
            Touch.TICK, Touch.SILENT -> HapticFeedbackConstants.CLOCK_TICK
            Touch.SELECT -> HapticFeedbackConstants.CONTEXT_CLICK
            Touch.DONE -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
            Touch.MISS -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
        })
    }
}

fun Modifier.press(label: String? = null, touch: Touch = Touch.SELECT, enabled: Boolean = true, onTap: () -> Unit) = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val buzz = feedback()
    val active = LocalStudy.current.motion
    val scale by animateFloatAsState(if (pressed && active) .964f else 1f,
        if (active) spring(.72f, 620f) else snap(), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (label == null) Modifier else Modifier.semantics { contentDescription = label })
        .clickable(source, LocalIndication.current, enabled, role = Role.Button) {
            buzz(touch)
            onTap()
        }
}

@Composable fun Tool(mark: Mark, label: String, tint: Color = Muted, act: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).press(label, Touch.TICK, onTap = act), Alignment.Center) {
        Glyph(mark, tint)
    }
}

@Composable fun Action(text: String, modifier: Modifier = Modifier, fill: Color = Rose, enabled: Boolean = true,
                       touch: Touch = Touch.SELECT, click: () -> Unit) {
    Box(modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(19.dp))
        .background(if (enabled) fill else Raised).press(touch = touch, enabled = enabled, onTap = click)
        .padding(13.dp), Alignment.Center) {
        Text(text, color = if (!enabled) Muted else if (fill == Raised) Ink else Night, fontSize = 17.sp, fontWeight = Heavy)
    }
}

@Composable fun Tag(text: String, tint: Color = Muted) {
    Text(text, fontSize = 13.sp, color = tint, fontWeight = Heavy,
        modifier = Modifier.background(tint.copy(alpha = .10f), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp))
}
