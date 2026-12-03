package kr.agv.cfgmanager.ui.profiles

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.produceState
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kr.agv.cfgmanager.ui.theme.AgvQrColors
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.HorizontalDivider
import kr.agv.cfgmanager.ui.components.insetGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import kr.agv.cfgmanager.ui.components.OutlinedButton
import kr.agv.cfgmanager.ui.components.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.core.profiles.IpRule
import kr.agv.cfgmanager.core.profiles.Profile
import kr.agv.cfgmanager.core.profiles.ProfileField
import kr.agv.cfgmanager.core.profiles.ProfileIssue
import kr.agv.cfgmanager.share.ShareFiles
import kr.agv.cfgmanager.ui.components.BottomActionArea
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.IconLine
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.ActionSpec
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.SectionTitle
import kr.agv.cfgmanager.ui.components.SegmentedControl
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.components.StatePanel
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme
import java.time.LocalDate

/** 프로필 목록 (5.6): 목록 · 새로 만들기 · 가져오기 · 내보내기. [onOpenProfile] 의 null 은 새 프로필. */
@Composable
fun ProfileListRoute(container: AppContainer, onOpenProfile: (String?) -> Unit) {
    val vm: ProfilesViewModel = viewModel(factory = viewModelFactory {
        initializer { ProfilesViewModel(container) }
    })
    val doc by vm.document.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val notice by container.profiles.notice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportOpen by remember { mutableStateOf(false) }
    var includePasswords by remember { mutableStateOf(false) }
    var includeLibrary by remember { mutableStateOf(true) }
    var warnPasswords by remember { mutableStateOf(false) }
    var exportText by remember { mutableStateOf<String?>(null) }

    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = exportText
        exportText = null
        if (uri != null && text != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    }.isSuccess
                }
                if (!ok) vm.reportWriteFailure()
            }
        }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
                }
                if (text == null) {
                    vm.stageImportFailed()
                } else {
                    vm.stageImport(text) { outcome -> outcome.needsPassword?.let { onOpenProfile(it) } }
                }
            }
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { text ->
            vm.stageImport(text) { outcome -> outcome.needsPassword?.let { onOpenProfile(it) } }
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scanLauncher.launch(
                ScanOptions()
                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setPrompt("프로필 QR 가운데 맞추기")
                    .setBeepEnabled(false)
                    .setOrientationLocked(true),
            )
        } else {
            vm.reportCameraDenied()
        }
    }

    var importMenu by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.weight(1f).padding(horizontal = AgvSpacing.L).padding(top = AgvSpacing.S),
        verticalArrangement = Arrangement.spacedBy(AgvSpacing.M),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
            Box(modifier = Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { importMenu = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
                ) { Text("가져오기") }
                DropdownMenu(expanded = importMenu, onDismissRequest = { importMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("파일에서") },
                        onClick = {
                            importMenu = false
                            openLauncher.launch(arrayOf("application/json", "*/*"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("QR 로") },
                        onClick = {
                            importMenu = false
                            cameraLauncher.launch(Manifest.permission.CAMERA)
                        },
                    )
                }
            }
            OutlinedButton(onClick = { exportOpen = true }, modifier = Modifier.weight(1f).heightIn(min = AgvSizes.TouchMin)) {
                Text("내보내기")
            }
        }
        notice?.let { NoticeLine(it, isError = false) }
        message?.let { NoticeLine(it, isError = true) }

        // 목록 영역이 남은 높이를 차지해 [새 프로필] 이 항상 하단에 고정된다.
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val profiles = doc?.profiles
            when {
                profiles == null -> StatePanel(title = "불러오는 중", loading = true)
                profiles.isEmpty() -> StatePanel(title = "프로필 없음")
                else -> LazyColumn(modifier = Modifier.fillMaxWidth().insetGroup()) {
                    itemsIndexed(profiles, key = { _, p -> p.id }) { index, profile ->
                        ProfileRow(profile, active = profile.id == doc?.lastProfileId) { onOpenProfile(profile.id) }
                        if (index < profiles.lastIndex) InsetDivider()
                    }
                }
            }
        }
    }
        BottomActionArea {
            PrimaryActionButton(text = "새 프로필", onClick = { onOpenProfile(null) })
        }
    }

    if (exportOpen) {
        ExportDialog(
            includePasswords = includePasswords,
            includeLibrary = includeLibrary,
            onIncludeLibrary = { includeLibrary = it },
            onIncludePasswords = { wanted -> if (wanted) warnPasswords = true else includePasswords = false },
            onSaveFile = {
                exportOpen = false
                vm.buildExport(includePasswords, includeLibrary) { text ->
                    exportText = text
                    createLauncher.launch("agvcfg-${LocalDate.now()}.agvcfg.json")
                }
            },
            onShare = {
                exportOpen = false
                vm.buildExport(includePasswords, includeLibrary) { text ->
                    scope.launch {
                        val uri = withContext(Dispatchers.IO) { ShareFiles.writeText(context, "agvcfg-${LocalDate.now()}.agvcfg.json", text) }
                        context.startActivity(Intent.createChooser(ShareFiles.sendIntent(uri, "application/json"), "프로필 공유"))
                    }
                }
            },
            onDismiss = { exportOpen = false },
        )
    }
    if (warnPasswords) {
        ConfirmDialog(
            title = "비밀번호 포함",
            text = "Wi-Fi · BLE 비밀번호 평문 저장\n파일 보관 주의\n공유 후 파일 삭제",
            confirmLabel = "포함",
            danger = true,
            onConfirm = {
                includePasswords = true
                warnPasswords = false
            },
            onDismiss = { warnPasswords = false },
        )
    }
    pending?.let { p ->
        ConflictDialog(
            names = p.conflicts.joinToString(),
            onOverwrite = { vm.confirmImport(overwrite = true) { outcome -> outcome.needsPassword?.let { onOpenProfile(it) } } },
            onSkip = { vm.skipConflicts { outcome -> outcome.needsPassword?.let { onOpenProfile(it) } } },
            onCancel = vm::cancelImport,
        )
    }
}

