package kr.agv.cfgmanager.ui.vehicle

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.agv.VehicleState
import kr.agv.cfgmanager.core.agv.CoreGate
import kr.agv.cfgmanager.core.agv.FeatureGate
import kr.agv.cfgmanager.core.bridge.Capabilities
import kr.agv.cfgmanager.session.LinkStatus
import kr.agv.cfgmanager.ui.components.ActionSpec
import kr.agv.cfgmanager.ui.components.ActionStyle
import kr.agv.cfgmanager.ui.components.BottomActionArea
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.InsetSection
import kr.agv.cfgmanager.ui.components.OutlinedButton
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.PrimaryActionRow
import kr.agv.cfgmanager.ui.components.StatePanel
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme

/**
 * 하단 탭 `차량` 진입점 (F3 · F8). 감지 순서: 연결 · 호기 → 브리지 `agv` 지원(help · 0.10.0 이상) → 코어 `ID` (0.69.0 이상).
 * 통과하면 상태 화면 + 기능 메뉴(조종 · IO · 파라미터 · 튜닝). 보이는 동안만 `ST` 를 읽는다.
 */
@Composable
fun VehicleRoute(container: AppContainer, onOpenWork: () -> Unit, onOpen: (VehicleFeature) -> Unit) {
    val session by container.session.state.collectAsStateWithLifecycle()
    val state by container.vehicle.state.collectAsStateWithLifecycle()
    val agv = container.mainboardAgv()
    val fw = session.snapshot?.fw ?: session.fw
    val bridgeOk = FeatureGate.bridgeSupportsAgv(fw, session.snapshot?.capabilities ?: Capabilities())
    val ready = session.link == LinkStatus.Connected && agv != null && bridgeOk
    LifecycleResumeEffect(ready) {
        if (ready) container.vehicle.setVisible(true)
        onPauseOrDispose { container.vehicle.setVisible(false) }
    }
    if (session.link != LinkStatus.Connected || agv == null) {
        StatePanel(title = "장치 없음", primary = ActionSpec("세팅으로", onOpenWork))
        return
    }
    if (!bridgeOk) {
        StatePanel(title = "agv 미지원", body = "브리지 ${fw ?: "?"} · ${FeatureGate.BRIDGE_MIN} 이상", isError = true)
        return
    }
    when (val gate = state.gate) {
        CoreGate.Checking -> StatePanel(title = "읽는 중", loading = true)
        CoreGate.Busy -> StatePanel(title = "작업 중", loading = true)
        CoreGate.NoReply -> StatePanel(
            title = "메인보드 응답 없음", isError = true, primary = ActionSpec("다시 읽기", container.vehicle::retry),
        )
        is CoreGate.Old -> StatePanel(
            title = "구버전", body = "코어 ${gate.version} · ${FeatureGate.CORE_MIN} 이상", isError = true,
            primary = ActionSpec("다시 읽기", container.vehicle::retry),
        )
        is CoreGate.Ok -> VehicleScreen(
            agvLabel = "%02d호".format(agv),
            state = state,
            onStart = container.vehicle::start,
            onStop = container.vehicle::stop,
            onClearError = container.vehicle::clearError,
            onReboot = container.vehicle::reboot,
            onOpen = onOpen,
        )
    }
}

