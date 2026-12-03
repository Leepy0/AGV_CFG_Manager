package kr.agv.cfgmanager.ui.config

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import kr.agv.cfgmanager.ui.components.OutlinedButton
import kr.agv.cfgmanager.ui.components.insetGroup
import kr.agv.cfgmanager.ui.components.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import kr.agv.cfgmanager.ui.components.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.apply.ApplyUi
import kr.agv.cfgmanager.apply.ResultAction
import kr.agv.cfgmanager.core.bridge.BridgeConfig
import kr.agv.cfgmanager.core.bridge.CfgState
import kr.agv.cfgmanager.core.bridge.ConfigKey

import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.BottomActionArea
import kr.agv.cfgmanager.ui.components.HelpSpec
import kr.agv.cfgmanager.ui.components.IconLine
import kr.agv.cfgmanager.ui.components.InsetGroup
import kr.agv.cfgmanager.ui.components.InsetListItem
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.SectionTitle
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvStepperText
import kr.agv.cfgmanager.ui.theme.AgvTheme

/**
 * 설정 탭. 상태에 따라 폼 · 진행 패널 · 결과 카드 중 하나를 보인다 (docs/DEVELOPMENT_PLAN.md 5.3).
 * [onEditProfile] 은 선택한 프로필의 편집 화면을 연다 (null 이면 프로필 목록).
 */
@Composable
fun SettingsRoute(
    container: AppContainer,
    onOpenConsole: () -> Unit,
    onOpenBoards: () -> Unit,
    onEditProfile: (String?) -> Unit,
) {
    val vm: SettingsViewModel = viewModel(factory = viewModelFactory {
        initializer { SettingsViewModel(container) }
    })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val running = ui.apply is ApplyUi.Running
    var confirmRestore by remember { mutableStateOf(false) }

    // 적용 중에는 뒤로 가기로 빠져나가지 않는다 (취소 버튼으로만).
    BackHandler(enabled = running) { }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        Box(modifier = Modifier.weight(1f)) {
            when (val a = ui.apply) {
                is ApplyUi.Running -> ApplyProgressPanel(a, onCancel = vm::cancelApply)
                is ApplyUi.Done -> ResultPanel(
                    done = a,
                    notice = ui.notice,
                    nextAgv = ui.batchNextAgv,
                    onAction = { action ->
                        when (action) {
                            ResultAction.NextAgv -> {
                                vm.dismissResult()
                                onOpenBoards()
                            }
                            ResultAction.Retry -> vm.retryApply()
                            ResultAction.Console -> onOpenConsole()
                            ResultAction.Reboot -> vm.reboot()
                            ResultAction.Boards, ResultAction.NextBoard -> {
                                vm.dismissResult()
                                onOpenBoards()
                            }
                            ResultAction.CloseSetup -> vm.closeSetupMode()
                            ResultAction.Restore -> confirmRestore = true
                            ResultAction.Dismiss -> vm.dismissResult()
                        }
                    },
                )
                ApplyUi.Idle -> FormBody(ui, vm, onOpenBoards, onEditProfile)
            }
        }
        val done = ui.apply as? ApplyUi.Done
        if (confirmRestore && done != null) {
            // 되돌리면 지금 값 위에 이전 값을 다시 저장하고 재부팅한다. 이름과 영향을 적고 기본 선택은 취소다.
            ConfirmDialog(
                title = "이전 값으로 복원",
                text = "${agvLabel(done.agv)}\n· 적용 직전 값 재저장 · 재부팅\n" + if (done.restorePasswordKnown) {
                    "· Wi-Fi 비밀번호 복원"
                } else {
                    "· 이전 Wi-Fi 비밀번호 모름 · 미전송\n· 비밀번호 변경 시 새 비밀번호 유지"
                },
                confirmLabel = "복원",
                cancelFocused = true,
                onConfirm = {
                    confirmRestore = false
                    vm.restore()
                },
                onDismiss = { confirmRestore = false },
            )
        }
        if (ui.apply is ApplyUi.Idle) {
            BottomBar(ui, vm)
        }
    }
}

