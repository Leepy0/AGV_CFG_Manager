package kr.agv.cfgmanager.ui.history

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.ExperimentalMaterial3Api
import kr.agv.cfgmanager.ui.components.SegmentedControl
import kr.agv.cfgmanager.ui.components.StatusBadge
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.insetGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import kr.agv.cfgmanager.ui.components.OutlinedButton
import kr.agv.cfgmanager.ui.components.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.core.history.HistoryEntry
import kr.agv.cfgmanager.core.history.HistoryView
import kr.agv.cfgmanager.share.ShareFiles
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.InsetListItem
import kr.agv.cfgmanager.ui.components.SectionTitle
import kr.agv.cfgmanager.ui.components.SmallTextAction
import kr.agv.cfgmanager.ui.components.StatePanel
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.LocalDate

/**
 * 이력 탭 (5.5, F-H2 · H3). 목록 · 검색 · 기간 필터 · 상세 시트 · CSV 공유.
 * [onFilled] 는 폼 채우기 뒤 설정 탭으로 간다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryRoute(container: AppContainer, onFilled: () -> Unit) {
    val vm: HistoryViewModel = viewModel(factory = viewModelFactory {
        initializer { HistoryViewModel(container) }
    })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val visible = ui.visible

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = AgvSpacing.L)) {
        Spacer(modifier = Modifier.size(AgvSpacing.S))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("이력 ${visible.size}건", modifier = Modifier.weight(1f))
            SmallTextAction(
                text = "CSV 공유",
                enabled = visible.isNotEmpty(),
                onClick = {
                    scope.launch {
                        val name = "agv-history-${LocalDate.now()}.csv"
                        val csv = vm.csvOfVisible()
                        val uri = withContext(Dispatchers.IO) { ShareFiles.writeText(context, name, csv) }
                        context.startActivity(Intent.createChooser(ShareFiles.sendIntent(uri, "text/csv"), "이력 공유"))
                    }
                },
            )
        }
        OutlinedTextField(
            value = ui.query,
            onValueChange = vm::setQuery,
            singleLine = true,
            label = { Text("검색") },
            modifier = Modifier.fillMaxWidth(),
        )
        SegmentedControl(
            options = HistoryPeriod.entries.map { it.label },
            selectedIndex = HistoryPeriod.entries.indexOf(ui.period),
            onSelect = { vm.setPeriod(HistoryPeriod.entries[it]) },
            modifier = Modifier.padding(vertical = AgvSpacing.S),
        )

        when {
            !ui.loaded -> StatePanel(title = "읽는 중", loading = true)
            ui.failed -> StatePanel(
                title = "읽기 실패",
                isError = true,
                primary = kr.agv.cfgmanager.ui.components.ActionSpec("다시 시도") { vm.reload() },
            )
            ui.all.isEmpty() -> StatePanel(title = "기록 없음")
            visible.isEmpty() -> StatePanel(
                title = "결과 없음",
                primary = kr.agv.cfgmanager.ui.components.ActionSpec("검색 지우기") {
                    vm.setQuery("")
                    vm.setPeriod(HistoryPeriod.All)
                },
            )
            else -> LazyColumn(modifier = Modifier.fillMaxWidth().insetGroup()) {
                itemsIndexed(visible) { index, entry ->
                    HistoryRow(entry) { vm.select(entry) }
                    if (index < visible.lastIndex) InsetDivider()
                }
            }
        }
    }

    ui.selected?.let { entry ->
        ModalBottomSheet(onDismissRequest = { vm.select(null) }) {
            HistoryDetail(
                entry = entry,
                onFill = {
                    vm.fillForm(entry)
                    vm.select(null)
                    onFilled()
                },
                onCopyLabel = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("AGV 라벨", labelText(entry)))
                },
            )
        }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, onClick: () -> Unit) {
    val success = HistoryView.isSuccess(entry.result)
    InsetListItem(
        title = "${formatAt(entry.at)} · ${entry.profileName ?: "프로필 없음"} · ${agvText(entry.agv)}",
        subtitle = listOfNotNull(entry.deviceName, entry.ip).joinToString(" · ").ifEmpty { "장치 정보 없음" },
        trailing = {
            StatusBadge(
                HistoryView.resultLabel(entry.result),
                color = if (success) AgvTheme.status.ok else AgvTheme.status.alarm,
            )
        },
        onClick = onClick,
    )
}

@Composable
private fun HistoryDetail(entry: HistoryEntry, onFill: () -> Unit, onCopyLabel: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = AgvSpacing.L).padding(bottom = AgvSpacing.L),
        verticalArrangement = Arrangement.spacedBy(AgvSpacing.S),
    ) {
        Text("${agvText(entry.agv)} · ${HistoryView.resultLabel(entry.result)}", style = MaterialTheme.typography.titleMedium)
        DetailRow("시각", formatAt(entry.at))
        DetailRow("프로필", entry.profileName ?: "—")
        DetailRow("장치 이름", entry.deviceName ?: "—")
        DetailRow("IP", entry.ip ?: "—")
        DetailRow("SSID", entry.ssid ?: "—")
        DetailRow("MAC", entry.mac ?: "—")
        DetailRow("BLE 주소", entry.bleAddress ?: "—")
        DetailRow("펌웨어", entry.fw ?: "—")
        DetailRow("연결", if (entry.channel == "fake") "모의 브리지" else "BLE")
        DetailRow("작업", if (entry.action == "apply") "적용" else entry.action)
        DetailRow("RSSI", entry.rssi?.let { "$it dBm" } ?: "—")
        if (entry.note.isNotBlank()) DetailRow("메모", entry.note)
        PrimaryActionButton(text = "이 값으로 폼 채우기", onClick = onFill)
        OutlinedButton(onClick = onCopyLabel, modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin)) {
            Text("라벨 텍스트 복사")
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(AgvSizes.LabelColumn).alignByBaseline())
        Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.alignByBaseline())
    }
}

private fun agvText(agv: Int?): String = agv?.let { "%02d호기".format(it) } ?: "호기 없음"

private fun labelText(entry: HistoryEntry): String =
    listOfNotNull(
        entry.agv?.let { "AGV-%02d".format(it) },
        entry.deviceName,
        entry.ip,
        entry.mac,
    ).joinToString(" · ")

private val listTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/** UTC 기록 시각을 휴대폰 시간대로. 형식이 틀리면 원문을 그대로 쓴다. */
private fun formatAt(at: String): String = runCatching {
    listTimeFormat.withZone(ZoneId.systemDefault()).format(Instant.parse(at))
}.getOrDefault(at)
