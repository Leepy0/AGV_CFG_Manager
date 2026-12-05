package kr.agv.cfgmanager.ui.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kr.agv.cfgmanager.ui.theme.AgvDriveSizes
import kr.agv.cfgmanager.ui.theme.AgvSizes

/**
 * 가이드 막대: [cells] 칸 중 [start]~[end] (1부터, 0 = 선 없음) 켬, 가운데 기준선. [dim] 이면 흐리게 (끊김).
 */
@Composable
fun GuideBar(cells: Int, start: Int, end: Int, modifier: Modifier = Modifier, dim: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val on = if (dim) scheme.outline else scheme.primary
    Box(modifier = modifier.fillMaxWidth().height(AgvDriveSizes.GuideCell)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AgvDriveSizes.GuideGap)) {
            for (i in 1..cells) {
                val lit = start > 0 && i in start..end
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(AgvDriveSizes.GuideCell)
                        .background(if (lit) on else scheme.surfaceVariant, RoundedCornerShape(AgvSizes.SignalBarRadius)),
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(AgvDriveSizes.GuideGap)
                .fillMaxHeight()
                .background(scheme.onSurface),
        )
    }
}
