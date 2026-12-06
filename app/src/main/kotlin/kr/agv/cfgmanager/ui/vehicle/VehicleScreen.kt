package kr.agv.cfgmanager.ui.vehicle

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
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
import kr.agv.cfgmanager.session.LinkStatus
import kr.agv.cfgmanager.ui.components.ActionSpec
import kr.agv.cfgmanager.ui.components.ActionStyle
import kr.agv.cfgmanager.ui.components.BottomActionArea
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.InsetSection
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.PrimaryActionRow
import kr.agv.cfgmanager.ui.components.StatePanel
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme

/**
 * 차량 상태 화면 진입점 (F3). 보이는 동안만 `ST` 를 읽는다. 제목줄(호기 · 뒤로)과 탭 연결은 통합 단계(F8) 몫.
 */
@Composable
fun VehicleRoute(container: AppContainer, onOpenWork: () -> Unit) {
    val session by container.session.state.collectAsStateWithLifecycle()
    val state by container.vehicle.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        container.vehicle.setVisible(true)
        onPauseOrDispose { container.vehicle.setVisible(false) }
    }
    val agv = session.snapshot?.config?.agv
    if (session.link != LinkStatus.Connected || agv == null) {
        StatePanel(title = "장치 없음", primary = ActionSpec("세팅으로", onOpenWork))
        return
    }
    VehicleScreen(
        agvLabel = "%02d호".format(agv),
        state = state,
        onStart = container.vehicle::start,
        onStop = container.vehicle::stop,
        onClearError = container.vehicle::clearError,
    )
}

@Composable
fun VehicleScreen(
    agvLabel: String,
    state: VehicleState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onClearError: () -> Unit,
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
                    LatencyChip(state.rttMs, Modifier.align(Alignment.End))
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
        Ask.None -> Unit
    }
}

private enum class Ask { None, Start, Clear }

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
