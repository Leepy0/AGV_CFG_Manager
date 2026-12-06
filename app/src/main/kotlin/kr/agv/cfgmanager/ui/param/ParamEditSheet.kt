package kr.agv.cfgmanager.ui.param

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import kr.agv.cfgmanager.core.agv.DigitParam
import kr.agv.cfgmanager.core.agv.ParamEditor
import kr.agv.cfgmanager.ui.components.ActionStyle
import kr.agv.cfgmanager.ui.components.HelpButton
import kr.agv.cfgmanager.ui.components.HelpSpec
import kr.agv.cfgmanager.ui.components.OutlinedButton
import kr.agv.cfgmanager.ui.components.PrimaryActionButton
import kr.agv.cfgmanager.ui.components.PrimaryActionRow
import kr.agv.cfgmanager.ui.components.SectionTitle
import kr.agv.cfgmanager.ui.components.Switch
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing

private val DIGIT_HELP = HelpSpec("자동출발", listOf("2초~5초 = 해제 뒤 자동출발", "자동출발 = 해제 뒤 바로 출발"))

/** 편집 시트 (목업 11 · 12 · 12b): 편집기(숫자 · 자리별 · 켬끔) · `기본` `지금` 칩 · [취소 | 저장]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParamEditSheet(
    item: ParamItem,
    saving: Boolean,
    block: ParamFail?,
    error: ParamFail?,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(item.index) { mutableIntStateOf(item.value) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = AgvSpacing.L).padding(bottom = AgvSpacing.L),
            verticalArrangement = Arrangement.spacedBy(AgvSpacing.M),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace))
                Spacer(Modifier.size(AgvSpacing.S))
                Text(item.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (item.editor == ParamEditor.Digits) {
                    HelpButton(DIGIT_HELP)
                    Text(draft.toString(), style = MaterialTheme.typography.titleLarge)
                }
            }

            when (item.editor) {
                ParamEditor.Number -> NumberEditor(item, draft) { draft = it }
                ParamEditor.Digits -> DigitsEditor(item, draft) { draft = it }
                ParamEditor.Toggle -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.show(draft), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Switch(checked = draft != 0, onCheckedChange = { draft = if (it) 1 else 0 })
                }
                ParamEditor.ReadOnly -> Unit
            }

            Row(horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
                ValueChip("기본 ${item.show(item.info.default)}") { draft = item.info.default }
                ValueChip("지금 ${item.show()}") { draft = item.value }
            }

            (error ?: block)?.let { WarningLine(it.text, alarm = error != null) }

            PrimaryActionRow {
                PrimaryActionButton("취소", onClick = onDismiss, style = ActionStyle.Tinted, modifier = Modifier.weight(1f))
                PrimaryActionButton(
                    "저장",
                    onClick = { onSave(draft) },
                    enabled = !saving && block == null && draft != item.value && item.accepts(draft),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 큰 값 · −/+ · 슬라이더 · 한계 (목업 11). */
@Composable
private fun NumberEditor(item: ParamItem, value: Int, onChange: (Int) -> Unit) {
    val min = item.info.min
    val max = item.info.max
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { onChange((value - 1).coerceAtLeast(min)) }, enabled = value > min, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) {
                Text("−", style = MaterialTheme.typography.titleLarge)
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value.toString(), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                item.unit?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            OutlinedButton(onClick = { onChange((value + 1).coerceAtMost(max)) }, enabled = value < max, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) {
                Text("+", style = MaterialTheme.typography.titleLarge)
            }
        }
        if (max > min) {
            Slider(
                value = value.coerceIn(min, max).toFloat(),
                onValueChange = { onChange(it.toInt().coerceIn(min, max)) },
                valueRange = min.toFloat()..max.toFloat(),
            )
        }
        Row {
            Text(min.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(max.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 전방(십의 자리) · 후방(일의 자리) 선택 (목업 12 · 12b, FT-12). */
@Composable
private fun DigitsEditor(item: ParamItem, value: Int, onChange: (Int) -> Unit) {
    val labels = digitLabels(item.name, item.maxDigit)
    val front = (value / 10).coerceIn(0, item.maxDigit)
    val back = (value % 10).coerceIn(0, item.maxDigit)
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
        SectionTitle("전방")
        ChoiceBar(labels, front) { DigitParam.join(it, back, item.maxDigit)?.let { p -> onChange(p.value) } }
        SectionTitle("후방")
        ChoiceBar(labels, back) { DigitParam.join(front, it, item.maxDigit)?.let { p -> onChange(p.value) } }
    }
}

/** 선택 막대: 회색 트랙 위에 선택 항목만 셀 색 · 강조색 글자로 올라온다. 칸 폭이 같아 6칸도 한 줄. */
@Composable
private fun ChoiceBar(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().background(scheme.surfaceVariant, RoundedCornerShape(AgvSizes.ButtonRadius)).padding(AgvSpacing.Xxs),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Surface(
                color = if (on) scheme.surfaceContainer else androidx.compose.ui.graphics.Color.Transparent,
                shape = RoundedCornerShape(AgvSizes.CardRadius),
                modifier = Modifier.weight(1f).heightIn(min = AgvSizes.TouchMin).clickable(role = Role.RadioButton) { onSelect(i) },
            ) {
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = AgvSizes.TouchMin)) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (on) scheme.primary else scheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ValueChip(text: String, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(percent = 50),
        modifier = Modifier.heightIn(min = AgvSizes.TouchMin).clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = AgvSizes.TouchMin).padding(horizontal = AgvSpacing.L)) {
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}
