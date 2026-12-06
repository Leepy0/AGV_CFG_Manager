package kr.agv.cfgmanager.ui.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import kr.agv.cfgmanager.core.agv.JoyButton
import kr.agv.cfgmanager.ui.theme.AgvDriveSizes
import kr.agv.cfgmanager.ui.theme.AgvSizes

/**
 * 버튼 패드: 전진 · 후진 · 좌회전 · 우회전. 누르는 동안만 [onPress] 값 유지, 떼면 [onRelease] (FT-32).
 * 누르는 중 다른 버튼은 무시 (동시 누름 무시). [enabled] 가 아니면 버튼 대신 [overlay].
 * 누르는 중 패드가 사라져도(비활성 · 모드 전환 · 화면 이탈) [onRelease].
 */
@Composable
fun ButtonPad(
    enabled: Boolean,
    alert: Boolean,
    onPress: (JoyButton) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    var active by remember { mutableStateOf<JoyButton?>(null) }
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    LaunchedEffect(enabled) { if (!enabled) active = null }
    PadBase(alert = alert, modifier = modifier) {
        if (!enabled) {
            overlay()
            return@PadBase
        }
        DisposableEffect(Unit) { onDispose { release() } }
        val touch: (JoyButton, Boolean) -> Unit = { k, down ->
            if (down && active == null) {
                active = k
                press(k)
            } else if (!down && active == k) {
                active = null
                release()
            }
        }
        PadKey(JoyButton.Forward, Alignment.TopCenter, Icons.Filled.KeyboardArrowUp, "전진", active, onTouch = touch)
        PadKey(JoyButton.Back, Alignment.BottomCenter, Icons.Filled.KeyboardArrowDown, "후진", active, onTouch = touch)
        PadKey(JoyButton.TurnLeft, Alignment.CenterStart, Icons.Filled.Refresh, "좌회전", active, mirror = true, onTouch = touch)
        PadKey(JoyButton.TurnRight, Alignment.CenterEnd, Icons.Filled.Refresh, "우회전", active, onTouch = touch)
    }
}

@Composable
private fun BoxScope.PadKey(
    kind: JoyButton,
    align: Alignment,
    icon: ImageVector,
    label: String,
    active: JoyButton?,
    mirror: Boolean = false,
    onTouch: (JoyButton, Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val on = active == kind
    val touch by rememberUpdatedState(onTouch)
    Box(
        modifier = Modifier
            .align(align)
            .size(AgvDriveSizes.PadButton)
            .background(if (on) scheme.primary else scheme.surface, RoundedCornerShape(AgvSizes.ButtonRadius))
            .semantics { role = Role.Button; contentDescription = label }
            .pointerInput(kind) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    touch(kind, true)
                    waitForUpOrCancellation()?.consume()
                    touch(kind, false)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (on) scheme.onPrimary else scheme.onSurface,
            modifier = Modifier.size(AgvSizes.IconLarge).scale(scaleX = if (mirror) -1f else 1f, scaleY = 1f),
        )
    }
}
