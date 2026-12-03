package kr.agv.cfgmanager.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kr.agv.cfgmanager.session.ChipTone
import kr.agv.cfgmanager.session.ChipUi
import kr.agv.cfgmanager.ble.SignalGrade
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme

/** 주 버튼 모양. 셋 다 72dp · 가로 전체로 같은 크기이고 강조는 색으로만 한다. */
enum class ActionStyle {
    /** 채운 강조색: 화면의 주 행동 하나. */
    Filled,

    /** 연한 강조색 바탕(tinted): 보조 행동. */
    Tinted,

    /** 연한 빨강 바탕: 위험 행동 (확인은 팝업으로 한 번 더 받는다). */
    Danger,
}

/** 화면 하단의 주요 행동 (72dp, 가로 전체). 같은 줄에 둘 이상이면 [PrimaryActionRow] 안에서 weight(1f) 로 같은 폭을 준다. */
@Composable
fun PrimaryActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: ActionStyle = ActionStyle.Filled,
) {
    val size = modifier
        .fillMaxWidth()
        .height(AgvSizes.PrimaryAction)
    val label: @Composable RowScope.() -> Unit = {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
    when (style) {
        ActionStyle.Filled -> Button(onClick = onClick, modifier = size, enabled = enabled, content = label)
        ActionStyle.Tinted -> OutlinedButton(onClick = onClick, modifier = size, enabled = enabled, content = label)
        ActionStyle.Danger -> OutlinedButton(onClick = onClick, modifier = size, enabled = enabled, danger = true, content = label)
    }
}

/** 화면 하단 행동 영역: 구분선 + 바탕 + 좌우 L · 상하 S 여백. 모든 화면이 같은 모양을 쓴다. */
@Composable
fun BottomActionArea(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            HorizontalDivider(thickness = AgvSizes.Hairline, color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier.padding(horizontal = AgvSpacing.L, vertical = AgvSpacing.S),
                verticalArrangement = Arrangement.spacedBy(AgvSpacing.S),
                content = content,
            )
        }
    }
}

/** 주 버튼을 한 줄에 나란히 둔다. 각 버튼에 Modifier.weight(1f) 를 주면 폭 · 높이가 같다. */
@Composable
fun PrimaryActionRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S),
        content = content,
    )
}

/** 상태 화면의 버튼 하나. */
data class ActionSpec(val label: String, val onClick: () -> Unit)

/**
 * Empty · Error · Loading 같은 상태 화면: 제목 한 줄(명사) + 필요하면 짧은 [body] + 행동.
 * [loading] 이면 제목 위에 진행 원을 그린다 ("불러오는 중" 같은 정지 글자만 있는 화면을 없앤다).
 * 버튼 둘은 폭이 같다.
 */
@Composable
fun StatePanel(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    primary: ActionSpec? = null,
    secondary: ActionSpec? = null,
    isError: Boolean = false,
    loading: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = AgvSpacing.L, vertical = AgvSpacing.L),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AgvSpacing.S),
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(AgvSizes.IconLarge), strokeWidth = AgvSizes.Stroke * 2)
        }
        if (isError) {
            WarningLine(title, alarm = true, titleStyle = true)
        } else {
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
        body?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        primary?.let {
            Button(onClick = it.onClick, modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin)) {
                Text(it.label)
            }
        }
        secondary?.let {
            OutlinedButton(onClick = it.onClick, modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin)) {
                Text(it.label)
            }
        }
    }
}

/**
 * 경고 줄: 경고 삼각형 20dp + 상태색 글자. 아이콘 크기를 화면마다 같게 한다. 글자는 개조식 한 줄.
 * [alarm] 이면 알람 색 (되돌릴 수 없음 · 실패), 아니면 경고 색.
 * [titleStyle] 은 [StatePanel] 오류 제목용 (17 굵게, 가운데).
 */
@Composable
fun WarningLine(
    text: String,
    modifier: Modifier = Modifier,
    alarm: Boolean = false,
    titleStyle: Boolean = false,
) {
    val color = if (alarm) AgvTheme.status.alarm else AgvTheme.status.warn
    IconLine(
        icon = Icons.Filled.Warning,
        tint = color,
        text = text,
        modifier = modifier,
        textStyle = if (titleStyle) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
        centered = titleStyle,
    )
}

/** 아이콘 + 글자 한 줄. 아이콘 20dp · 간격 8dp · 세로 가운데. 경고 · 안내 줄이 모두 이 모양이다. */
@Composable
fun IconLine(
    icon: ImageVector,
    tint: Color,
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = tint,
    textStyle: TextStyle = MaterialTheme.typography.bodySmall,
    centered: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (centered) Arrangement.Center else Arrangement.Start,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(AgvSizes.IconMedium))
        Spacer(modifier = Modifier.width(AgvSpacing.S))
        Text(text, style = textStyle, color = textColor, modifier = Modifier.weight(1f, fill = !centered))
    }
}

/** 도움말 내용. [lines] 는 개조식 단어 · 구 단위로 짧게. */
data class HelpSpec(val title: String, val lines: List<String>)

/** 도움말 팝업: 제목 + 개조식 줄 + [닫기]. 바깥을 눌러도 닫힌다. */
@Composable
fun HelpDialog(help: HelpSpec, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(help.title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
                help.lines.forEach { Text("· $it", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) { Text("닫기") }
        },
    )
}

