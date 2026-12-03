package kr.agv.cfgmanager.ui.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import kr.agv.cfgmanager.ui.components.HelpButton
import kr.agv.cfgmanager.ui.components.HelpSpec
import kr.agv.cfgmanager.ui.components.WarningLine
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme

/** 상태 카드 (F-D2). 제목 · 항목 · 할 일을 한 장에 보인다. 길면 카드 안에서 스크롤한다. */
@Composable
fun StatusCardView(card: StatusCard, modifier: Modifier = Modifier) {
    val toneColor: Color = when (card.emphasis) {
        Emphasis.Ok -> AgvTheme.status.ok
        Emphasis.Warn -> AgvTheme.status.warn
        Emphasis.Alarm -> AgvTheme.status.alarm
        Emphasis.Normal -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AgvSizes.CardRadius),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(AgvSpacing.L),
            verticalArrangement = Arrangement.spacedBy(AgvSpacing.Xxs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (card.emphasis == Emphasis.Ok) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = toneColor, modifier = Modifier.size(AgvSizes.IconMedium))
                    Spacer(modifier = Modifier.width(AgvSpacing.S))
                } else if (card.emphasis == Emphasis.Warn || card.emphasis == Emphasis.Alarm) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = toneColor, modifier = Modifier.size(AgvSizes.IconMedium))
                    Spacer(modifier = Modifier.width(AgvSpacing.S))
                }
                Text(card.title, style = MaterialTheme.typography.titleMedium, color = toneColor)
            }
            card.items.forEach { item ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        item.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(AgvSizes.LabelColumn).alignByBaseline(),
                    )
                    Text(
                        item.value,
                        style = MaterialTheme.typography.bodyLarge,
                        color = when (item.emphasis) {
                            Emphasis.Ok -> AgvTheme.status.ok
                            Emphasis.Warn -> AgvTheme.status.warn
                            Emphasis.Alarm -> AgvTheme.status.alarm
                            Emphasis.Normal -> MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.weight(1f).alignByBaseline(),
                        overflow = TextOverflow.Clip,
                    )
                }
            }
            if (card.hints.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WarningLine("확인 필요", modifier = Modifier.weight(1f))
                    HelpButton(HelpSpec("확인 필요", card.hints))
                }
            }
        }
    }
}
