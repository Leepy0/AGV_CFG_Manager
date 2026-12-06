package kr.agv.cfgmanager.ui.param

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.share.ShareFiles
import kr.agv.cfgmanager.ui.components.ActionSpec
import kr.agv.cfgmanager.ui.components.ConfirmDialog
import kr.agv.cfgmanager.ui.components.InsetDivider
import kr.agv.cfgmanager.ui.components.InsetRow
import kr.agv.cfgmanager.ui.components.SegmentedControl
import kr.agv.cfgmanager.ui.components.SmallTextAction
import kr.agv.cfgmanager.ui.components.StatePanel
import kr.agv.cfgmanager.ui.components.WarningLine
import kr.agv.cfgmanager.ui.components.insetGroup
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme

/** 파라미터 화면 진입 (계획서 F4). 하단 탭 '차량' 연결은 F8. */
@Composable
fun ParamRoute(container: AppContainer) {
    val vm: ParamViewModel = viewModel(factory = viewModelFactory { initializer { ParamViewModel(container) } })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = AgvSpacing.L)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SegmentedControl(
                options = PARAM_GROUPS,
                selectedIndex = ui.group,
                onSelect = vm::selectGroup,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    scope.launch {
                        val text = vm.dumpAll() ?: return@launch
                        val name = "agv-%02d-params.txt".format(ui.agvId)
                        val uri = withContext(Dispatchers.IO) { ShareFiles.writeText(context, name, text) }
                        context.startActivity(ShareFiles.chooser(uri, "text/plain", "파라미터 공유").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
                enabled = !ui.loading && ui.error == null,
                modifier = Modifier.size(AgvSizes.TouchMin),
            ) {
                Icon(Icons.Filled.Share, contentDescription = "공유", modifier = Modifier.size(AgvSizes.IconMedium))
            }
        }
        Spacer(Modifier.size(AgvSpacing.S))

        ui.block?.takeIf { !ui.loading }?.let {
            WarningLine(it.text, modifier = Modifier.padding(bottom = AgvSpacing.S))
        }
        ui.notice?.let {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = AgvSpacing.S)) {
                Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                SmallTextAction("확인", vm::clearNotice)
            }
        }

        when {
            ui.loading && ui.items.isEmpty() -> StatePanel(title = "읽는 중", loading = true)
            ui.error != null -> StatePanel(
                title = ui.error!!.text,
                isError = true,
                primary = if (ui.error == ParamFail.Reset) null else ActionSpec("다시 읽기", vm::load),
            )
            else -> LazyColumn(modifier = Modifier.weight(1f).insetGroup()) {
                itemsIndexed(ui.items, key = { _, it -> it.index }) { i, item ->
                    if (i > 0) InsetDivider()
                    ParamRow(item, onClick = { vm.edit(item) })
                }
            }
        }
    }

    ui.editing?.let { item ->
        ParamEditSheet(
            item = item,
            saving = ui.saving,
            block = ui.block,
            error = ui.saveError,
            onSave = vm::save,
            onDismiss = vm::closeEdit,
        )
    }
    ui.confirm?.let { (item, value) ->
        ConfirmDialog(
            title = "${item.label} 변경",
            text = "${item.show()} → ${item.show(value)}",
            confirmLabel = "변경",
            danger = true,
            cancelFocused = true,
            onConfirm = vm::confirmSave,
            onDismiss = vm::dismissConfirm,
        )
    }
    ui.bridgeAsk?.let { change ->
        ConfirmDialog(
            title = "브리지 호기",
            text = "${change.from} → ${change.to}",
            confirmLabel = "변경",
            cancelFocused = true,
            onConfirm = vm::applyBridgeAgv,
            onDismiss = vm::dismissBridgeAsk,
        )
    }
}

/** 한 줄: 점(기본값과 다름) · FND 이름(고정폭) · 한글 이름 · 위험 삼각형 · 값 · 단위. 읽기 전용은 눌리지 않는다. */
@Composable
private fun ParamRow(item: ParamItem, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    InsetRow(onClick = if (item.readOnly) null else onClick) {
        Box(
            modifier = Modifier.size(AgvSpacing.S)
                .background(if (item.changed && !item.readOnly) scheme.primary else androidx.compose.ui.graphics.Color.Transparent, CircleShape),
        )
        Spacer(Modifier.width(AgvSpacing.S))
        Text(
            item.name,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.width(AgvSizes.LabelColumn - AgvSpacing.L),
        )
        Text(
            item.label,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (item.danger) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = "위험",
                tint = AgvTheme.status.warn,
                modifier = Modifier.size(AgvSizes.IconSmall),
            )
            Spacer(Modifier.width(AgvSpacing.S))
        }
        Text(item.show(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
        item.unit?.let {
            Spacer(Modifier.width(AgvSpacing.Xxs))
            Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}