/** 도움말 아이콘 (48dp 터치). 누르면 [HelpDialog]. 제목 옆에 둔다. */
@Composable
fun HelpButton(help: HelpSpec, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = modifier.size(AgvSizes.TouchMin)) {
        Icon(
            Icons.Filled.Info,
            contentDescription = "도움말",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(AgvSizes.IconMedium),
        )
    }
    if (open) HelpDialog(help = help, onDismiss = { open = false })
}

/** 신호 막대 3개. 등급 글자는 옆 텍스트가 맡는다. [dim] 이면 흐리게. */
@Composable
fun SignalBars(rssi: Int, modifier: Modifier = Modifier, dim: Boolean = false) {
    val grade = SignalGrade.of(rssi)
    val onColor = if (dim) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
    val offColor = MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier = modifier.width(AgvSizes.SignalBarWidth * 3 + AgvSizes.SignalBarGap * 2),
        horizontalArrangement = Arrangement.spacedBy(AgvSizes.SignalBarGap),
        verticalAlignment = Alignment.Bottom,
    ) {
        AgvSizes.SignalBarHeights.forEachIndexed { index, height ->
            Box(
                modifier = Modifier
                    .width(AgvSizes.SignalBarWidth)
                    .height(height)
                    .background(if (index < grade.bars) onColor else offColor, RoundedCornerShape(AgvSizes.SignalBarRadius)),
            )
        }
    }
}

/**
 * 상단 연결 칩. 글자는 항상 onSurface, 색은 아이콘에만 준다 (정상 · 중립은 회색 셀, 경고만 연한 경고색 바탕).
 * 정상 연결은 평상시이므로 색 바탕을 쓰지 않는다.
 */
@Composable
fun ConnectionChip(chip: ChipUi, modifier: Modifier = Modifier) {
    val iconColor: androidx.compose.ui.graphics.Color = when (chip.tone) {
        ChipTone.Ok -> AgvTheme.status.ok
        ChipTone.Warn -> AgvTheme.status.warn
        ChipTone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when (chip.tone) {
        ChipTone.Ok -> Icons.Filled.Check
        ChipTone.Warn -> Icons.Filled.Warning
        ChipTone.Neutral -> Icons.Filled.Info
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AgvSizes.CardRadius),
        color = if (chip.tone == ChipTone.Warn) iconColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AgvSpacing.M, vertical = AgvSpacing.S),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(AgvSizes.IconMedium))
            Spacer(modifier = Modifier.width(AgvSpacing.S))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    chip.label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                chip.detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 소형 텍스트 버튼 (48dp 타깃). */
@Composable
fun SmallTextAction(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = AgvSizes.TouchMin),
    ) {
        Text(text)
    }
}

/**
 * 열 제목 (작고 옅게). 들여쓰기는 [InsetGroup] 행 안 글자와 같은 16dp 라서 같은 기준선이다.
 * [help] 를 주면 제목 옆에 도움말 아이콘이 붙고 누르면 팝업이 뜬다.
 */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, help: HelpSpec? = null) {
    val label: @Composable (Modifier) -> Unit = {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = it,
        )
    }
    if (help == null) {
        label(modifier.padding(start = AgvSpacing.L))
    } else {
        Row(modifier = modifier.padding(start = AgvSpacing.L), verticalAlignment = Alignment.CenterVertically) {
            label(Modifier)
            HelpButton(help)
        }
    }
}

/** [InsetGroup] 안 한 행: 최소 64dp · 좌우 16dp. [onClick] 이 있으면 행 전체가 눌린다. 안쪽 글자 기준선은 16dp 하나. */
@Composable
fun InsetRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val base = if (onClick != null) modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else modifier
    Row(
        modifier = base
            .fillMaxWidth()
            .heightIn(min = AgvSizes.ListRowMin)
            .padding(horizontal = AgvSpacing.L, vertical = AgvSpacing.S),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 제목 + 선택 부제 + 선택 오른쪽 요소의 [InsetRow]. [chevron] 이면 오른쪽에 화살표. */
@Composable
fun InsetListItem(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    InsetRow(modifier = modifier, onClick = onClick, enabled = enabled) {
        Column(modifier = Modifier.weight(1f)) {
            // 부제가 있는 행 제목은 굵게 (보드 · 프로필 · SSID 행과 같다). 제목만 있는 행은 보통.
            Text(title, style = if (subtitle != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing?.let {
            Spacer(modifier = Modifier.width(AgvSpacing.S))
            it()
        }
        if (chevron) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(AgvSizes.IconLarge),
            )
        }
    }
}

/** 키-값 한 행: 왼쪽 라벨(13 · 보조색, [AgvSizes.LabelColumn] 폭) + 오른쪽 값(17). */
@Composable
fun InsetKeyValueRow(label: String, value: String, modifier: Modifier = Modifier) {
    InsetRow(modifier = modifier) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(AgvSizes.LabelColumn),
        )
        Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

/**
 * 제목([SectionTitle]) + [InsetGroup] 묶음. 그룹 밖에 두던 내용도 안에 넣어 기준선을 하나로 맞춘다.
 * [title] 이 null 이면 그룹만 그린다.
 */
@Composable
fun InsetSection(
    modifier: Modifier = Modifier,
    title: String? = null,
    help: HelpSpec? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs)) {
        title?.let { SectionTitle(it, help = help) }
        InsetGroup(content = content)
    }
}
