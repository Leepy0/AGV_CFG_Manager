package kr.agv.cfgmanager.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kr.agv.cfgmanager.ui.theme.AgvSizes
import kr.agv.cfgmanager.ui.theme.AgvSpacing
import kr.agv.cfgmanager.ui.theme.AgvTheme
import kr.agv.cfgmanager.ui.theme.SwitchThumb
import androidx.compose.material3.Button as M3Button
import androidx.compose.material3.HorizontalDivider as M3HorizontalDivider
import androidx.compose.material3.OutlinedTextField as M3OutlinedTextField
import androidx.compose.material3.Switch as M3Switch

// iOS(HIG) 모양의 컨트롤. Material3 컴포넌트를 감싸 모양 · 색만 바꾼다 (동작은 그대로).
// 화면은 androidx.compose.material3 의 같은 이름 대신 이 파일의 것을 import 한다.

private val ButtonShape: Shape = RoundedCornerShape(AgvSizes.ButtonRadius)

/** 채운 버튼: 강조색 바탕 · 12dp 모서리 · 그림자 없음. */
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    M3Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = ButtonShape,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        content = content,
    )
}

/**
 * 보조 버튼: iOS 의 tinted 버튼. 불투명 연한 바탕(primaryContainer) + 같은 계열 글자.
 * 반투명이 아니라서 회색 바탕 · 흰 바 · 다크 검정 바탕 어디서나 같은 색으로 보인다.
 * [danger] 이면 errorContainer 바탕에 빨강 글자.
 */
@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    M3Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (danger) scheme.errorContainer else scheme.primaryContainer,
            contentColor = if (danger) scheme.onErrorContainer else scheme.onPrimaryContainer,
            disabledContainerColor = scheme.onSurface.copy(alpha = 0.06f),
            disabledContentColor = scheme.onSurface.copy(alpha = 0.3f),
        ),
        // 연한 바탕은 셀 · 회색 바탕 위 경계 대비(3:1)가 모자라 글자색 테두리로 맞춘다.
        border = if (enabled) BorderStroke(AgvSizes.Stroke, if (danger) scheme.onErrorContainer else scheme.onPrimaryContainer) else null,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        content = content,
    )
}

/** iOS 스위치: 켜짐 초록 트랙 · 흰 손잡이. */
@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val status = AgvTheme.status
    // 꺼짐 트랙은 셀과 대비가 낮아 outline 테두리로 컨트롤 경계(3:1)를 맞춘다.
    val offBorder = MaterialTheme.colorScheme.outline
    val colors: SwitchColors = SwitchDefaults.colors(
        checkedThumbColor = SwitchThumb,
        checkedTrackColor = status.switchOn,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = SwitchThumb,
        uncheckedTrackColor = status.switchOff,
        uncheckedBorderColor = offBorder,
        disabledCheckedThumbColor = SwitchThumb,
        disabledCheckedTrackColor = status.switchOn.copy(alpha = 0.4f),
        disabledCheckedBorderColor = Color.Transparent,
        disabledUncheckedThumbColor = SwitchThumb,
        disabledUncheckedTrackColor = status.switchOff.copy(alpha = 0.5f),
        disabledUncheckedBorderColor = offBorder.copy(alpha = 0.5f),
    )
    M3Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled, colors = colors)
}

/** 입력칸: 셀 색 바탕 · 10dp 모서리 · 가는 테두리, 포커스 때 강조색 테두리. */
@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
) {
    val cell = MaterialTheme.colorScheme.surfaceContainer
    val colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = cell,
        unfocusedContainerColor = cell,
        disabledContainerColor = cell,
        errorContainerColor = cell,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        disabledBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
    M3OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        interactionSource = interactionSource,
        shape = MaterialTheme.shapes.small,
        colors = colors,
    )
}

/** 머리카락 굵기 구분선 (0.5dp, separator 색). */
@Composable
fun HorizontalDivider(
    modifier: Modifier = Modifier,
    thickness: Dp = AgvSizes.Hairline,
    color: Color = MaterialTheme.colorScheme.outlineVariant,
) {
    M3HorizontalDivider(modifier = modifier, thickness = thickness, color = color)
}

/** 그룹 안 행 사이의 들여쓴 구분선 (왼쪽 16dp 들여쓰기). */
@Composable
fun InsetDivider(modifier: Modifier = Modifier, inset: Dp = AgvSizes.SeparatorInset) {
    HorizontalDivider(modifier = modifier.padding(start = inset))
}

/** inset grouped 컨테이너: 셀 색 바탕 · 10dp 모서리. 행은 [InsetRow] · [InsetListItem], 행 사이에는 [InsetDivider] 를 둔다. */
@Composable
fun InsetGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AgvSizes.CardRadius),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(content = content)
    }
}

/**
 * 상태 배지: 상태색 15% 바탕의 캡슐 + 상태색 점 + onSurface 글자. 글자를 항상 함께 쓴다.
 * 글자를 상태색으로 쓰면 틴트 바탕 위 대비가 3.5:1 안팎이라 점으로 색을 전한다.
 */
@Composable
fun StatusBadge(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(percent = 50),
        color = color.copy(alpha = 0.15f),
    ) {
        Row(
            modifier = Modifier.padding(PaddingValues(horizontal = AgvSpacing.M, vertical = AgvSpacing.Xxs)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.size(AgvSpacing.S).background(color, CircleShape))
            Spacer(modifier = Modifier.width(AgvSpacing.Xxs))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** inset grouped 목록용: 셀 색 바탕 · 10dp 모서리로 잘라낸다. LazyColumn 에 쓴다. */
@Composable
fun Modifier.insetGroup(): Modifier = this
    .clip(RoundedCornerShape(AgvSizes.CardRadius))
    .background(MaterialTheme.colorScheme.surfaceContainer)

/** 세그먼트 컨트롤: 회색 트랙 위에 선택 항목만 셀 색으로 올라온다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        options.forEachIndexed { index, label ->
            SegmentedButton(
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = options.size,
                    baseShape = RoundedCornerShape(AgvSizes.ButtonRadius),
                ),
                icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = scheme.surfaceContainer,
                    activeContentColor = scheme.onSurface,
                    activeBorderColor = Color.Transparent,
                    inactiveContainerColor = scheme.surfaceVariant,
                    inactiveContentColor = scheme.onSurface,
                    inactiveBorderColor = Color.Transparent,
                ),
                modifier = Modifier.heightIn(min = AgvSizes.TouchMin),
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}
