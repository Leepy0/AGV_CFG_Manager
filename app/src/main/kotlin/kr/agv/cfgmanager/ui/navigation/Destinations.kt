package kr.agv.cfgmanager.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 하단 탭 5개. 현장 작업 순서에 맞춘다: 세팅(프로필 → 보드 → 호기 → 적용 → 다음) / 차량(상태 · 조종 · IO · 파라미터 · 튜닝, FT-42) / 진단 / 이력 / 더보기.
 * 프로필 · 라이브러리 · 내보내기 · 앱 설정 · 정보는 더보기(톱니) 안에 있다. 이력(목록)과 겹치지 않게 아이콘을 다르게 한다.
 */
enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    Work(route = "work", label = "세팅", icon = Icons.Filled.Home),
    Vehicle(route = "vehicle", label = "차량", icon = Icons.Filled.PlayArrow),
    Diagnostics(route = "diagnostics", label = "진단", icon = Icons.Filled.Build),
    History(route = "history", label = "이력", icon = Icons.AutoMirrored.Filled.List),
    More(route = "more", label = "더보기", icon = Icons.Filled.Settings),
}
