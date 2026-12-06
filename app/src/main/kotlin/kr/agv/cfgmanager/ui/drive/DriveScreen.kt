package kr.agv.cfgmanager.ui.drive

import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.core.agv.DrivePhase
import kr.agv.cfgmanager.core.agv.DriveUi
import kr.agv.cfgmanager.core.agv.JoyButton
import kr.agv.cfgmanager.core.agv.JoyMixer
import kr.agv.cfgmanager.ui.components.ActionStyle
import kr.agv.cfgmanager.ui.components.BottomActionArea
import kr.agv.cfgmanager.ui.components.Button
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.PrimaryActionRow
import kr.agv.cfgmanager.ui.components.SegmentedControl
import kr.agv.cfgmanager.ui.components.SignalBars
import kr.agv.cfgmanager.ui.theme.AgvDriveSizes
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme

private val SPEEDS = listOf(25, 50, 100)

/**
 * 조종 화면 진입 함수 (계획서 F6). 전체 화면 · 세로 고정 · 화면 켜짐 유지 · 뒤로 = 닫기.
 * 보이면 세션 시작, 이탈 · 백그라운드면 `S` · `X`. 하단 탭 연결은 F8.
 */
@Composable
fun DriveRoute(container: AppContainer, agvId: Int, onClose: () -> Unit) {
    val vm: DriveViewModel = viewModel(key = "drive-$agvId", factory = viewModelFactory {
        initializer { DriveViewModel(container, agvId) }
    })
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.start() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { vm.leave() }
    DisposableEffect(vm) { onDispose { vm.leave() } } // 컴포지션 이탈 (ViewModel 이 화면보다 오래 살 때)
    BackHandler { vm.close(onClose) }
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        val before = activity?.requestedOrientation
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = before ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    DriveScreen(
        ui = ui,
        agvId = agvId,
        onClose = { vm.close(onClose) },
        onEnter = vm.session::enter,
        onReconnect = vm::start,
        onIdentify = vm.session::identify,
        onTarget = vm.session::setTarget,
        onRelease = vm.session::release,
        onObstacleOff = vm.session::requestObstacleOff,
        onStop = vm.session::stop,
    )
}

/** 조종 화면 본체 (상태 없는 그리기 · 미리보기용). */
@Composable
fun DriveScreen(
    ui: DriveUi,
    agvId: Int,
    onClose: () -> Unit,
    onEnter: () -> Unit,
    onReconnect: () -> Unit,
    onIdentify: () -> Unit,
    onTarget: (left: Int, right: Int, buttonMode: Boolean) -> Unit,
    onRelease: () -> Unit,
    onObstacleOff: (Boolean) -> Unit,
    onStop: () -> Unit,
) {
    var speedIndex by rememberSaveable { mutableIntStateOf(1) }
    var buttonMode by rememberSaveable { mutableStateOf(false) }
    var askEnter by rememberSaveable { mutableStateOf(false) }
    var askObstacle by rememberSaveable { mutableStateOf(false) }
    val driving = ui.phase == DrivePhase.Driving
    // 해제 팝업 동안 패드 끔 → 패드가 사라지며 손 뗌 (누른 손가락이 그대로여도 목표 0 유지)
    val padOn = driving && !askObstacle
    val lost = ui.phase == DrivePhase.Lost
    val alert = ui.obstacleOff
    val warn = AgvTheme.status.warn
    val title = "%02d호".format(agvId)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(if (alert) Modifier.border(AgvDriveSizes.AlertBorder, warn) else Modifier)
            .safeDrawingPadding(),
    ) {
        if (alert) AlertBand("장애물 해제 중", warn)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = AgvSpacing.L),
            verticalArrangement = Arrangement.spacedBy(AgvSpacing.M),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TopRow(title = title, ui = ui, onClose = onClose)
            StatusCard(ui = ui)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AgvSpacing.M)) {
                Text("속도", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SegmentedControl(
                    options = SPEEDS.map { "$it%" },
                    selectedIndex = speedIndex,
                    onSelect = { speedIndex = it },
                    modifier = Modifier.weight(1f),
                )
                ui.jsp?.let { Text("JSP $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            SegmentedControl(
                options = listOf("스틱", "버튼"),
                selectedIndex = if (buttonMode) 1 else 0,
                onSelect = { buttonMode = it == 1 }, // 이전 패드가 사라지며 손 뗌
                modifier = Modifier.width(AgvDriveSizes.Pad),
            )
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val overlay: @Composable BoxScope.() -> Unit = {
                    PadNotice(
                        phase = ui.phase,
                        onRetry = {
                            if (lost) {
                                onReconnect()
                            } else {
                                askEnter = true
                                onIdentify()
                            }
                        },
                    )
                }
                val speed = SPEEDS[speedIndex]
                if (buttonMode) {
                    ButtonPad(
                        enabled = padOn,
                        alert = alert,
                        onPress = { k: JoyButton -> JoyMixer.button(k, speed).let { (l, r) -> onTarget(l, r, true) } },
                        onRelease = onRelease,
                        overlay = overlay,
                    )
                } else {
                    JoystickPad(
                        enabled = padOn,
                        alert = alert,
                        onMove = { x, y -> JoyMixer.stick(x, y, speed).let { (l, r) -> onTarget(l, r, false) } },
                        onRelease = onRelease,
                        overlay = overlay,
                    )
                }
            }
        }
        BottomActionArea {
            PrimaryActionRow {
                PrimaryActionButton(
                    text = if (ui.obstacleOff) "장애물 켬" else "장애물 해제",
                    onClick = {
                        if (ui.obstacleOff) onObstacleOff(false) else askObstacle = true
                    },
                    modifier = Modifier.weight(1f),
                    enabled = driving && ui.obstacleSensor,
                    style = ActionStyle.Tinted,
                )
                PrimaryActionButton(
                    text = "정지",
                    onClick = onStop,
                    modifier = Modifier.weight(1f),
                    // 끊김 · 닫힘: 보낼 링크 없음
                    enabled = ui.phase != DrivePhase.Lost && ui.phase != DrivePhase.Closed,
                    style = ActionStyle.Danger,
                )
            }
        }
    }

    if (ui.phase == DrivePhase.Confirm || askEnter) {
        ConfirmDialog(
            title = title,
            text = "램프 깜박임 확인",
            confirmLabel = "시작",
            onConfirm = {
                askEnter = false
                onEnter()
            },
            onDismiss = {
                askEnter = false
                if (ui.phase == DrivePhase.Confirm) onClose()
            },
        )
    }
    if (askObstacle) {
        ConfirmDialog(
            title = "장애물 해제",
            text = "센서 정지 안 함",
            confirmLabel = "해제",
            danger = true,
            cancelFocused = true,
            onConfirm = {
                askObstacle = false
                onObstacleOff(true)
            },
            onDismiss = { askObstacle = false },
        )
    }
}