@Composable
private fun FormBody(
    ui: SettingsUi,
    vm: SettingsViewModel,
    onOpenBoards: () -> Unit,
    onEditProfile: (String?) -> Unit,
) {
    val draft = ui.draft
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AgvSpacing.L)
            .padding(top = AgvSpacing.S),
        verticalArrangement = Arrangement.spacedBy(AgvSpacing.M),
    ) {
        ui.linkNote?.let { note ->
            NoticeLine(note, isError = false)
        }
        if (ui.batch.enabled) {
            BatchLine(ui)
        }
        ui.batchAdvice?.let { advice -> BatchAdviceBlock(advice, vm) }
        ui.notice?.let { NoticeLine(it, isError = true) }
        if (draft == null) {
            Text(
                "보드 없음",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onOpenBoards,
                modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
            ) { Text("보드 선택") }
            return@Column
        }
        val editable = ui.linked
        AgvNumberRow(ui, vm, editable)
        SummaryCard(ui, onEditProfile)
        SwitchRow(
            title = "연속 모드",
            checked = ui.batch.enabled,
            enabled = true,
            onToggle = { vm.setBatch(!ui.batch.enabled) },
        )
        // 프로필이 값을 다 채우므로 보통은 호기 번호만 바꾸고 [적용] 한다. 세부 값은 접어 두고, 오류가 있으면 펼친다.
        val detailsOpen = FormGroup.Details in ui.expanded || (ui.check?.errorCount ?: 0) > 0
        ExpandRow(
            title = "세부 값 편집",
            summary = "Wi-Fi 비밀번호 · 네트워크 · 서버 · 고급",
            expanded = detailsOpen,
            onToggle = { vm.toggleGroup(FormGroup.Details) },
        )
        if (!detailsOpen) {
            Spacer(modifier = Modifier.size(AgvSpacing.Xl))
            return@Column
        }
        SwitchRow(
            title = "저장만",
            checked = ui.saveOnly,
            enabled = ui.linked,
            onToggle = { vm.setSaveOnly(!ui.saveOnly) },
        )
        FormSectionTitle("Wi-Fi")
        SsidField(ui, vm, editable)
        PasswordField(ui, vm, editable)

        FormSectionTitle("네트워크", IP_HELP)
        IpModeRow(ui, vm, editable)
        ConfigInput(ui, vm, ConfigKey.IP, "IP", editable && draft.ipMode == IpMode.Manual, KeyboardType.Decimal, device = deviceText(ui, ConfigKey.IP))
        ui.ruleMismatchIp?.let { ruleIp ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    NoticeLine("규칙과 다름 · 규칙값 $ruleIp", isError = false)
                }
                EndTextButton("규칙값으로", enabled = editable) { vm.useRuleIp() }
            }
        }
        if (draft.ipMode == IpMode.Dhcp) {
            NoticeLine("DHCP · IP 예약 필요", isError = false)
        }
        ConfigInput(ui, vm, ConfigKey.MASK, "마스크", editable, KeyboardType.Decimal, device = deviceText(ui, ConfigKey.MASK))
        ConfigInput(ui, vm, ConfigKey.GW, "게이트웨이", editable, KeyboardType.Decimal, device = deviceText(ui, ConfigKey.GW))
        ExpandRow(
            title = "고급 · DNS",
            summary = "장치: ${deviceText(ui, ConfigKey.DNS)} · ${deviceText(ui, ConfigKey.DNS2)}",
            expanded = FormGroup.Dns in ui.expanded,
            onToggle = { vm.toggleGroup(FormGroup.Dns) },
        )
        if (FormGroup.Dns in ui.expanded) {
            if (!ui.dnsSupported && ui.device != null) {
                NoticeLine("DNS 미지원 · 펌웨어 0.5.5 이상 필요", isError = false)
            }
            val dnsEnabled = editable && ui.dnsSupported
            ConfigInput(ui, vm, ConfigKey.DNS, "DNS", dnsEnabled, KeyboardType.Decimal, device = deviceText(ui, ConfigKey.DNS))
            ConfigInput(ui, vm, ConfigKey.DNS2, "보조 DNS", dnsEnabled, KeyboardType.Decimal, device = deviceText(ui, ConfigKey.DNS2))
        }

        FormSectionTitle("서버")
        ConfigInput(ui, vm, ConfigKey.SERVER, "서버 IP", editable, KeyboardType.Decimal, device = deviceText(ui, ConfigKey.SERVER))
        Row(horizontalArrangement = Arrangement.spacedBy(AgvSpacing.M)) {
            Column(modifier = Modifier.weight(1f)) {
                ConfigInput(ui, vm, ConfigKey.SERVER_PORT, "서버 포트", editable, KeyboardType.Number, device = deviceText(ui, ConfigKey.SERVER_PORT))
            }
            Column(modifier = Modifier.weight(1f)) {
                ConfigInput(ui, vm, ConfigKey.LOCAL_PORT, "수신 포트", editable, KeyboardType.Number, device = deviceText(ui, ConfigKey.LOCAL_PORT))
            }
        }

        ExpandRow(
            title = "고급 · RFID · 보드레이트 · 주기",
            summary = "RFID ${deviceText(ui, ConfigKey.RFID_DST)}:${deviceText(ui, ConfigKey.RFID_PORT)}",
            expanded = FormGroup.Advanced in ui.expanded,
            onToggle = { vm.toggleGroup(FormGroup.Advanced) },
        )
        if (FormGroup.Advanced in ui.expanded) {
            ConfigInput(ui, vm, ConfigKey.RFID_DST, "RFID 송신 IP · off 가능", editable, KeyboardType.Decimal, device = deviceText(ui, ConfigKey.RFID_DST))
            ConfigInput(ui, vm, ConfigKey.RFID_PORT, "RFID 포트", editable, KeyboardType.Number, device = deviceText(ui, ConfigKey.RFID_PORT))
            ConfigInput(ui, vm, ConfigKey.MAIN_BAUD, "메인보드 보드레이트", editable, KeyboardType.Number, device = deviceText(ui, ConfigKey.MAIN_BAUD))
            ConfigInput(ui, vm, ConfigKey.RFID_BAUD, "RFID 보드레이트", editable, KeyboardType.Number, device = deviceText(ui, ConfigKey.RFID_BAUD))
            ConfigInput(ui, vm, ConfigKey.HB_MS, "heartbeat 주기 ms · 0 끔", editable, KeyboardType.Number, device = deviceText(ui, ConfigKey.HB_MS))
        }

        Spacer(modifier = Modifier.size(AgvSpacing.Xl))
    }
}

