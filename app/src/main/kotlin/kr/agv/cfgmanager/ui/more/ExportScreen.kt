package kr.agv.cfgmanager.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.share.ShareFiles
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.HelpSpec
import kr.agv.cfgmanager.ui.components.BottomActionArea
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.InsetSection
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.Switch
import kr.agv.cfgmanager.ui.profiles.ProfilesViewModel
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import java.time.LocalDate

private val EXPORT_HELP = HelpSpec(
    title = "내보내기",
    lines = listOf(
        "비밀번호 미포함: 현장에서 BLE 비밀번호 재입력 가능",
        "QR 전달: 프로필 편집 [QR 보기]",
    ),
)

/** 내보내기 (F-G4): 프로필 · SSID 라이브러리를 파일 하나로 공유한다. */
@Composable
fun ExportScreen(container: AppContainer, onMessage: (String) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm: ProfilesViewModel = viewModel(factory = viewModelFactory {
        initializer { ProfilesViewModel(container) }
    })
    var includeLibrary by remember { mutableStateOf(true) }
    var includePasswords by remember { mutableStateOf(false) }
    var warnPasswords by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AgvSpacing.L),
        verticalArrangement = Arrangement.spacedBy(AgvSpacing.L),
    ) {
        InsetSection(title = "포함 항목", help = EXPORT_HELP) {
            InsetRow(modifier = Modifier.clickable(role = Role.Switch) { includeLibrary = !includeLibrary }) {
                Text("SSID 라이브러리", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = includeLibrary, onCheckedChange = null)
            }
            InsetDivider()
            InsetRow(
                modifier = Modifier.clickable(role = Role.Switch) {
                    if (includePasswords) includePasswords = false else warnPasswords = true
                },
            ) {
                Text("비밀번호 (평문)", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = includePasswords, onCheckedChange = null)
            }
        }
    }
    BottomActionArea {
        PrimaryActionButton(
            text = "내보내기 파일 공유",
            onClick = {
                vm.buildExport(includePasswords, includeLibrary) { text ->
                    scope.launch {
                        val uri = runCatching {
                            withContext(Dispatchers.IO) {
                                ShareFiles.writeText(context, "agvcfg-${LocalDate.now()}.agvcfg.json", text)
                            }
                        }.getOrNull()
                        if (uri == null) {
                            onMessage("파일 생성 실패 · 저장 공간 확인")
                        } else {
                            context.startActivity(ShareFiles.chooser(uri, "application/json", "내보내기 파일 공유"))
                        }
                    }
                }
            },
        )
    }
    }

    if (warnPasswords) {
        ConfirmDialog(
            title = "비밀번호 포함",
            text = "대상: Wi-Fi · BLE 비밀번호\n형식: 평문\n공유 뒤 파일 삭제",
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
