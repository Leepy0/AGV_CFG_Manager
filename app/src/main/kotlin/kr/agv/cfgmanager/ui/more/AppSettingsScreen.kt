package kr.agv.cfgmanager.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.BuildConfig
import kr.agv.cfgmanager.data.AppSettings
import kr.agv.cfgmanager.data.ThemeMode
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.HelpSpec
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.InsetSection
import kr.agv.cfgmanager.ui.components.OutlinedButton
import kr.agv.cfgmanager.ui.components.Switch
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing

private val CONNECT_HELP = HelpSpec(
    title = "보드 찾기 · 연결",
    lines = listOf(
        "응답 유휴 시간: 150~800ms · 기본 250ms",
        "응답 잘림 · 느린 휴대폰: 값 올림",
        "응답 유휴 시간: 다음 연결부터 적용",
        "연속 모드 기본: 세팅 탭 연속 모드 초기값",
    ),
)

private val UPDATE_HELP = HelpSpec(
    title = "업데이트",
    lines = listOf(
        "자동 확인: 앱 실행 3초 뒤 1회",
        "실패 시 알림 없음",
        "끄면 정보 화면에서만 확인",
    ),
)

/** 설정 화면 (F-G1): 테마 · 스캔 시간 · 연속 모드 기본 · 응답 유휴 시간 · 업데이트 자동 확인 · 디버그 가짜 브리지. */
@Composable
fun AppSettingsScreen(container: AppContainer) {
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmFake by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AgvSpacing.L),
        verticalArrangement = Arrangement.spacedBy(AgvSpacing.L),
    ) {
        InsetSection(title = "테마") {
            ThemeMode.entries.forEachIndexed { index, mode ->
                if (index > 0) InsetDivider()
                ChoiceRow(
                    label = when (mode) {
                        ThemeMode.System -> "시스템 설정"
                        ThemeMode.Light -> "라이트"
                        ThemeMode.Dark -> "다크"
                    },
                    selected = settings.themeMode == mode,
                    onSelect = { container.settings.update { it.copy(themeMode = mode) } },
                )
            }
        }

        InsetSection(title = "보드 찾기 · 연결", help = CONNECT_HELP) {
            StepperRow(
                label = "스캔 시간",
                value = "${settings.scanSeconds}초",
                canDown = settings.scanSeconds > AppSettings.SCAN_MIN_SECONDS,
                canUp = settings.scanSeconds < AppSettings.SCAN_MAX_SECONDS,
                onDown = { container.settings.update { it.copy(scanSeconds = it.scanSeconds - AppSettings.SCAN_STEP_SECONDS) } },
                onUp = { container.settings.update { it.copy(scanSeconds = it.scanSeconds + AppSettings.SCAN_STEP_SECONDS) } },
            )
            InsetDivider()
            StepperRow(
                label = "응답 유휴 시간",
                value = "${settings.responseIdleMs}ms",
                canDown = settings.responseIdleMs > AppSettings.IDLE_MIN_MS,
                canUp = settings.responseIdleMs < AppSettings.IDLE_MAX_MS,
                onDown = { container.settings.update { it.copy(responseIdleMs = it.responseIdleMs - AppSettings.IDLE_STEP_MS) } },
                onUp = { container.settings.update { it.copy(responseIdleMs = it.responseIdleMs + AppSettings.IDLE_STEP_MS) } },
            )
            InsetDivider()
            SwitchRow(
                label = "연속 모드 기본",
                checked = settings.batchByDefault,
                onToggle = { container.settings.update { it.copy(batchByDefault = !it.batchByDefault) } },
            )
        }

        InsetSection(title = "업데이트", help = UPDATE_HELP) {
            SwitchRow(
                label = "자동 확인",
                checked = settings.autoUpdateCheck,
                onToggle = { container.settings.update { it.copy(autoUpdateCheck = !it.autoUpdateCheck) } },
            )
        }

        InsetSection(title = "개발자 옵션") {
            SwitchRow(
                label = "숨김 파라미터",
                checked = settings.developerOptions,
                onToggle = { container.settings.update { it.copy(developerOptions = !it.developerOptions) } },
            )
            if (BuildConfig.DEBUG) {
                InsetDivider()
                SwitchRow(
                    label = "가짜 브리지",
                    checked = settings.fakeBridge,
                    onToggle = { confirmFake = true },
                )
            }
        }
        Spacer(modifier = Modifier.size(AgvSpacing.Xl))
    }

    if (confirmFake) {
        ConfirmDialog(
            title = "가짜 브리지 변경",
            text = "연결 끊김",
            confirmLabel = "변경",
            cancelFocused = true,
            onConfirm = {
                confirmFake = false
                container.settings.update { it.copy(fakeBridge = !it.fakeBridge) }
                scope.launch { container.session.disconnect(notice = "가짜 브리지 변경 · 연결 끊김") }
            },
            onDismiss = { confirmFake = false },
        )
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    InsetRow(modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(AgvSpacing.S))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** 값을 −/+ 로 바꾸는 줄. 글자 버튼을 쓴다 (material-icons-core 에 −/+ 가 없다). 값 칸은 고정 폭이라 버튼 열이 맞는다. */
@Composable
private fun StepperRow(
    label: String,
    value: String,
    canDown: Boolean,
    canUp: Boolean,
    onDown: () -> Unit,
    onUp: () -> Unit,
) {
    InsetRow {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onDown, enabled = canDown, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(AgvSizes.StepperValueWidth),
        )
        OutlinedButton(onClick = onUp, enabled = canUp, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) {
            Text("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    InsetRow(modifier = Modifier.clickable(role = Role.Switch, onClick = onToggle)) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
