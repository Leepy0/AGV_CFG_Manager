package kr.agv.cfgmanager.ui.boards

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import kr.agv.cfgmanager.ui.components.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.ble.SignalGrade
import kr.agv.cfgmanager.ble.isStale
import kr.agv.cfgmanager.session.BoardRow
import kr.agv.cfgmanager.session.ConnectStage
import kr.agv.cfgmanager.ui.components.ActionSpec
import kr.agv.cfgmanager.ui.components.ActionStyle
import kr.agv.cfgmanager.ui.components.HelpButton
import kr.agv.cfgmanager.ui.components.HelpDialog
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.components.insetGroup
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.SignalBars
import kr.agv.cfgmanager.ui.components.SectionTitle
import kr.agv.cfgmanager.ui.components.StatePanel
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvTheme
import androidx.compose.ui.draw.alpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import kr.agv.cfgmanager.ui.components.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 세팅 탭의 "보드 고르기" 단계: 상태를 VM 에서 받아 [BoardsContent] 로 그린다. 들어오면 자동으로 찾기 시작한다.
 * 연결이 끝나면 [onConnected] 를 한 번 부른다 (세팅 탭은 연결 상태를 보고 스스로 다음 단계로 바뀐다).
 */
@Composable
fun BoardsRoute(container: AppContainer, onConnected: () -> Unit = {}) {
    val vm: BoardsViewModel = viewModel(factory = viewModelFactory {
        initializer { BoardsViewModel(container) }
    })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(vm) {
        vm.connected.collect { onConnected() }
    }
    LaunchedEffect(vm) { vm.autoScan() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.retryIfUnblocked() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { vm.rescanNow() }
    val enableLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { vm.rescanNow() }

    BoardsContent(
        ui = ui,
        onPrimary = vm::startScan,
        onStop = vm::stopScan,
        onRowClick = vm::pick,
        onSelectProfile = vm::selectProfile,
        onErrorAction = { error ->
            when (error) {
                is ScanError.Permission -> permissionLauncher.launch(error.permissions.toTypedArray())
                ScanError.BluetoothOff -> enableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                ScanError.LocationOff -> context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                ScanError.Failed -> vm.startScan()
            }
        },
        onOpenAppSettings = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        },
        onPasswordChange = vm::setPassword,
        onConnect = vm::connect,
        onCancelConnect = vm::cancelConnect,
        onSheetDismiss = vm::closeSheet,
    )
}

/** 보드 탭 화면 (상태 없음 · 테스트 가능). */
@Composable
fun BoardsContent(
    ui: BoardsUi,
    onPrimary: () -> Unit,
    onStop: () -> Unit,
    onRowClick: (BoardRow) -> Unit,
    onErrorAction: (ScanError) -> Unit,
    onOpenAppSettings: () -> Unit,
    onPasswordChange: (String) -> Unit,
    onConnect: () -> Unit,
    onCancelConnect: () -> Unit,
    onSheetDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectProfile: (String) -> Unit = {},
) {
    val scanning = ui.scanState == ScanState.Scanning
    var bootHelpOpen by remember { mutableStateOf(false) }
    if (bootHelpOpen) HelpDialog(BootHelp) { bootHelpOpen = false }
    Column(modifier = modifier.fillMaxSize().padding(horizontal = AgvSpacing.L)) {
        ProfileBar(ui, onSelectProfile)
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 스캔 중이라는 말은 상단 연결 칩("찾는 중")과 진행 막대가 이미 알린다. 여기서는 개수만 적는다.
            SectionTitle("보드 ${ui.rows.size}대", modifier = Modifier.weight(1f))
            HelpButton(BootHelp)
        }
        if (scanning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Spacer(modifier = Modifier.height(AgvSpacing.Xxs))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (ui.view) {
                BoardsView.Loading -> StatePanel(
                    title = "찾는 중 · ${ui.secondsLeft()}초",
                    loading = true,
                )
                BoardsView.Empty -> StatePanel(
                    title = if (ui.scanState == ScanState.Idle) "찾기 전" else "보드 없음",
                    primary = ActionSpec("BOOT 방법") { bootHelpOpen = true },
                )
                BoardsView.Error -> {
                    val error = ui.error
                    if (error != null) {
                        val (primary, secondary) = errorActions(error, onErrorAction, onOpenAppSettings)
                        StatePanel(
                            title = ScanErrorText.title(error),
                            isError = true,
                            primary = primary,
                            secondary = secondary,
                        )
                    }
                }
                BoardsView.Content -> Column(modifier = Modifier.fillMaxSize()) {
                    ui.error?.let { error -> ScanErrorBanner(error, onErrorAction, onOpenAppSettings) }
                    val arranged = ui.arrangedRows()
                    LazyColumn(modifier = Modifier.fillMaxWidth().insetGroup()) {
                        itemsIndexed(arranged, key = { _, row -> row.address }) { index, row ->
                            val key = row.address.uppercase()
                            BoardRowItem(
                                row = row,
                                nowMs = ui.nowMs,
                                historyAgv = ui.historyAgv[key],
                                done = key in ui.doneAddresses,
                                onClick = { onRowClick(row) },
                            )
                            if (index < arranged.lastIndex) InsetDivider()
                        }
                    }
                }
            }
        }

        ui.batchBanner?.let { banner ->
            Text(
                banner,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth().padding(vertical = AgvSpacing.S),
            )
        }

        ui.notice?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = AgvSpacing.S),
            )
        }
        // 주요 행동은 하단에 하나: 찾는 중에는 [찾기 중지], 아니면 [보드 찾기] · [다시 찾기]. 비활성 큰 버튼을 두지 않는다.
        if (scanning) {
            PrimaryActionButton(
                text = "찾기 중지",
                onClick = onStop,
                modifier = Modifier.padding(bottom = AgvSpacing.S),
                style = ActionStyle.Tinted,
            )
        } else {
            PrimaryActionButton(
                text = if (ui.scanState == ScanState.Idle) "보드 찾기" else "다시 찾기",
                onClick = onPrimary,
                modifier = Modifier.padding(bottom = AgvSpacing.S),
            )
        }
    }

    ui.sheet?.let { sheet ->
        ConnectSheetView(
            sheet = sheet,
            onPasswordChange = onPasswordChange,
            onConnect = onConnect,
            onCancel = onCancelConnect,
            onDismiss = onSheetDismiss,
        )
    }
}

