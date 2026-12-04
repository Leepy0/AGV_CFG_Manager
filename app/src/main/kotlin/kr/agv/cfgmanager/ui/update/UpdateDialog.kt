package kr.agv.cfgmanager.ui.update

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.BuildConfig
import kr.agv.cfgmanager.core.update.UpdateState
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.update.UpdateInstaller

/**
 * 자동 확인이 새 버전을 찾았을 때의 팝업. 새 버전 → 받는 중 → (설치 허용 필요) → 설치 화면, 실패는 [닫기] [다시].
 * 상태는 정보 화면과 같은 [AppContainer.updates] 를 보고, 받기는 [AppContainer.updateActions] 한 곳에서만 돈다.
 */
@Composable
fun UpdateDialog(container: AppContainer) {
    val open by container.updateAuto.open.collectAsStateWithLifecycle()
    val state by container.updates.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val auto = container.updateAuto
    // 설정 화면에서 돌아오면 허용 여부를 다시 읽는다.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }

    if (!open) return
    when (val s = state) {
        is UpdateState.Available -> UpdatePopup(
            title = "업데이트",
            body = "v${BuildConfig.VERSION_NAME} → v${s.release.version}",
            dismissLabel = "나중에",
            confirmLabel = "업데이트",
            onDismiss = auto::later,
            onConfirm = container.updateActions::download,
        )

        is UpdateState.Downloading -> UpdatePopup(
            title = "받는 중",
            body = s.percent?.let { "$it%" } ?: "",
            progress = s.percent?.let { it / 100f } ?: -1f,
            dismissLabel = "취소",
            onDismiss = auto::cancelDownload,
        )

        is UpdateState.Ready -> {
            // resumes 를 읽어 설정에서 돌아온 뒤 다시 계산한다.
            val allowed = remember(resumes) { UpdateInstaller.canInstallPackages(context) }
            if (allowed) {
                LaunchedEffect(s.apk) {
                    runCatching { context.startActivity(UpdateInstaller.installIntent(context, s.apk)) }
                    auto.close()
                }
            } else {
                UpdatePopup(
                    title = "설치 허용 필요",
                    body = "",
                    dismissLabel = "취소",
                    confirmLabel = "설정 열기",
                    onDismiss = auto::close,
                    onConfirm = { openUnknownSources(context) },
                )
            }
        }

        is UpdateState.Failed -> if (s.release != null) {
            UpdatePopup(
                title = "업데이트 실패",
                body = s.message,
                dismissLabel = "닫기",
                confirmLabel = "다시",
                onDismiss = auto::close,
                onConfirm = container.updateActions::retry,
            )
        } else {
            LaunchedEffect(Unit) { auto.close() }
        }

        UpdateState.Idle, is UpdateState.UpToDate -> LaunchedEffect(s) { auto.close() }
        UpdateState.Checking -> Unit
    }
}

private fun openUnknownSources(context: Context) {
    runCatching { context.startActivity(UpdateInstaller.unknownSourcesSettings(context)) }
}

/** [progress] 가 null 이 아니면 받는 중: 막대를 그리고(-1 이면 크기 모름) 바깥 터치로 닫지 않는다. */
@Composable
private fun UpdatePopup(
    title: String,
    body: String,
    dismissLabel: String,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
    onConfirm: () -> Unit = {},
    progress: Float? = null,
) {
    AlertDialog(
        // 받는 중에는 바깥 터치·뒤로가기로 닫히지 않는다 (취소 버튼만).
        onDismissRequest = { if (progress == null) onDismiss() },
        title = { Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
        text = {
            Column {
                if (progress != null) {
                    if (progress >= 0f) {
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                if (body.isNotEmpty()) {
                    Text(body, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            if (confirmLabel != null) {
                TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) { Text(confirmLabel) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) { Text(dismissLabel) }
        },
    )
}
