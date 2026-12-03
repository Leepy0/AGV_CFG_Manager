package kr.agv.cfgmanager.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import kr.agv.cfgmanager.ui.components.ActionSpec
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.insetGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.data.WifiEntry
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.OutlinedButton
import kr.agv.cfgmanager.ui.components.StatePanel
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.theme.AgvMonoText
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing

/** SSID 라이브러리 화면 상태: 보기 중인 비밀번호 (메모리에만 둔다). */
class LibraryViewModel(private val container: AppContainer) : ViewModel() {

    private val networks = container.networks
    val entries: StateFlow<List<WifiEntry>> = networks.entries

    private val revealedFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    val revealed: StateFlow<Map<String, String>> = revealedFlow.asStateFlow()

    /** 비밀번호 보기 토글. 보일 때만 복호화한다. */
    fun toggleReveal(ssid: String) {
        if (revealedFlow.value.containsKey(ssid)) {
            revealedFlow.update { it - ssid }
            return
        }
        viewModelScope.launch {
            val password = withContext(Dispatchers.IO) { networks.password(ssid) }
            if (password != null) {
                revealedFlow.update { it + (ssid to (if (password.isEmpty()) "오픈 AP · 비밀번호 없음" else password)) }
            }
        }
    }

    fun delete(ssid: String) {
        revealedFlow.update { it - ssid }
        viewModelScope.launch { networks.delete(ssid) }
    }
}

/** SSID 라이브러리 (F-W3): 목록 · 마지막 사용 · 사용 횟수 · 비밀번호 보기 · 삭제. */
@Composable
fun LibraryRoute(container: AppContainer, onOpenWork: () -> Unit) {
    val vm: LibraryViewModel = viewModel(factory = viewModelFactory {
        initializer { LibraryViewModel(container) }
    })
    val entries by vm.entries.collectAsStateWithLifecycle()
    val revealed by vm.revealed.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<String?>(null) }

    if (entries.isEmpty()) {
        StatePanel(title = "저장된 SSID 없음", primary = ActionSpec("세팅으로", onOpenWork))
        return
    }
    LazyColumn(modifier = Modifier.fillMaxWidth().padding(horizontal = AgvSpacing.L).padding(top = AgvSpacing.S).insetGroup()) {
        itemsIndexed(entries, key = { _, e -> e.ssid }) { index, entry ->
            InsetRow {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
                    Text(entry.ssid, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "마지막 사용 ${entry.lastUsedAt?.take(10) ?: "—"} · ${entry.useCount}회",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if (!entry.hasPassword && !entry.open) WarningLine("비밀번호 없음")
                    revealed[entry.ssid]?.let { text -> Text(text, style = AgvMonoText) }
                    // 같은 줄 버튼은 폭 · 높이가 같다. 삭제는 위험색으로 구분한다.
                    Row(
                        modifier = Modifier.padding(top = AgvSpacing.S),
                        horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S),
                    ) {
                        if (entry.hasPassword) OutlinedButton(
                            onClick = { vm.toggleReveal(entry.ssid) },
                            modifier = Modifier.weight(1f).heightIn(min = AgvSizes.TouchMin),
                        ) { Text(if (revealed.containsKey(entry.ssid)) "숨기기" else "비밀번호 보기") }
                        OutlinedButton(
                            onClick = { confirm = entry.ssid },
                            danger = true,
                            modifier = Modifier.weight(1f).heightIn(min = AgvSizes.TouchMin),
                        ) { Text("삭제") }
                    }
                }
            }
            if (index < entries.lastIndex) InsetDivider()
        }
    }

    confirm?.let { ssid ->
        ConfirmDialog(
            title = "\"$ssid\" 삭제",
            text = "저장된 비밀번호 함께 삭제\n되돌릴 수 없음",
            confirmLabel = "SSID 삭제",
            danger = true,
            cancelFocused = true,
            onConfirm = {
                vm.delete(ssid)
                confirm = null
            },
            onDismiss = { confirm = null },
        )
    }
}