/** 프로필 선택(드롭다운) + [편집]. 프로필을 고르면 호기 번호만 남기고 값을 채운다 (F-E4). */
@Composable
private fun ProfileRow(ui: SettingsUi, vm: SettingsViewModel, onEditProfile: (String?) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("프로필", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(AgvSizes.LabelColumn))
        Box(modifier = Modifier.weight(1f)) {
            OutlinedButton(
                onClick = { menuOpen = true },
                enabled = ui.profiles.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
            ) {
                Text(
                    ui.selectedProfile?.name ?: if (ui.profiles.isEmpty()) "불러오는 중" else "프로필 선택",
                    modifier = Modifier.weight(1f),
                )
                StatusIcon(Icons.Filled.KeyboardArrowDown, MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                ui.profiles.forEach { profile ->
                    DropdownMenuItem(
                        text = { Text(profile.name) },
                        onClick = {
                            menuOpen = false
                            vm.selectProfile(profile.id)
                        },
                    )
                }
            }
        }
        // 프로필을 고르지 않았으면 편집할 대상이 없다. "새 프로필" 로 빠지지 않도록 막는다 (프로필 목록에서 만든다).
        EndTextButton("편집", enabled = ui.selectedProfile != null) { ui.selectedProfile?.let { onEditProfile(it.id) } }
    }
}

/** 연속 세팅 진행 줄: 다음 호기와 프로필. 배너 문구는 보드 탭과 같다 (5.2). */
@Composable
private fun BatchLine(ui: SettingsUi) {
    val next = ui.batchNextAgv
    val profile = ui.batch.profileName
    IconLine(
        icon = Icons.Filled.Info,
        tint = MaterialTheme.colorScheme.onSurface,
        text = "연속 세팅 · 다음 ${next?.let { agvLabel(it) } ?: "-"}${profile?.let { " · $it" }.orEmpty()}",
        textStyle = MaterialTheme.typography.titleSmall,
    )
}

/** 이미 설정된 보드 경고 (F-B2). 자동 채움은 멈춘 상태이고 [덮어쓰기] 를 눌러야 채운다. */
@Composable
private fun BatchAdviceBlock(advice: CfgState, vm: SettingsViewModel) {
    var confirm by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
        NoticeLine("이미 설정된 보드 · ${if (advice == CfgState.TRIAL) "확인 대기" else "저장됨"}", isError = true)
        OutlinedButton(
            onClick = { confirm = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
        ) { Text("덮어쓰기") }
    }
    if (confirm) {
        ConfirmDialog(
            title = "덮어쓰기",
            text = "이미 설정된 보드\n· 자동 채움 중지됨\n· 다음 호기 · 프로필 값으로 덮어씀",
            confirmLabel = "덮어쓰기",
            cancelFocused = true,
            onConfirm = {
                confirm = false
                vm.overwriteBatch()
            },
            onDismiss = { confirm = false },
        )
    }
}

