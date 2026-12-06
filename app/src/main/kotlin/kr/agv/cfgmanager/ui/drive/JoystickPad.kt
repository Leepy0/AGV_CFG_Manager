package kr.agv.cfgmanager.ui.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kr.agv.cfgmanager.ui.theme.AgvDriveSizes
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 원형 스틱 패드. 끌면 [onMove] (x 오른쪽 +, y 앞 +, 각 -1~1), 놓으면 중앙 · [onRelease].
 * 끌기 중 패드가 사라져도(비활성 · 모드 전환 · 화면 이탈) [onRelease].
 * 첫 손가락만 따른다 (다중 터치 무시). [enabled] 가 아니면 손잡이 대신 [overlay].
 * [alert] 이면 테두리 경고색 (장애물 해제 중).
 */
@Composable
fun JoystickPad(
    enabled: Boolean,
    alert: Boolean,
    onMove: (x: Double, y: Double) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val move by rememberUpdatedState(onMove)
    val release by rememberUpdatedState(onRelease)
    var knob by remember { mutableStateOf(Offset.Zero) }
    val reach = with(LocalDensity.current) { ((AgvDriveSizes.Pad - AgvDriveSizes.Knob) / 2).toPx() }
    PadBase(alert = alert, modifier = modifier) {
        Arrows(enabled)
        if (enabled) {
            DisposableEffect(Unit) { onDispose { release() } }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(reach) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val center = Offset(size.width / 2f, size.height / 2f)
                            fun follow(p: Offset) {
                                var d = p - center
                                val len = hypot(d.x, d.y)
                                if (len > reach) d *= reach / len
                                knob = d
                                move((d.x / reach).toDouble(), (-d.y / reach).toDouble())
                            }
                            follow(down.position)
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                val c = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                follow(c.position)
                                c.consume()
                            }
                            knob = Offset.Zero
                            release()
                        }
                    },
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset { IntOffset(knob.x.roundToInt(), knob.y.roundToInt()) }
                    .size(AgvDriveSizes.Knob)
                    .background(scheme.primary, CircleShape),
            )
        } else {
            overlay()
        }
    }
}

/** 패드 바탕: 원 · 테두리 (스틱 · 버튼 공용). */
@Composable
fun PadBase(alert: Boolean, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val edge: Color = if (alert) AgvTheme.status.warn else scheme.outlineVariant
    Box(
        modifier = modifier
            .size(AgvDriveSizes.Pad)
            .background(scheme.surfaceContainer, CircleShape)
            .border(if (alert) AgvDriveSizes.AlertBorder else AgvSizes.Stroke, edge, CircleShape),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun BoxScope.Arrows(enabled: Boolean) {
    val tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outlineVariant
    val pad = Modifier.padding(AgvSpacing.S).size(AgvSizes.IconLarge)
    Icon(Icons.Filled.KeyboardArrowUp, null, tint = tint, modifier = pad.align(Alignment.TopCenter))
    Icon(Icons.Filled.KeyboardArrowDown, null, tint = tint, modifier = pad.align(Alignment.BottomCenter))
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = tint, modifier = pad.align(Alignment.CenterStart))
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = tint, modifier = pad.align(Alignment.CenterEnd))
}
