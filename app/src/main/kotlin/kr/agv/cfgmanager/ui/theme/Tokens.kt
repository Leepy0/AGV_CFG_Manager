package kr.agv.cfgmanager.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 간격 · 모양 · 글꼴 토큰. 화면 코드는 여기 값만 쓴다 (sp · dp 하드코딩 금지).

/** 간격 토큰 (dp). */
object AgvSpacing {
    val Xxs = 4.dp
    val S = 8.dp
    val M = 12.dp
    val L = 16.dp
    val Xl = 24.dp
    val Xxl = 32.dp
}

/**
 * 글꼴: iOS 텍스트 스타일에 맞춘다. 시스템 산세리프(FontFamily.Default)를 쓴다.
 * 화면에 쓰는 크기는 34(Large Title) · 22(Title) · 17(Headline · Body · 버튼 · 행 제목) · 13(Footnote 보조) · 12(Caption) 5단계다.
 * 15 · 16 은 17 과 눈으로 구분되지 않아 17 로 합쳤다. 쓰지 않는 스타일은 겹치는 스타일을 가리킨다.
 * 굵기는 400 과 700 두 가지만 쓴다. Android 시스템 한글 글꼴에는 500 · 600 이 없어 영문만 굵게 나오고 한글은 그대로여서 섞여 보인다.
 * 로그 · 숫자 열용 고정폭은 화면에서 [AgvMonoText] 를 쓴다.
 */
val AgvTypography: Typography = Typography().let { base ->
    fun style(size: Int, line: Int, weight: FontWeight) = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = size.sp,
        lineHeight = line.sp,
        fontWeight = weight,
    )
    val bold = FontWeight.Bold
    val normal = FontWeight.Normal
    base.copy(
        displaySmall = style(34, 41, bold),
        headlineLarge = style(34, 41, bold), // Large Title
        headlineMedium = style(22, 28, bold),
        headlineSmall = style(22, 28, bold),
        titleLarge = style(22, 28, bold), // Title
        titleMedium = style(17, 22, bold), // Headline
        titleSmall = style(17, 22, bold),
        bodyLarge = style(17, 22, normal), // Body
        bodyMedium = style(17, 22, normal),
        bodySmall = style(13, 18, normal), // Footnote
        labelLarge = style(17, 22, bold), // 버튼 · 행 제목
        // 키-값 라벨: 굵기 400. 위계는 보조색으로 준다 (12sp 굵게는 한글 · 영문 굵기가 섞여 보인다).
        labelMedium = style(12, 16, normal), // Caption
        labelSmall = style(12, 16, normal),
    )
}

/** 모양: 모서리는 10(카드 · 입력칸 · 그룹 셀 · 메뉴) · 12(버튼 · 시트 · 대화상자) · 캡슐 세 가지다. 버튼 12 는 [AgvSizes.ButtonRadius]. */
val AgvShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(AgvSizes.CardRadius),
    small = RoundedCornerShape(AgvSizes.CardRadius),
    medium = RoundedCornerShape(AgvSizes.CardRadius),
    large = RoundedCornerShape(AgvSizes.ButtonRadius),
    extraLarge = RoundedCornerShape(AgvSizes.ButtonRadius),
)

/** 크기 토큰 (dp). HIG 최소 44dp 보다 크게 터치 최소 48dp, 주요 행동은 72dp(장갑 사용 기준). */
object AgvSizes {
    val TouchMin = 48.dp
    val PrimaryAction = 72.dp
    val ListRowMin = 64.dp
    val SignalBarWidth = 6.dp
    val SignalBarGap = 4.dp
    val SignalBarHeights = listOf(8.dp, 12.dp, 16.dp)
    val LabelColumn = 112.dp
    val IconSmall = 16.dp
    val IconMedium = 20.dp
    val IconLarge = 28.dp
    val SignalBarRadius = 2.dp
    /** 카드 · 그룹 셀 · 연결 칩 · 입력칸 · 메뉴 모서리. [AgvShapes] 가 이 값을 쓴다. */
    val CardRadius = 10.dp
    val ButtonRadius = 12.dp
    /** −/+ 사이 숫자 값 칸 폭. */
    val StepperValueWidth = 72.dp
    val Hairline = 0.5.dp
    val SeparatorInset = 16.dp
    val QrSize = 240.dp
    val ConsoleHeight = 200.dp
    val Stroke = 1.dp
}

/**
 * QR 코드 색. 어두운 테마에서도 스캔이 되도록 흰 바탕 · 검은 점을 고정한다 (기능상 필요한 예외).
 */
object AgvQrColors {
    val Background = Color(0xFFFFFFFF)
    val Foreground = Color(0xFF000000)
}

/** 조종 화면 크기 (계획서 F6). */
object AgvDriveSizes {
    /** 스틱 · 버튼 패드 바탕 지름. */
    val Pad = 280.dp
    val Knob = 96.dp
    val PadButton = 88.dp
    val GuideCell = 32.dp
    val GuideGap = 2.dp
    /** 장애물 해제 중 화면 테두리. */
    val AlertBorder = 4.dp
}

/** 로그 · 명령 · 숫자 열용 고정폭 글자. 크기는 Caption 단계에 맞춘다. */
val AgvMonoText: TextStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 16.sp,
)

/** 호기 번호 입력 글자 (Title 단계 22sp, 굵게). 설정 탭 폼의 큰 숫자 칸에만 쓴다. */
val AgvStepperText: TextStyle = TextStyle(
    fontSize = 22.sp,
    lineHeight = 28.sp,
    fontWeight = FontWeight.Bold,
)