/** 호기 번호: 22sp 숫자 칸과 −/+. 숫자 자판. 다음 번호 제안(이력 기준)을 함께 보인다. */
@Composable
private fun AgvNumberRow(ui: SettingsUi, vm: SettingsViewModel, editable: Boolean) {
    val draft = ui.draft ?: return
    val agvText = draft.raw(ConfigKey.AGV)
    val message = ui.check?.messageFor(ConfigKey.AGV)
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
        // 라벨을 위로 올려 입력칸이 남는 폭을 쓴다. 좁은 폰이나 큰 글꼴에서도 −/+ 가 넘치지 않는다.
        SectionTitle("호기 번호", modifier = Modifier.offset(x = -AgvSpacing.L))
        Row(
            modifier = Modifier.height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S),
        ) {
            OutlinedButton(
                onClick = { vm.stepAgv(-1) },
                enabled = editable,
                modifier = Modifier.fillMaxHeight().heightIn(min = AgvSizes.TouchMin),
            ) {
                Text(
                    "−",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { contentDescription = "호기 번호 1 감소" },
                )
            }
            OutlinedTextField(
                value = agvText,
                onValueChange = { vm.setValue(ConfigKey.AGV, it) },
                enabled = editable,
                singleLine = true,
                textStyle = AgvStepperText.copy(textAlign = TextAlign.Center),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                isError = message?.isError == true,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = { vm.stepAgv(1) },
                enabled = editable,
                modifier = Modifier.fillMaxHeight().heightIn(min = AgvSizes.TouchMin),
            ) {
                Text(
                    "+",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { contentDescription = "호기 번호 1 증가" },
                )
            }
        }
        // [장치값으로] 는 숫자 줄에 두면 좁아서 글자가 세로로 쪼개진다. 장치 값 줄의 오른쪽에 둔다.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "장치: ${deviceText(ui, ConfigKey.AGV)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (ui.device != null) {
                EndTextButton("장치값으로", enabled = editable) { vm.resetToDevice() }
            }
        }
        ui.nextAgvHint?.let { hint ->
            if (hint.toString() != agvText) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "다음 ${agvLabel(hint)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    EndTextButton("적용", enabled = editable) { vm.setAgvHint(hint) }
                }
            }
        }
        FieldMessageLine(message)
    }
}

/** 지금 적용될 핵심 값 요약. 바뀌는 항목에는 "변경" 표식이 붙는다. 세부 값을 열지 않아도 무엇이 나가는지 보인다. */
@Composable
private fun SummaryCard(ui: SettingsUi, onEditProfile: (String?) -> Unit) {
    val draft = ui.draft ?: return
    val pass = draft.raw(ConfigKey.PASS)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = AgvSpacing.L, vertical = AgvSpacing.M),
            verticalArrangement = Arrangement.spacedBy(AgvSpacing.S),
        ) {
            // 프로필은 보드를 고르기 전에 정했다. 여기서는 어느 프로필 값인지 보이고, 값을 고치러 갈 수만 있게 한다.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "적용할 값 · ${ui.selectedProfile?.name ?: "프로필 없음"}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                EndTextButton("프로필 편집", enabled = ui.selectedProfile != null) { ui.selectedProfile?.let { onEditProfile(it.id) } }
            }
            SummaryLine("Wi-Fi", draft.raw(ConfigKey.SSID).ifEmpty { "—" }, ConfigKey.SSID in ui.changed)
            SummaryLine(
                "비밀번호",
                if (pass.isEmpty()) "유지" else "${pass.length}자",
                ConfigKey.PASS in ui.changed,
            )
            SummaryLine("IP", draft.raw(ConfigKey.IP).ifEmpty { "—" }, ConfigKey.IP in ui.changed)
            SummaryLine(
                "서버",
                "${draft.raw(ConfigKey.SERVER).ifEmpty { "—" }}:${draft.raw(ConfigKey.SERVER_PORT)}",
                ConfigKey.SERVER in ui.changed || ConfigKey.SERVER_PORT in ui.changed,
            )
        }
    }
}