/** 같은 이름 가져오기: 바깥 누르기 · 뒤로 가기는 취소(아무 일도 안 함), 기본 초점은 [취소]. */
@Composable
private fun ConflictDialog(names: String, onOverwrite: () -> Unit, onSkip: () -> Unit, onCancel: () -> Unit) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { cancelFocus.requestFocus() }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("같은 이름 프로필", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
        text = {
            Text(
                "$names\n덮어쓰기: 가져온 값으로 교체\n건너뛰기: 기존 값 유지",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Row {
                TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) { Text("건너뛰기") }
                TextButton(onClick = onOverwrite, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) {
                    Text("덮어쓰기", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = AgvSizes.TouchMin).focusRequester(cancelFocus)) { Text("취소") }
        },
    )
}

@Composable
private fun ProfileRow(profile: Profile, active: Boolean, onClick: () -> Unit) {
    InsetRow(onClick = onClick) {
        Column(modifier = Modifier.weight(1f)) {
            Text(profile.name, style = MaterialTheme.typography.titleMedium)
            Text(
                ruleSummary(profile),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                buildString {
                    append(profile.lastUsedAt?.let { "마지막 사용 ${it.take(10)}" } ?: "사용 기록 없음")
                    if (profile.blePassword.isEmpty()) append(" · BLE 비밀번호 없음")
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (profile.blePassword.isEmpty()) AgvTheme.status.warn else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (active) {
            // 아이콘만 두면 뜻을 알 수 없다. 글자로 적는다.
            Text("현재 선택", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun ruleSummary(profile: Profile): String = when (val rule = profile.ipRule) {
    is IpRule.Offset -> "IP 규칙: ${rule.baseNetwork} 기준 +${rule.offset}"
    IpRule.Dhcp -> "IP: DHCP"
    IpRule.Manual -> "IP: 직접 입력"
}

@Composable
private fun ExportDialog(
    includePasswords: Boolean,
    includeLibrary: Boolean,
    onIncludeLibrary: (Boolean) -> Unit,
    onIncludePasswords: (Boolean) -> Unit,
    onSaveFile: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("프로필 내보내기", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
                CheckRow("SSID 라이브러리 포함", includeLibrary) { onIncludeLibrary(!includeLibrary) }
                CheckRow("비밀번호 포함 (평문)", includePasswords) { onIncludePasswords(!includePasswords) }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onShare, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) { Text("공유") }
                TextButton(onClick = onSaveFile, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) { Text("파일로 저장") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) { Text("취소") }
        },
    )
}

/** 프로필 편집 (5.6). [profileId] 가 null 이면 새 프로필. */
@Composable
fun ProfileEditRoute(container: AppContainer, profileId: String?, onBack: () -> Unit, onOpenProfile: (String) -> Unit) {
    val vm: ProfileEditViewModel = viewModel(
        key = "profile-edit-${profileId ?: "new"}",
        factory = viewModelFactory { initializer { ProfileEditViewModel(container, profileId) } },
    )
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                ProfileEditEvent.Done -> onBack()
                is ProfileEditEvent.Opened -> onOpenProfile(event.id)
            }
        }
    }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.importPhoneWifi(context, withSsid = granted)
    }
    var showBlePassword by remember { mutableStateOf(false) }
    var qrOpen by remember { mutableStateOf(false) }
    val form = ui.form
    if (!ui.loaded) {
        StatePanel(title = "불러오는 중", loading = true)
        return
    }
    if (form == null) {
        StatePanel(title = "프로필 없음", isError = true, primary = ActionSpec("목록") { onBack() })
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AgvSpacing.L),
            verticalArrangement = Arrangement.spacedBy(AgvSpacing.M),
        ) {
            ui.notice?.let { NoticeLine(it, isError = false) }
            OutlinedButton(
                onClick = {
                    val granted = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (granted) vm.importPhoneWifi(context, withSsid = true) else locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
            ) { Text("현재 Wi-Fi 에서 가져오기") }

            SectionTitle("프로필")
            FormField("이름", form.name, { v -> vm.update { it.copy(name = v) } }, issues = ui.issues, field = ProfileField.Name)
            FormField("메모", form.notes, { v -> vm.update { it.copy(notes = v) } }, issues = ui.issues, field = null, singleLine = false)

            SectionTitle("Wi-Fi")
            FormField(
                "SSID", form.ssid, { v -> vm.update { it.copy(ssid = v) } }, issues = ui.issues, field = ProfileField.Ssid,
                trailing = if (ui.libraryPassword) "비밀번호 저장됨" else "비밀번호 없음", trailingWarn = !ui.libraryPassword,
            )

            SectionTitle("IP 규칙")
            RuleSection(form, ui.issues, onMode = { m -> vm.update { it.copy(ruleMode = m) } }, onUpdate = vm::update)

            SectionTitle("네트워크")
            FormField("마스크", form.mask, { v -> vm.update { it.copy(mask = v) } }, issues = ui.issues, field = ProfileField.Mask, keyboard = KeyboardType.Decimal)
            FormField("게이트웨이", form.gw, { v -> vm.update { it.copy(gw = v) } }, issues = ui.issues, field = ProfileField.Gw, keyboard = KeyboardType.Decimal)
            FormField("DNS", form.dns, { v -> vm.update { it.copy(dns = v) } }, issues = ui.issues, field = ProfileField.Dns, keyboard = KeyboardType.Ascii, placeholder = "auto")
            FormField("보조 DNS", form.dns2, { v -> vm.update { it.copy(dns2 = v) } }, issues = ui.issues, field = ProfileField.Dns2, keyboard = KeyboardType.Ascii, placeholder = "auto")

            SectionTitle("서버")
            FormField("서버 IP", form.server, { v -> vm.update { it.copy(server = v) } }, issues = ui.issues, field = ProfileField.Server, keyboard = KeyboardType.Decimal)
            FormField("서버 포트", form.serverPort, { v -> vm.update { it.copy(serverPort = v) } }, issues = ui.issues, field = ProfileField.ServerPort, keyboard = KeyboardType.Number)
            FormField("수신 포트", form.localPort, { v -> vm.update { it.copy(localPort = v) } }, issues = ui.issues, field = ProfileField.LocalPort, keyboard = KeyboardType.Number)

            SectionTitle("고급")
            FormField("RFID 송신 IP", form.rfidDst, { v -> vm.update { it.copy(rfidDst = v) } }, issues = ui.issues, field = ProfileField.RfidDst, keyboard = KeyboardType.Ascii, placeholder = "off")
            FormField("RFID 포트", form.rfidPort, { v -> vm.update { it.copy(rfidPort = v) } }, issues = ui.issues, field = ProfileField.RfidPort, keyboard = KeyboardType.Number)
            FormField("메인보드 보드레이트", form.mainBaud, { v -> vm.update { it.copy(mainBaud = v) } }, issues = ui.issues, field = ProfileField.MainBaud, keyboard = KeyboardType.Number)
            FormField("RFID 보드레이트", form.rfidBaud, { v -> vm.update { it.copy(rfidBaud = v) } }, issues = ui.issues, field = ProfileField.RfidBaud, keyboard = KeyboardType.Number)
            FormField("heartbeat", form.hbMs, { v -> vm.update { it.copy(hbMs = v) } }, issues = ui.issues, field = ProfileField.HbMs, keyboard = KeyboardType.Number, trailing = "ms")

            SectionTitle("보드 연결")
            OutlinedTextField(
                value = form.blePassword,
                onValueChange = { v -> vm.update { it.copy(blePassword = v) } },
                singleLine = true,
                label = { Text("BLE 비밀번호") },
                visualTransformation = if (showBlePassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = { showBlePassword = !showBlePassword }, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) {
                        Text(if (showBlePassword) "숨기기" else "보기")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            ui.issues.filter { it.field == ProfileField.BlePassword }.forEach { IssueLine(it) }
            if (!ui.isNew) {
                // 삭제는 되돌릴 수 없으므로 다른 버튼과 떨어진 폼 맨 끝에 두고 위험색으로 구분한다.
                Spacer(modifier = Modifier.size(AgvSpacing.Xxl))
                OutlinedButton(
                    onClick = { vm.askDelete(true) },
                    danger = true,
                    modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
                ) { Text("프로필 삭제") }
            }
            Spacer(modifier = Modifier.size(AgvSpacing.Xl))
        }

        BottomActionArea {
            if (!ui.isNew) {
                Row(horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
                    OutlinedButton(onClick = { vm.duplicate() }, modifier = Modifier.weight(1f).heightIn(min = AgvSizes.TouchMin)) {
                        Text("복제")
                    }
                    OutlinedButton(onClick = { qrOpen = true }, modifier = Modifier.weight(1f).heightIn(min = AgvSizes.TouchMin)) {
                        Text("QR 보기")
                    }
                }
            }
            PrimaryActionButton(text = "저장", onClick = { vm.save() })
        }
    }

    if (qrOpen) {
        ProfileQrDialog(vm = vm, onClose = { qrOpen = false })
    }

    if (ui.confirmDelete) {
        ConfirmDialog(
            title = "\"${form.name}\" 삭제",
            text = "되돌릴 수 없음\nSSID 라이브러리 비밀번호는 유지",
            confirmLabel = "프로필 삭제",
            danger = true,
            cancelFocused = true,
            onConfirm = { vm.delete() },
            onDismiss = { vm.askDelete(false) },
        )
    }
}

/** IP 규칙 모드 3개와 기준 네트워크 · 오프셋 · 예시 계산 (F-P3). */
@Composable
private fun RuleSection(
    form: ProfileForm,
    issues: List<ProfileIssue>,
    onMode: (RuleMode) -> Unit,
    onUpdate: ((ProfileForm) -> ProfileForm) -> Unit,
) {
    val modes = listOf(RuleMode.Offset, RuleMode.Dhcp, RuleMode.Manual)
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
        SegmentedControl(
            options = listOf("규칙", "DHCP", "직접"),
            selectedIndex = modes.indexOf(form.ruleMode),
            onSelect = { onMode(modes[it]) },
        )
        if (form.ruleMode == RuleMode.Offset) {
            FormField("기준 네트워크", form.baseNetwork, { v -> onUpdate { it.copy(baseNetwork = v) } }, issues = issues, field = ProfileField.IpRule, keyboard = KeyboardType.Decimal)
            FormField("오프셋", form.offset, { v -> onUpdate { it.copy(offset = v) } }, issues = emptyList(), field = null, keyboard = KeyboardType.Number)
            val example = form.exampleIp(7)
            Text(
                if (example != null) "예: 07호기 → $example" else "예: 07호기 → 범위 밖",
                style = MaterialTheme.typography.titleSmall,
            )
        }
        issues.filter { it.field == ProfileField.IpRule && form.ruleMode != RuleMode.Offset }.forEach { IssueLine(it) }
    }
}

/** 입력 한 칸: 이름 · 입력 · 해당 항목의 검사 문구. 항목이 null 이면 검사 문구를 붙이지 않는다. [trailing] 은 입력칸 끝 단어(단위 · 상태). */
@Composable
private fun FormField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    issues: List<ProfileIssue>,
    field: ProfileField?,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    placeholder: String? = null,
    trailing: String? = null,
    trailingWarn: Boolean = false,
) {
    val own = if (field == null) emptyList() else issues.filter { it.field == field }
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            trailingIcon = trailing?.let {
                {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (trailingWarn) AgvTheme.status.warn else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = AgvSpacing.M),
                    )
                }
            },
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 3,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            isError = own.any { it.isError },
            modifier = Modifier.fillMaxWidth(),
        )
        own.forEach { IssueLine(it) }
    }
}