/**
 * 맨 위 한 줄: 이번 작업의 현장 프로필과 다음 호기 제안. 보드를 누르기 전에 정한다
 * (연결 로그인 비밀번호와 연결 뒤 채울 값이 이 프로필에서 나오므로 순서상 첫 단계다).
 */
@Composable
private fun ProfileBar(ui: BoardsUi, onSelect: (String) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    val selected = ui.profiles.firstOrNull { it.id == ui.selectedProfileId }
    Column(modifier = Modifier.fillMaxWidth().padding(top = AgvSpacing.S)) {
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
                    Text(selected?.name ?: "선택", modifier = Modifier.weight(1f))
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(AgvSizes.IconSmall),
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    ui.profiles.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.name) },
                            onClick = {
                                menuOpen = false
                                onSelect(option.id)
                            },
                        )
                    }
                }
            }
        }
        if (selected != null) {
            ui.nextAgv?.let {
                Text(
                    "다음 ${"%02d".format(it)}호기",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // 드롭다운 버튼의 눈에 보이는 높이는 터치 영역보다 작아서, 위 간격을 띄워야 글자가 버튼에 붙지 않는다.
                    modifier = Modifier.padding(top = AgvSpacing.S, bottom = AgvSpacing.S),
                )
            }
        }
    }
}

/** 한 줄: 신호 막대 · 이름 · 설정 표식 · 이력 표식 · 완료 표식 · dBm. 5초 이상 안 보이면 흐리게. */
@Composable
fun BoardRowItem(row: BoardRow, nowMs: Long, historyAgv: Int?, done: Boolean, onClick: () -> Unit) {
    val stale = row.isStale(nowMs)
    val grade = SignalGrade.of(row.rssi)
    val setupText = when (val number = row.agvNumber) {
        null -> "호기 미확인"
        1 -> "설정 없음(01)"
        else -> "${"%02d".format(number)}호기"
    }
    val subtitle = buildString {
        append(setupText)
        historyAgv?.let { append(" · 이력 ${"%02d".format(it)}호기") }
        if (done) append(" · 완료")
        if (row.isUsb) append(" · USB 직결") else append(" · ${row.rssi} dBm · ${grade.label}")
        if (stale) append(" · 오래됨")
    }
    InsetRow(modifier = Modifier.alpha(if (stale) 0.5f else 1f), onClick = onClick) {
        SignalBars(rssi = row.rssi, dim = stale)
        Column(modifier = Modifier.weight(1f).padding(start = AgvSpacing.M)) {
            Text(
                row.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "연결",
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(AgvSizes.IconLarge),
        )
    }
}

/** 목록 위의 스캔 오류 한 줄 (USB 행은 그대로 보인다). 무엇이 막혔는지와 다음 행동만 적는다. */
@Composable
private fun ScanErrorBanner(
    error: ScanError,
    onErrorAction: (ScanError) -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    val (primary, _) = errorActions(error, onErrorAction, onOpenAppSettings)
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = AgvSpacing.S)) {
        // 블루투스가 막혀도 USB 로는 작업할 수 있으니 알람(빨강)이 아니라 경고(주의색 + 아이콘 + 글자)로 보인다.
        WarningLine(ScanErrorText.title(error))
        primary?.let { action ->
            TextButton(
                onClick = action.onClick,
                modifier = Modifier.heightIn(min = AgvSizes.TouchMin).padding(start = AgvSizes.IconMedium + AgvSpacing.S),
            ) {
                Text(action.label)
            }
        }
    }
}