@Composable
private fun SummaryLine(label: String, value: String, changed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(AgvSizes.LabelColumn),
        )
        Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (changed) {
            StatusIcon(Icons.Filled.Edit, MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(AgvSpacing.Xxs))
            Text("변경", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun SsidField(ui: SettingsUi, vm: SettingsViewModel, editable: Boolean) {
    val draft = ui.draft ?: return
    var menuOpen by remember { mutableStateOf(false) }
    FieldBlock(ui, ConfigKey.SSID, "SSID") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draft.raw(ConfigKey.SSID),
                onValueChange = { vm.setSsidText(it) },
                enabled = editable,
                singleLine = true,
                keyboardOptions = textOptions(KeyboardType.Ascii),
                isError = ui.check?.messageFor(ConfigKey.SSID)?.isError == true,
                modifier = Modifier.weight(1f),
            )
            Box {
                TextButton(
                    onClick = { menuOpen = true },
                    enabled = editable && ui.networkSsids.isNotEmpty(),
                    modifier = Modifier.heightIn(min = AgvSizes.TouchMin),
                ) { Text("목록") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    ui.networkSsids.forEach { ssid ->
                        DropdownMenuItem(
                            text = { Text(ssid) },
                            onClick = {
                                menuOpen = false
                                vm.setSsidText(ssid)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordField(ui: SettingsUi, vm: SettingsViewModel, editable: Boolean) {
    val draft = ui.draft ?: return
    val show = ui.showPassword
    FieldBlock(ui, ConfigKey.PASS, "비밀번호", deviceOverride = deviceText(ui, ConfigKey.PASS)) {
        Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
            OutlinedTextField(
                value = draft.raw(ConfigKey.PASS),
                onValueChange = { vm.setValue(ConfigKey.PASS, it) },
                enabled = editable,
                singleLine = true,
                placeholder = { Text("비움 유지 · - 오픈 AP") },
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = textOptions(if (show) KeyboardType.Ascii else KeyboardType.Password),
                trailingIcon = {
                    TextButton(
                        onClick = { vm.togglePassword() },
                        enabled = editable,
                        modifier = Modifier.heightIn(min = AgvSizes.TouchMin),
                    ) { Text(if (show) "숨기기" else "보기") }
                },
                isError = ui.check?.messageFor(ConfigKey.PASS)?.isError == true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier
                    .heightIn(min = AgvSizes.TouchMin)
                    .clickable(role = Role.Checkbox, enabled = editable) { vm.setRememberPassword(!ui.rememberPassword) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = ui.rememberPassword, onCheckedChange = null, enabled = editable)
                Spacer(modifier = Modifier.width(AgvSpacing.S))
                Text("이 비밀번호 저장", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun IpModeRow(ui: SettingsUi, vm: SettingsViewModel, editable: Boolean) {
    val draft = ui.draft ?: return
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
        Text("IP 모드", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S), verticalAlignment = Alignment.CenterVertically) {
            ModeOption("규칙", draft.ipMode == IpMode.Rule, enabled = editable && ui.ruleAvailable) { vm.setIpMode(IpMode.Rule) }
            ModeOption("DHCP", draft.ipMode == IpMode.Dhcp, enabled = editable) { vm.setIpMode(IpMode.Dhcp) }
            ModeOption("직접", draft.ipMode == IpMode.Manual, enabled = editable) { vm.setIpMode(IpMode.Manual) }
        }
    }
}

@Composable
private fun ModeOption(label: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .heightIn(min = AgvSizes.TouchMin)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(modifier = Modifier.width(AgvSpacing.S))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
        )
    }
}

/** 숫자 · IP 한 칸. [device] 는 장치 현재값 표시. */
@Composable
private fun ConfigInput(
    ui: SettingsUi,
    vm: SettingsViewModel,
    key: ConfigKey,
    label: String,
    enabled: Boolean,
    keyboard: KeyboardType,
    device: String,
) {
    val draft = ui.draft ?: return
    FieldBlock(ui, key, label, deviceOverride = device) {
        OutlinedTextField(
            value = draft.raw(key),
            onValueChange = { vm.setValue(key, it) },
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Next),
            isError = ui.check?.messageFor(key)?.isError == true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 항목 한 줄 묶음: 이름 · 변경 표식 · 입력 · 장치 현재값 · 검증 안내 한 줄.
 * 변경은 아이콘 + 글자로 알린다(색만 쓰지 않는다).
 */
@Composable
private fun FieldBlock(
    ui: SettingsUi,
    key: ConfigKey,
    label: String,
    deviceOverride: String? = null,
    input: @Composable () -> Unit,
) {
    val changed = key in ui.changed
    val message = ui.check?.messageFor(key)
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (changed) {
                StatusIcon(Icons.Filled.Edit, MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(AgvSpacing.Xxs))
                Text("변경", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        input()
        // 장치 값은 바뀐 항목에만 보인다. 같은 값을 줄마다 되풀이하면 폼이 길어진다.
        if (changed) {
            Text(
                "장치: ${deviceOverride ?: deviceText(ui, key)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FieldMessageLine(message)
    }
}

@Composable
private fun FieldMessageLine(message: FieldMessage?) {
    message ?: return
    NoticeLine(message.text, isError = message.isError)
}

/** 아이콘 + 글자 한 줄 안내. 오류는 알람 색 + 경고 아이콘, 나머지는 보조 글자색. */
@Composable
private fun NoticeLine(text: String, isError: Boolean) {
    if (isError) {
        WarningLine(text, alarm = true)
        return
    }
    IconLine(Icons.Filled.Info, MaterialTheme.colorScheme.onSurfaceVariant, text)
}

@Composable
private fun ExpandRow(title: String, summary: String, expanded: Boolean, onToggle: () -> Unit) {
    InsetGroup {
        InsetListItem(
            title = title,
            subtitle = summary,
            trailing = {
                StatusIcon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            onClick = onToggle,
        )
    }
}

@Composable
private fun BottomBar(ui: SettingsUi, vm: SettingsViewModel) {
    val check = ui.check
    val summary = when {
        ui.draft == null -> "보드 없음"
        !ui.linked -> "연결 끊김"
        check == null -> ""
        check.errorCount > 0 -> "변경 ${ui.changed.size}개 · 오류 ${check.errorCount}"
        ui.changed.isEmpty() -> "변경 없음"
        else -> "변경 ${ui.changed.size}개 · 검증 통과"
    }
    BottomActionArea {
        Text(summary, style = MaterialTheme.typography.titleSmall)
        PrimaryActionButton(
            text = if (ui.saveOnly) "저장만" else "적용 · 재부팅",
            onClick = { vm.startApply() },
            enabled = ui.canApply,
        )
    }
}

/** 켜고 끄는 선택 한 줄: 제목 · 스위치. 줄 전체가 누르는 영역이다. */
@Composable
private fun SwitchRow(title: String, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    InsetGroup {
        InsetListItem(
            title = title,
            trailing = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
            onClick = onToggle,
            enabled = enabled,
        )
    }
}

/** 카드 밖 폼의 섹션 제목: 화면 여백선에 맞춰 필드와 같은 왼쪽선. */
@Composable
private fun FormSectionTitle(text: String, help: HelpSpec? = null) {
    SectionTitle(text, modifier = Modifier.offset(x = -AgvSpacing.L), help = help)
}

/** 오른쪽 끝에 붙는 글자 버튼: 끝 안쪽 여백 0 으로 여백선에 맞춘다. */
@Composable
private fun EndTextButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(start = AgvSpacing.M),
        modifier = Modifier.heightIn(min = AgvSizes.TouchMin),
    ) { Text(text, modifier = Modifier.widthIn(min = ButtonDefaults.MinWidth - AgvSpacing.M), textAlign = TextAlign.End) }
}

private val IP_HELP = HelpSpec(
    "IP 모드",
    listOf("규칙 · 호기 번호로 IP 계산 (규칙 있는 프로필)", "DHCP · 서버에서 IP 예약 필요", "직접 · 수동 입력", "게이트웨이 · 고정 IP 권장, ACS 설정과 일치"),
)

@Composable
private fun StatusIcon(icon: ImageVector, tint: Color) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(AgvSizes.IconSmall))
}

/** 장치 현재값 문구. 장치가 DNS 를 지원하지 않으면 지원 안 함. 비밀번호는 길이만. */
private fun deviceText(ui: SettingsUi, key: ConfigKey): String {
    val device: BridgeConfig = ui.device ?: return "—"
    return when (key) {
        ConfigKey.PASS -> device.passLength?.let { "(${it}자)" } ?: "—"
        ConfigKey.DNS, ConfigKey.DNS2 -> if (ui.dnsSupported) device.canonical(key) ?: "—" else "지원 안 함"
        else -> device.canonical(key) ?: "—"
    }
}

private fun textOptions(keyboard: KeyboardType): KeyboardOptions = KeyboardOptions(
    keyboardType = keyboard,
    capitalization = KeyboardCapitalization.None,
    autoCorrectEnabled = false,
    imeAction = ImeAction.Next,
)
