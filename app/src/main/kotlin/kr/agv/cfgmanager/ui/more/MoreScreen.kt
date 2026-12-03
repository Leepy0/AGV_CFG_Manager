package kr.agv.cfgmanager.ui.more

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.InsetGroup
import kr.agv.cfgmanager.ui.components.InsetListItem
import kr.agv.cfgmanager.ui.theme.AgvSpacing

/** ⚙ 보조 메뉴: 프로필 · SSID 라이브러리 · 내보내기 · 연속 세팅 요약 · 설정 · 정보. */
@Composable
fun MoreScreen(
    container: AppContainer,
    onOpenProfiles: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenMainboardPkg: () -> Unit,
    onOpenSummary: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val batch by container.batch.ui.collectAsStateWithLifecycle()
    val done = batch.state.done.size
    InsetGroup(modifier = Modifier.padding(horizontal = AgvSpacing.L).padding(top = AgvSpacing.S)) {
        InsetListItem("프로필", subtitle = "공통 값 · 내보내기 · QR", chevron = true, onClick = onOpenProfiles)
        InsetDivider()
        InsetListItem("SSID 라이브러리", subtitle = "Wi-Fi 이름 · 저장된 비밀번호", chevron = true, onClick = onOpenLibrary)
        InsetDivider()
        InsetListItem("내보내기", subtitle = "프로필 · SSID 라이브러리 파일", chevron = true, onClick = onOpenExport)
        InsetDivider()
        InsetListItem("메인보드 원본", subtitle = ".out · .map 받기", chevron = true, onClick = onOpenMainboardPkg)
        InsetDivider()
        InsetListItem("연속 세팅 요약", subtitle = "${done}대", chevron = true, onClick = onOpenSummary)
        InsetDivider()
        InsetListItem("앱 설정", subtitle = "테마 · 스캔 시간 · 응답 유휴 시간", chevron = true, onClick = onOpenSettings)
        InsetDivider()
        InsetListItem("정보", subtitle = "버전 · 로그 · 오픈소스", chevron = true, onClick = onOpenAbout)
    }
}
