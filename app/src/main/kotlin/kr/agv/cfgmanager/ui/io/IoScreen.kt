package kr.agv.cfgmanager.ui.io

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.SegmentedControl
import kr.agv.cfgmanager.ui.components.Switch
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme

private const val BASIC_COLUMNS = 4
private const val EXT_COLUMNS = 8

/**
 * IO 화면 (목업 08 · 09). 상단 바 · 호기 제목은 호출한 쪽(내비게이션)이 그린다.
 * [agvId] 는 메인보드 호기. 화면이 가려지거나 닫히면 읽기를 멈추고 시험 출력을 전부 푼다.
 */
@Composable
fun IoScreen(container: AppContainer, agvId: Int) {
    val vm: IoViewModel = viewModel(
        factory = viewModelFactory { initializer { IoViewModel(CoroutineScope(container.appScope.coroutineContext + Dispatchers.Main.immediate), sessionMgmtCall(container, agvId)) } },
    )
    val ui by vm.ui.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, vm) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> vm.start()
                Lifecycle.Event.ON_PAUSE -> vm.stop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); vm.stop() }
    }
    IoContent(
        ui = ui,
        onTab = vm::selectTab,
        onTestOn = vm::enableTest,
        onTestOff = vm::disableTest,
        onCell = vm::toggle,
    )
}

@Composable
fun IoContent(
    ui: IoUi,
    onTab: (IoTab) -> Unit,
    onTestOn: () -> Unit,
    onTestOff: () -> Unit,
    onCell: (IoCell) -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val input = ui.tab == IoTab.Input
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AgvSpacing.L),
        verticalArrangement = Arrangement.spacedBy(AgvSpacing.L),
    ) {
        SegmentedControl(
            options = listOf("입력", "출력"),
            selectedIndex = if (input) 0 else 1,
            onSelect = { onTab(if (it == 0) IoTab.Input else IoTab.Output) },
        )
        ui.warning?.let { WarningLine(it) }
        if (input) {
            val view = ui.view
            Section("기본", view.inputsBasic.size) {
                Grid(view.inputsBasic, BASIC_COLUMNS) { Cell(it, output = false, wide = true, enabled = false, onClick = {}) }
            }
            Section("확장", view.inputsExt.size, dim = !view.extBoard) {
                Grid(view.inputsExt, EXT_COLUMNS) { Cell(it, output = false, wide = false, enabled = false, onClick = {}) }
            }
        } else {
            val view = ui.view
            Section(
                "기본", view.outputsBasic.size,
                trailing = {
                    Text("시험", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Switch(
                        checked = ui.testOn,
                        enabled = ui.switchEnabled,
                        onCheckedChange = { if (it) confirm = true else onTestOff() },
                        modifier = Modifier.padding(start = AgvSpacing.S),
                    )
                },
            ) {
                Grid(view.outputsBasic, BASIC_COLUMNS) { Cell(it, output = true, wide = true, enabled = ui.testOn, onClick = { c -> onCell(c) }) }
            }
            Section("확장", view.outputsExt.size, dim = !view.extBoard) {
                // 확장 보드 없으면 코어가 확장 출력 0~15 를 거부(값 오류)하므로 누르지 못하게 한다
                Grid(view.outputsExt, EXT_COLUMNS) { Cell(it, output = true, wide = false, enabled = ui.testOn && view.extBoard, onClick = { c -> onCell(c) }) }
            }
        }
    }
    if (confirm) {
        ConfirmDialog(
            title = "출력 시험",
            text = "출력 직접 구동",
            confirmLabel = "시험",
            danger = true,
            onConfirm = { confirm = false; onTestOn() },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun Section(
    title: String,
    count: Int,
    dim: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.S), modifier = Modifier.alpha(if (dim) 0.4f else 1f)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = AgvSizes.TouchMin)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                "$count",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = AgvSpacing.S).weight(1f),
            )
            trailing?.invoke(this)
        }
        content()
    }
}

@Composable
private fun Grid(cells: List<IoCell>, columns: Int, cell: @Composable RowScope.(IoCell) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AgvSpacing.S)) {
        cells.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(AgvSpacing.S), modifier = Modifier.fillMaxWidth()) {
                row.forEach { c -> Box(Modifier.weight(1f)) { Row { cell(c) } } }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** 칸: 켜짐 = 입력 상태 초록 · 출력 강조색, 점으로도 표시 (색만으로 전하지 않음). */
@Composable
private fun Cell(c: IoCell, output: Boolean, wide: Boolean, enabled: Boolean, onClick: (IoCell) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val onColor = if (output) scheme.primary else AgvTheme.status.ok
    val bg = if (c.on) onColor else scheme.surfaceContainer
    val fg = if (c.on) Color.White else scheme.onSurface
    val sub = if (c.on) Color.White else scheme.onSurfaceVariant
    val shape = RoundedCornerShape(AgvSizes.CardRadius)
    val minHeight = if (wide) AgvSizes.PrimaryAction else AgvSizes.TouchMin
    val body: @Composable () -> Unit = {
        if (wide) {
            Box(Modifier.fillMaxWidth().heightIn(min = minHeight).padding(AgvSpacing.S)) {
                Text(if (c.number > 0) "${c.number}" else "", style = MaterialTheme.typography.labelMedium, color = sub, modifier = Modifier.align(Alignment.TopStart))
                Dot(c.on, sub, Modifier.align(Alignment.TopEnd))
                Text(c.label.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = fg, modifier = Modifier.align(Alignment.BottomStart))
            }
        } else {
            Box(Modifier.fillMaxWidth().heightIn(min = minHeight), contentAlignment = Alignment.Center) {
                Text("${c.number}", style = MaterialTheme.typography.bodyLarge, color = if (c.on) fg else sub, textAlign = TextAlign.Center)
            }
        }
    }
    val border = BorderStroke(AgvSizes.Hairline, scheme.outlineVariant)
    if (output) {
        Surface(onClick = { onClick(c) }, enabled = enabled, shape = shape, color = bg, border = border, modifier = Modifier.fillMaxWidth(), content = body)
    } else {
        Surface(shape = shape, color = bg, border = border, modifier = Modifier.fillMaxWidth(), content = body)
    }
}

@Composable
private fun Dot(on: Boolean, color: Color, modifier: Modifier) {
    Box(modifier.size(AgvSpacing.M).background(if (on) color else color.copy(alpha = 0.35f), CircleShape))
}
