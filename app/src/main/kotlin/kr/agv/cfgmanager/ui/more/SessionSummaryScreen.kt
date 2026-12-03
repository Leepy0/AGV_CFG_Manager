package kr.agv.cfgmanager.ui.more

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.SectionTitle
import kr.agv.cfgmanager.ui.components.insetGroup
import kr.agv.cfgmanager.ui.components.ActionSpec
import kr.agv.cfgmanager.ui.components.StatusBadge
import kr.agv.cfgmanager.ui.theme.AgvTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.core.workflows.BatchDone
import kr.agv.cfgmanager.core.workflows.SessionSummary
import kr.agv.cfgmanager.share.ShareFiles
import kr.agv.cfgmanager.ui.components.BottomActionArea
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.StatePanel
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import java.time.LocalDate

/**
 * 연속 세팅 요약 (F-B3). 연속 모드를 새로 켜면 목록이 비워진다.
 * 공유하면 평문 표 (호기 · 장치 이름 · 결과) 가 나간다. 비밀번호와 주소는 없다.
 */
@Composable
fun SessionSummaryScreen(
    container: AppContainer,
    onMessage: (String) -> Unit,
    onOpenWork: () -> Unit = {},
) {
    val batch by container.batch.ui.collectAsStateWithLifecycle()
    val done: List<BatchDone> = batch.state.done
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (done.isEmpty()) {
        StatePanel(
            title = "설정한 호기 없음",
            primary = ActionSpec("세팅 탭", onOpenWork),
        )
        return
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = AgvSpacing.L),
        verticalArrangement = Arrangement.spacedBy(AgvSpacing.S),
    ) {
        SectionTitle("설정한 호기 ${done.size}대")
        LazyColumn(modifier = Modifier.weight(1f, fill = false).fillMaxWidth().insetGroup()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AgvSpacing.L, vertical = AgvSpacing.S),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val head = MaterialTheme.typography.bodySmall
                    val tint = MaterialTheme.colorScheme.onSurfaceVariant
                    Text("호기", style = head, color = tint, modifier = Modifier.weight(0.2f))
                    Text("장치 이름", style = head, color = tint, modifier = Modifier.weight(0.35f))
                    Text("결과", style = head, color = tint, modifier = Modifier.weight(0.45f))
                }
            }
            items(done) { entry ->
                InsetDivider()
                InsetRow {
                    Text("%02d".format(entry.agv), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(0.2f))
                    Text(entry.deviceName ?: "-", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(0.35f))
                    Box(modifier = Modifier.weight(0.45f)) {
                        StatusBadge(
                            if (entry.result == "ok") "성공" else "확인 필요",
                            color = if (entry.result == "ok") AgvTheme.status.ok else AgvTheme.status.warn,
                        )
                    }
                }
            }
        }
        PrimaryActionButton(
            text = "요약 공유",
            onClick = {
                val text = SessionSummary.toText(done, LocalDate.now().toString())
                scope.launch { shareSummary(context, text, onMessage) }
            },
        )
    }
}

private suspend fun shareSummary(context: Context, text: String, onMessage: (String) -> Unit) {
    val name = "agv-session-${LocalDate.now()}.txt"
    val uri = runCatching {
        withContext(Dispatchers.IO) { ShareFiles.writeText(context, name, text) }
    }.getOrNull()
    if (uri == null) {
        onMessage("요약 파일 생성 실패 · 저장 공간 확인")
    } else {
        context.startActivity(ShareFiles.chooser(uri, "text/plain", "연속 세팅 요약 공유"))
    }
}