@Composable
private fun IssueLine(issue: ProfileIssue) {
    IconLine(
        icon = if (issue.isError) Icons.Filled.Warning else Icons.Filled.Info,
        tint = if (issue.isError) AgvTheme.status.alarm else MaterialTheme.colorScheme.onSurfaceVariant,
        text = issue.text,
    )
}

@Composable
private fun NoticeLine(text: String, isError: Boolean) {
    if (isError) {
        WarningLine(text, alarm = true)
    } else {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.heightIn(min = AgvSizes.TouchMin).clickable(role = Role.Checkbox, onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(modifier = Modifier.width(AgvSpacing.S))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private const val QR_PX = 720

private sealed interface QrState {
    data object Loading : QrState
    data class Ready(val bitmap: Bitmap) : QrState
    data class Failed(val message: String) : QrState
}

/**
 * 저장된 프로필을 QR 로 보인다 (F-P5). 비밀번호는 기본으로 뺀다. 넣으려면 경고를 확인한다.
 * 흰 바탕은 스캔을 위해 고정한다 (다크 테마에서도 같다).
 */
@Composable
private fun ProfileQrDialog(vm: ProfileEditViewModel, onClose: () -> Unit) {
    var includePasswords by remember { mutableStateOf(false) }
    var warnPasswords by remember { mutableStateOf(false) }
    val state by produceState<QrState>(QrState.Loading, includePasswords) {
        value = QrState.Loading
        val text = vm.qrText(includePasswords)
        value = if (text.isSuccess) {
            val bitmap = withContext(Dispatchers.Default) { profileQrBitmap(text.getOrThrow(), QR_PX) }
            QrState.Ready(bitmap)
        } else {
            QrState.Failed(text.exceptionOrNull()?.message ?: "QR 생성 실패")
        }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text("프로필 QR", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AgvSpacing.S),
            ) {
                when (val current = state) {
                    QrState.Loading -> Text("만드는 중", style = MaterialTheme.typography.bodyMedium)
                    is QrState.Ready -> Surface(color = AgvQrColors.Background) {
                        Image(
                            bitmap = current.bitmap.asImageBitmap(),
                            contentDescription = "프로필 QR 코드",
                            modifier = Modifier.size(AgvSizes.QrSize).padding(AgvSpacing.S),
                        )
                    }
                    is QrState.Failed -> Text(current.message, style = MaterialTheme.typography.bodyMedium, color = AgvTheme.status.alarm)
                }
                CheckRow("비밀번호 포함 (평문)", includePasswords) {
                    if (includePasswords) includePasswords = false else warnPasswords = true
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) { Text("닫기") }
        },
    )
    if (warnPasswords) {
        ConfirmDialog(
            title = "QR 비밀번호 포함",
            text = "BLE 비밀번호 평문 포함\n촬영할 휴대폰에만 노출",
            confirmLabel = "포함",
            danger = true,
            onConfirm = {
                includePasswords = true
                warnPasswords = false
            },
            onDismiss = { warnPasswords = false },
        )
    }
}
