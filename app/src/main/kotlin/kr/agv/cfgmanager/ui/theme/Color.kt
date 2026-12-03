package kr.agv.cfgmanager.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// 색은 이 파일과 Theme.kt 에서만 정의한다. 화면 코드에 Color(0xFF…) 를 쓰지 않는다.
// Apple HIG 시스템 색: 강조 1색(systemBlue, 라이트는 접근성 변형) + 그룹 배경(바탕 #F2F2F7 / 셀 #FFFFFF, 다크는 #000000 / #1C1C1E).
// 셀 색은 M3 surfaceContainer* 전부에 같은 값을 넣어 Card · 시트 · 대화상자 · 탭 바가 셀 색을 그대로 쓰게 한다.

// 라이트 강조색은 HIG 접근성 변형(#0040DD). 글자로 쓰이는 TextButton · 탭 · 링크가 흰 셀 · 회색 바탕 위에서 4.5:1 이상이다.
/** 스위치 손잡이: 라이트·다크 공통 흰색. */
internal val SwitchThumb = Color.White

private val Accent = Color(0xFF0040DD)
private val AccentDark = Color(0xFF0A84FF)

// 스낵바(inverseSurface) 위 강조색. 라이트 스낵바는 어둡고 다크 스낵바는 밝다.
private val AccentOnInverse = Color(0xFF4DA3FF)

// 보조 글자: 불투명. 라이트 #636366 은 바탕 #F2F2F7 위 약 5.4:1 · 셀 #FFFFFF 위 약 6:1.
private val LabelSecondary = Color(0xFF636366)
private val LabelSecondaryDark = Color(0x99EBEBF5)
// 컨트롤 경계 · 꺼진 글자 · 흐린 아이콘. 셀 위 3:1 이상 (라이트 3.3:1 · 다크 5:1).
private val ControlOutline = Color(0xFF8E8E93)
private val Separator = Color(0x4A3C3C43)
private val SeparatorDark = Color(0xA6545458)

private val CellLight = Color(0xFFFFFFFF)
private val CellDark = Color(0xFF1C1C1E)

val AgvLightColors: ColorScheme = lightColorScheme(
    primary = Accent,
    onPrimary = Color(0xFFFFFFFF),
    // tinted 버튼 바탕과 글자. 불투명이라 놓인 바탕이 달라도 같은 색이다.
    primaryContainer = Color(0xFFD6E8FF),
    onPrimaryContainer = Accent,
    secondary = Color(0xFF8E8E93),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE5E5EA),
    onSecondaryContainer = Color(0xFF000000),
    tertiary = Color(0xFF8E8E93),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE5E5EA),
    onTertiaryContainer = Color(0xFF000000),
    // 빨강은 알람 색(#D70015) 하나만 쓴다. 흰 바탕 위 5.4:1.
    error = Color(0xFFD70015),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFEBE9),
    onErrorContainer = Color(0xFFD70015),
    background = Color(0xFFF2F2F7),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFF2F2F7),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFE5E5EA),
    onSurfaceVariant = LabelSecondary,
    surfaceTint = Accent,
    outline = ControlOutline,
    outlineVariant = Separator,
    inversePrimary = AccentOnInverse,
    inverseSurface = Color(0xFF2C2C2E),
    inverseOnSurface = Color(0xFFFFFFFF),
    surfaceContainerLowest = CellLight,
    surfaceContainerLow = CellLight,
    surfaceContainer = CellLight,
    surfaceContainerHigh = CellLight,
    surfaceContainerHighest = CellLight,
)

val AgvDarkColors: ColorScheme = darkColorScheme(
    primary = AccentDark,
    onPrimary = Color(0xFFFFFFFF),
    // 검정 바탕 위에서 tinted 버튼 바탕이 3:1 이상 구분되게 밝힌다.
    primaryContainer = Color(0xFF1F5AA6),
    onPrimaryContainer = Color(0xFFCFE4FF),
    secondary = Color(0xFF8E8E93),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF2C2C2E),
    onSecondaryContainer = Color(0xFFFFFFFF),
    tertiary = Color(0xFF8E8E93),
    onTertiary = Color(0xFF000000),
    tertiaryContainer = Color(0xFF2C2C2E),
    onTertiaryContainer = Color(0xFFFFFFFF),
    error = Color(0xFFFF453A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFA33A33),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = LabelSecondaryDark,
    surfaceTint = AccentDark,
    outline = ControlOutline,
    outlineVariant = SeparatorDark,
    inversePrimary = Accent,
    inverseSurface = Color(0xFFE5E5EA),
    inverseOnSurface = Color(0xFF000000),
    surfaceContainerLowest = CellDark,
    surfaceContainerLow = CellDark,
    surfaceContainer = CellDark,
    surfaceContainerHigh = CellDark,
    surfaceContainerHighest = CellDark,
)

/**
 * 상태 색 3종 (정상 · 경고 · 알람). 화면은 글자와 아이콘을 함께 쓰고, 색은 보조로만 쓴다.
 * 평상시 화면에는 쓰지 않는다 (field-app-ui-design: 색은 상태에만).
 * 글자로도 쓰이므로 라이트는 HIG 의 접근성용 어두운 변형(green #1E7A34 · orange #C93400 · red #D70015)을 쓴다.
 * 다크는 systemGreen #30D158 · systemOrange #FF9F0A · systemRed #FF453A.
 */
data class AgvStatusColors(
    val ok: Color,
    val warn: Color,
    val alarm: Color,
    /** iOS Switch 켜짐 트랙 (systemGreen). 상태 표시가 아니라 컨트롤 색이다. */
    val switchOn: Color,
    /** iOS Switch 꺼짐 트랙. 셀 위 대비가 낮아 컨트롤이 colorScheme.outline 테두리를 함께 둘러 3:1 을 맞춘다. */
    val switchOff: Color,
)

val AgvLightStatus = AgvStatusColors(
    ok = Color(0xFF1E7A34),
    warn = Color(0xFFC93400),
    alarm = Color(0xFFD70015),
    switchOn = Color(0xFF34C759),
    switchOff = Color(0xFFE9E9EA),
)

val AgvDarkStatus = AgvStatusColors(
    ok = Color(0xFF30D158),
    warn = Color(0xFFFF9F0A),
    alarm = Color(0xFFFF453A),
    switchOn = Color(0xFF30D158),
    switchOff = Color(0xFF39393D),
)