@Composable
fun VehicleScreen(
    agvLabel: String,
    state: VehicleState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onClearError: () -> Unit,
    onReboot: () -> Unit = {},
    onOpen: (VehicleFeature) -> Unit = {},
) {
    val status = state.status
    val view = status?.let(VehicleModel::view)
    var ask by rememberSaveable { mutableStateOf(Ask.None) }
    // 태그 경과 시간 갱신용 시계
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AgvSpacing.L)
                .padding(top = AgvSpacing.S),
            verticalArrangement = Arrangement.spacedBy(AgvSpacing.M),
        ) {
            if (view == null) {
                StatePanel(title = if (state.lost) "끊김" else "읽는 중", isError = state.lost, loading = !state.lost)
            } else {
                // 끊김: 마지막 값을 흐리게 남긴다
                Column(
                    modifier = Modifier.alpha(if (state.lost) 0.4f else 1f),
                    verticalArrangement = Arrangement.spacedBy(AgvSpacing.M),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FeatureMenu(enabled = !state.busy && !state.lost, onOpen = onOpen, onReboot = { ask = Ask.Reboot })
                        Spacer(Modifier.weight(1f))
                        LatencyChip(state.rttMs)
                    }
                    StatusCard(view)
                    view.tiles.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
                            row.forEach { Tile(it, Modifier.weight(1f)) }
                        }
                    }
                    InsetSection(title = "태그 이력") {
                        state.tags.forEachIndexed { i, t ->
                            if (i > 0) InsetDivider()
                            InsetRow {
                                Text(
                                    "${i + 1}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = AgvSpacing.L),
                                )
                                Text("${t.tag}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Text(
                                    VehicleModel.ageText(t.atMs?.let { now - it }),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (state.lost) WarningLine("끊김", alarm = true)
            }
            state.notice?.let { WarningLine(it) }
        }
        BottomActionArea {
            PrimaryActionRow {
                if (view?.hasError == true) {
                    PrimaryActionButton(
                        "오류 해제", { ask = Ask.Clear }, Modifier.weight(1f),
                        enabled = view.canClear && !state.busy && !state.lost, style = ActionStyle.Tinted,
                    )
                } else {
                    PrimaryActionButton(
                        "시작", { ask = Ask.Start }, Modifier.weight(1f),
                        enabled = view?.canStart == true && !state.busy && !state.lost,
                    )
                }
                PrimaryActionButton("정지", onStop, Modifier.weight(1f), style = ActionStyle.Danger)
            }
        }
    }
    when (ask) {
        Ask.Start -> ConfirmDialog(
            "$agvLabel 시작", "자동 주행", "시작",
            onConfirm = { ask = Ask.None; onStart() }, onDismiss = { ask = Ask.None },
        )
        Ask.Clear -> ConfirmDialog(
            "오류 해제", view?.title.orEmpty(), "해제",
            onConfirm = { ask = Ask.None; onClearError() }, onDismiss = { ask = Ask.None },
        )
        Ask.Reboot -> ConfirmDialog(
            "재부팅", agvLabel, "재부팅", danger = true, cancelFocused = true,
            onConfirm = { ask = Ask.None; onReboot() }, onDismiss = { ask = Ask.None },
        )
        Ask.None -> Unit
    }
}

private enum class Ask { None, Start, Clear, Reboot }

/** 기능 메뉴: 조종 · IO · 파라미터 · 튜닝 · 재부팅 (카테고리 드롭다운). */
@Composable
private fun FeatureMenu(enabled: Boolean, onOpen: (VehicleFeature) -> Unit, onReboot: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) {
            Text("기능")
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(AgvSizes.IconSmall))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            VehicleFeature.entries.forEach { feature ->
                DropdownMenuItem(text = { Text(feature.label) }, onClick = { open = false; onOpen(feature) })
            }
            DropdownMenuItem(text = { Text("재부팅") }, onClick = { open = false; onReboot() })
        }
    }
}

@Composable
private fun LatencyChip(rttMs: Int?, modifier: Modifier = Modifier) {
    rttMs ?: return
    Surface(modifier = modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Text(
            "$rttMs ms",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = AgvSpacing.M, vertical = AgvSpacing.Xxs),
        )
    }
}

@Composable
private fun StatusCard(view: VehicleView) {
    val bg = when (view.tone) {
        Tone.Run -> AgvTheme.status.ok
        Tone.Alarm -> AgvTheme.status.alarm
        Tone.Idle -> MaterialTheme.colorScheme.surfaceContainer
    }
    val fg = when {
        view.tone == Tone.Idle -> MaterialTheme.colorScheme.onSurface
        isSystemInDarkTheme() -> Color.Black
        else -> Color.White
    }
    Surface(color = bg, contentColor = fg, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(AgvSpacing.L), verticalAlignment = Alignment.Bottom) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
                Text(view.modeLabel, style = MaterialTheme.typography.bodySmall)
                Text(view.title, style = MaterialTheme.typography.headlineLarge)
                Text(view.subtitle.orEmpty(), style = MaterialTheme.typography.bodyLarge)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(view.speed, style = MaterialTheme.typography.headlineLarge)
                Text("m/min", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun Tile(tile: StatusTile, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Column(
            modifier = Modifier.padding(AgvSpacing.M).heightIn(min = AgvSpacing.Xxl * 2),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(tile.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
                Text(tile.value, style = MaterialTheme.typography.titleLarge)
                Text(tile.unit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
