package kr.agv.cfgmanager.ui.more

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.BuildConfig
import kr.agv.cfgmanager.core.update.LatestRelease
import kr.agv.cfgmanager.core.update.UpdateSpec
import kr.agv.cfgmanager.core.update.UpdateState
import kr.agv.cfgmanager.share.ShareFiles
import kr.agv.cfgmanager.update.UpdateActions
import kr.agv.cfgmanager.update.UpdateInstaller
import kr.agv.cfgmanager.ui.components.HelpSpec
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.InsetKeyValueRow
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.InsetSection
import kr.agv.cfgmanager.ui.components.OutlinedButton
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.SectionTitle
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import java.time.LocalDate

/** 지원하는 브리지 버전 범위 (docs/DEVELOPMENT_PLAN.md 3.6). 기능 유무는 출력으로 감지한다. */
const val SUPPORTED_BRIDGE_RANGE = "0.5.0 이상 · 원본 받기 0.9.1 이상"

private val LOG_HELP = HelpSpec(
    title = "로그",
    lines = listOf("최근 7일 앱 로그 공유", "비밀번호 미기록"),
)

/** 정보 화면 (F-G5): 버전 · 채널 · 커밋 · 지원 브리지 · 업데이트 · 로그 내보내기 · 오픈소스 고지. */
@Composable
fun AboutScreen(container: AppContainer, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AgvSpacing.L),
        verticalArrangement = Arrangement.spacedBy(AgvSpacing.L),
    ) {
        InsetSection(title = "앱") {
            InsetKeyValueRow("버전", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            InsetDivider()
            InsetKeyValueRow("채널", BuildConfig.CHANNEL)
            InsetDivider()
            InsetKeyValueRow("커밋", BuildConfig.SOURCE_REVISION)
            InsetDivider()
            InsetKeyValueRow("지원 브리지", SUPPORTED_BRIDGE_RANGE)
        }

        UpdateSection(container, onMessage)

        Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
            SectionTitle("로그", help = LOG_HELP)
            // 이 화면의 주요 행동은 업데이트 확인 하나다. 로그 내보내기는 보조 버튼으로 낮춘다.
            OutlinedButton(
                modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
                onClick = {
                    scope.launch {
                        val today = LocalDate.now()
                        val text = withContext(Dispatchers.IO) { container.log.exportText(today) }
                        if (text.isEmpty()) {
                            onMessage("보관된 로그 없음")
                        } else {
                            val uri = runCatching {
                                withContext(Dispatchers.IO) { ShareFiles.writeText(context, "agv-log-$today.txt", text) }
                            }.getOrNull()
                            if (uri == null) {
                                onMessage("로그 파일 생성 실패 · 저장 공간 확인")
                            } else {
                                context.startActivity(ShareFiles.chooser(uri, "text/plain", "앱 로그 공유"))
                            }
                        }
                    }
                },
            ) { Text("로그 내보내기") }
        }

        InsetSection(title = "오픈소스") {
            LICENSES.forEachIndexed { index, line ->
                if (index > 0) InsetDivider()
                InsetRow {
                    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(modifier = Modifier.size(AgvSpacing.Xl))
    }
}

/** 업데이트 (F-G3, 7.5). 상태는 값으로 보이고 주요 행동은 하나다. 설치는 `REQUEST_INSTALL_PACKAGES` 허용 여부를 먼저 본다. */
@Composable
private fun UpdateSection(container: AppContainer, onMessage: (String) -> Unit) {
    val state by container.updates.state.collectAsStateWithLifecycle()
    val actions = container.updateActions
    val context = LocalContext.current

    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
        InsetSection(title = "업데이트") {
            when (val current = state) {
                UpdateState.Idle -> InsetKeyValueRow("상태", "미확인")
                UpdateState.Checking -> InsetKeyValueRow("상태", "확인 중")
                is UpdateState.UpToDate -> InsetKeyValueRow("상태", "최신 ${current.version}")
                is UpdateState.Available -> AvailableRows(current.release, current.installableHere, current.overwriteNote)
                is UpdateState.Downloading -> InsetKeyValueRow("상태", current.percent?.let { "받는 중 $it%" } ?: "받는 중")
                is UpdateState.Ready -> {
                    InsetKeyValueRow("상태", "받기 완료")
                    InsetDivider()
                    InsetKeyValueRow("검증", "sha256 확인")
                }
                is UpdateState.Failed -> {
                    InsetKeyValueRow("상태", "실패")
                    InsetDivider()
                    InsetKeyValueRow("사유", current.message)
                }
            }
        }

        when (val current = state) {
            UpdateState.Checking -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            is UpdateState.Downloading -> {
                val fraction = current.percent?.let { it / 100f }
                if (fraction != null) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            else -> Unit
        }

        when (val current = state) {
            is UpdateState.Downloading -> OutlinedButton(
                onClick = actions::cancelDownload,
                modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
            ) { Text("받기 취소") }

            UpdateState.Checking -> Unit

            is UpdateState.Ready -> {
                PrimaryActionButton(
                    text = "설치",
                    onClick = {
                        if (!UpdateInstaller.canInstallPackages(context)) {
                            runCatching { context.startActivity(UpdateInstaller.unknownSourcesSettings(context)) }
                            onMessage("'이 앱 설치 허용' 켠 뒤 [설치] 재시도")
                        } else {
                            runCatching { context.startActivity(UpdateInstaller.installIntent(context, current.apk)) }
                                .onFailure { onMessage("설치 화면 열기 실패 · 다시 받기") }
                        }
                    },
                )
                CheckButton(actions)
            }

            is UpdateState.Available -> {
                if (current.installableHere && current.release.installableInApp) {
                    PrimaryActionButton(text = "받기", onClick = actions::download)
                    BrowserButton(context, primary = false)
                } else if (current.installableHere) {
                    // sha256 이 없는 폴백 결과: 앱에서 받지 않고 브라우저로 받게 한다.
                    BrowserButton(context, primary = true)
                }
                CheckButton(actions)
            }

            is UpdateState.Failed -> {
                PrimaryActionButton(text = "다시 확인", onClick = { actions.check(silent = false) })
                BrowserButton(context, primary = false)
            }

            UpdateState.Idle, is UpdateState.UpToDate -> CheckButton(actions)
        }
    }
}

@Composable
private fun AvailableRows(release: LatestRelease, installableHere: Boolean, overwriteNote: Boolean) {
    InsetKeyValueRow("상태", "있음 ${release.version}")
    release.notes?.let {
        InsetDivider()
        InsetKeyValueRow("내용", it)
    }
    if (overwriteNote) {
        InsetDivider()
        InsetKeyValueRow("설치", "dev 빌드 → 정식 덮어쓰기 (같은 서명 키만)")
    }
    if (!installableHere) {
        val minimum = release.minSdk?.let { "Android $it 이상" } ?: "더 높은 Android"
        InsetDivider()
        InsetKeyValueRow("설치", "불가 · $minimum 필요")
    } else if (!release.installableInApp) {
        InsetDivider()
        InsetKeyValueRow("설치", "브라우저로 받기")
    }
}

@Composable
private fun CheckButton(actions: UpdateActions) {
    OutlinedButton(
        onClick = { actions.check(silent = false) },
        modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
    ) { Text("지금 확인") }
}

@Composable
private fun BrowserButton(context: Context, primary: Boolean) {
    val onClick: () -> Unit = {
        runCatching { context.startActivity(UpdateInstaller.browserIntent(UpdateSpec.BROWSER_APK_URL)) }
    }
    if (primary) {
        PrimaryActionButton(text = "브라우저로 받기", onClick = onClick)
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin),
        ) { Text("브라우저로 받기") }
    }
}

private val LICENSES = listOf(
    "ZXing (zxing-android-embedded, zxing core) · Apache License 2.0",
    "Jetpack Compose · Material 3 · AndroidX · Navigation · Lifecycle · Activity · Apache License 2.0",
    "kotlinx.coroutines · kotlinx.serialization · JetBrains · Apache License 2.0",
    "Kotlin 표준 라이브러리 · Apache License 2.0",
)