private fun errorActions(
    error: ScanError,
    onErrorAction: (ScanError) -> Unit,
    onOpenAppSettings: () -> Unit,
): Pair<ActionSpec?, ActionSpec?> = when (error) {
    is ScanError.Permission -> ActionSpec("권한 허용") { onErrorAction(error) } to
        ActionSpec("설정 열기", onOpenAppSettings)
    ScanError.BluetoothOff -> ActionSpec("블루투스 켜기") { onErrorAction(error) } to null
    ScanError.LocationOff -> ActionSpec("위치 설정 열기") { onErrorAction(error) } to null
    ScanError.Failed -> ActionSpec("다시 찾기") { onErrorAction(error) } to null
}

private fun BoardsUi.secondsLeft(): Int {
    val started = scanStartedMs
    return if (started == 0L) 10 else (10 - ((nowMs - started) / 1000)).toInt().coerceIn(0, 10)
}

/** 연결 시트: 연결 → 로그인 → 읽기 3단계, 비밀번호 입력, 실패 사유. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectSheetView(
    sheet: ConnectSheet,
    onPasswordChange: (String) -> Unit,
    onConnect: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showPassword by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = AgvSpacing.L).padding(bottom = AgvSpacing.L),
            verticalArrangement = Arrangement.spacedBy(AgvSpacing.S),
        ) {
            Text(sheet.row.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            StageSteps(current = sheet.stage, failed = sheet.failure != null)

            if (sheet.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            sheet.failure?.let { failure ->
                WarningLine(ConnectFailureLabel.of(failure), alarm = true)
            }
            if (!sheet.busy && !sheet.row.isUsb) {
                OutlinedTextField(
                    value = sheet.password,
                    onValueChange = onPasswordChange,
                    label = { Text("BLE 비밀번호") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        capitalization = KeyboardCapitalization.None,
                    ),
                    trailingIcon = {
                        TextButton(
                            onClick = { showPassword = !showPassword },
                            modifier = Modifier.heightIn(min = AgvSizes.TouchMin),
                        ) {
                            Text(if (showPassword) "숨기기" else "보기")
                        }
                    },
                )
            }
            if (sheet.busy) {
                PrimaryActionButton(text = "취소", onClick = onCancel)
            } else {
                PrimaryActionButton(
                    text = if (sheet.failure != null) "다시 시도" else "연결",
                    onClick = onConnect,
                    enabled = sheet.row.isUsb || sheet.password.isNotEmpty(),
                )
            }
        }
    }
}

@Composable
private fun StageSteps(current: ConnectStage?, failed: Boolean) {
    val steps = listOf("연결" to ConnectStage.Connect, "로그인" to ConnectStage.Login, "읽기" to ConnectStage.Read)
    val currentIndex = steps.indexOfFirst { it.second == current }
    Row(horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S), modifier = Modifier.fillMaxWidth()) {
        steps.forEachIndexed { index, (label, _) ->
            val done = currentIndex > index
            val active = currentIndex == index
            val color = when {
                failed && active -> AgvTheme.status.alarm
                done -> AgvTheme.status.ok
                active -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                modifier = Modifier.weight(1f).heightIn(min = AgvSizes.TouchMin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (done) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = color, modifier = Modifier.size(AgvSizes.IconMedium))
                    Spacer(modifier = Modifier.width(AgvSpacing.S))
                }
                Text("${index + 1} $label", style = MaterialTheme.typography.titleSmall, color = color)
            }
        }
    }
}