@Composable
private fun AlertBand(text: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().background(color).padding(vertical = AgvSpacing.S),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(AgvSizes.IconMedium))
        Spacer(Modifier.width(AgvSpacing.S))
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.surface)
    }
}

@Composable
private fun TopRow(title: String, ui: DriveUi, onClose: () -> Unit) {
    val lost = ui.phase == DrivePhase.Lost
    Row(modifier = Modifier.fillMaxWidth().padding(top = AgvSpacing.S), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = onClose,
            modifier = Modifier.size(AgvSizes.TouchMin).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
        ) { Icon(Icons.Filled.Close, contentDescription = "닫기") }
        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text("원격", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(
                modifier = Modifier.heightIn(min = AgvSizes.TouchMin).padding(horizontal = AgvSpacing.M),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S),
            ) {
                SignalBars(rssi = latencyRssi(ui.latencyMs), dim = lost)
                Text(
                    latencyText(ui),
                    style = MaterialTheme.typography.titleSmall,
                    color = when {
                        lost -> AgvTheme.status.alarm
                        latencySlow(ui.latencyMs) -> AgvTheme.status.warn
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

@Composable
private fun StatusCard(ui: DriveUi) {
    val dim = ui.phase == DrivePhase.Lost
    val reply = ui.reply
    Surface(shape = RoundedCornerShape(AgvSizes.ButtonRadius), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(modifier = Modifier.fillMaxWidth().padding(AgvSpacing.L), verticalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip(obstacleChip(ui), dim)
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        speedText(if (dim) 0 else reply?.speed10),
                        style = MaterialTheme.typography.headlineLarge,
                        color = if (dim) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                    )
                    Text("m/min", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("가이드", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                val dev = reply?.guideDev ?: 0
                Text(if (dev > 0) "+$dev" else "$dev", style = MaterialTheme.typography.titleMedium)
            }
            GuideBar(cells = ui.guideCells, start = reply?.guideStart ?: 0, end = reply?.guideEnd ?: 0, dim = dim)
        }
    }
}

@Composable
private fun Chip(chip: ObstacleChip, dim: Boolean) {
    val color = when (chip.level) {
        ChipLevel.Ok -> AgvTheme.status.ok
        ChipLevel.Warn -> AgvTheme.status.warn
        ChipLevel.Alarm -> AgvTheme.status.alarm
        ChipLevel.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    }.let { if (dim) it.copy(alpha = 0.4f) else it }
    val icon = when (chip.level) {
        ChipLevel.Ok -> Icons.Filled.Check
        ChipLevel.Neutral -> Icons.Filled.Info
        else -> Icons.Filled.Warning
    }
    Surface(shape = CircleShape, color = color.copy(alpha = 0.12f)) {
        Row(
            modifier = Modifier.padding(horizontal = AgvSpacing.M, vertical = AgvSpacing.S),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S),
        ) {
            Icon(icon, null, tint = color, modifier = Modifier.size(AgvSizes.IconMedium))
            Text(chip.text, style = MaterialTheme.typography.titleSmall, color = color)
        }
    }
}

/** 패드 자리: 거부 사유 · 끊김 + [다시 연결]. 진입 중 · 팝업 대기는 비움. */
@Composable
private fun PadNotice(phase: DrivePhase, onRetry: () -> Unit) {
    val text = padNotice(phase) ?: return
    if (text.isEmpty()) return
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AgvSpacing.M)) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onRetry, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) {
            Text("다시 연결", style = MaterialTheme.typography.labelLarge)
        }
    }
}
