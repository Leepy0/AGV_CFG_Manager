package kr.agv.cfgmanager.ui.tune

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.delay
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.ui.components.ActionSpec
import kr.agv.cfgmanager.ui.components.ActionStyle
import kr.agv.cfgmanager.ui.components.BottomActionArea
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.PrimaryActionRow
import kr.agv.cfgmanager.ui.components.SmallTextAction
import kr.agv.cfgmanager.ui.components.StatePanel
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.theme.AgvSpacing

/** 하단 탭 `차량` (F8 이 연결) 의 튜닝 진입 함수. [agvId] = 연결된 메인보드 호기. */
@Composable
fun TuneRoute(container: AppContainer, agvId: Int, onClose: () -> Unit) {
    val vm: TuneViewModel = viewModel(factory = viewModelFactory {
        initializer { TuneViewModel(TuneViewModel.sessionLink(container, agvId)) }
    })
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(vm) {
        vm.resume()
        onPauseOrDispose { vm.pause() }
    }
    TuneScreen(ui, "%02d호".format(agvId), vm::enter, vm::key, vm::stop, vm::reboot, onClose)
}

private const val BLINK_MS = 500L

private enum class TuneDialog { Enter, Reboot }

/** 튜닝 화면: FND 5글자 미러 + 키 6개 + [START | 정지]. 종료 = 재부팅 (FT-40 · FT-41). */
@Composable
fun TuneScreen(
    ui: TuneUi,
    agvLabel: String,
    onEnter: () -> Unit,
    onKey: (Int) -> Unit,
    onStop: () -> Unit,
    onReboot: () -> Unit,
    onClose: () -> Unit,
) {
    var dialog by rememberSaveable { mutableStateOf<TuneDialog?>(TuneDialog.Enter) }
    val active = ui.phase == TunePhase.Active
    BackHandler(enabled = active) { dialog = TuneDialog.Reboot }

    when (ui.phase) {
        TunePhase.Active -> TuneBody(ui, onKey, onStop, onReboot = { dialog = TuneDialog.Reboot })
        TunePhase.Ended -> StatePanel(
            title = "종료",
            body = ui.notice,
            primary = ActionSpec("닫기", onClose),
            modifier = Modifier.fillMaxSize(),
        )
        TunePhase.Idle -> StatePanel(
            title = "튜닝",
            body = ui.notice,
            isError = ui.notice != null,
            primary = ActionSpec("진입") { dialog = TuneDialog.Enter },
            secondary = ActionSpec("닫기", onClose),
            modifier = Modifier.fillMaxSize(),
        )
    }

    when (dialog) {
        TuneDialog.Enter -> if (ui.phase == TunePhase.Idle) ConfirmDialog(
            title = "튜닝",
            text = "차량 주행",
            confirmLabel = "진입",
            onConfirm = { dialog = null; onEnter() },
            onDismiss = { dialog = null; onClose() },
        )
        TuneDialog.Reboot -> ConfirmDialog(
            title = "재부팅",
            text = agvLabel,
            confirmLabel = "재부팅",
            danger = true,
            cancelFocused = true,
            onConfirm = { dialog = null; onReboot() },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun TuneBody(ui: TuneUi, onKey: (Int) -> Unit, onStop: () -> Unit, onReboot: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = AgvSpacing.L),
            verticalArrangement = Arrangement.spacedBy(AgvSpacing.S),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    ui.notice?.let { WarningLine(it, alarm = true) }
                        ?: if (ui.lost) WarningLine("응답 없음") else Unit
                }
                SmallTextAction("재부팅", onReboot)
            }
            Fnd(ui)
            KeyRow("MODE" to TuneKeys.MODE, "SHIFT" to TuneKeys.SHIFT, "UP" to TuneKeys.UP, onKey = onKey)
            KeyRow("DOWN" to TuneKeys.DOWN, "SET" to TuneKeys.SET, "RESET" to TuneKeys.RESET, onKey = onKey)
        }
        BottomActionArea {
            PrimaryActionRow {
                PrimaryActionButton("START", { onKey(TuneKeys.START) }, Modifier.weight(1f))
                PrimaryActionButton("정지", onStop, Modifier.weight(1f), style = ActionStyle.Danger)
            }
        }
    }
}

@Composable
private fun KeyRow(vararg keys: Pair<String, Int>, onKey: (Int) -> Unit) {
    PrimaryActionRow {
        keys.forEach { (label, code) ->
            PrimaryActionButton(label, { onKey(code) }, Modifier.weight(1f), style = ActionStyle.Tinted)
        }
    }
}

/** FND 5자리. 점 · 깜박임은 b0 = 첫 글자 ~ b4 = 끝 글자 ([TuneUi.dotAt] · [TuneUi.blinkAt]). 응답이 끊기면 흐리게. */
@Composable
private fun Fnd(ui: TuneUi) {
    var blinkOn by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { while (true) { delay(BLINK_MS); blinkOn = !blinkOn } }
    Surface(
        modifier = Modifier.fillMaxWidth().alpha(if (ui.lost) 0.4f else 1f),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(modifier = Modifier.padding(AgvSpacing.L), horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
            ui.text.padEnd(5).take(5).forEachIndexed { i, c ->
                val hidden = ui.blinkAt(i) && !blinkOn
                Box(modifier = Modifier.weight(1f).aspectRatio(0.7f), contentAlignment = Alignment.Center) {
                    Text(
                        if (hidden) " " else c.toString(),
                        style = MaterialTheme.typography.headlineLarge.copy(fontFamily = FontFamily.Monospace),
                        textAlign = TextAlign.Center,
                    )
                    if (ui.dotAt(i)) {
                        Box(
                            modifier = Modifier.align(Alignment.BottomEnd).size(AgvSpacing.S)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                        )
                    }
                }
            }
        }
    }
}
