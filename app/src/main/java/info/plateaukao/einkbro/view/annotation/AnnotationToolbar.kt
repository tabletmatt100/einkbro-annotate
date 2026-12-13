package info.plateaukao.einkbro.view.annotation

import android.graphics.Rect
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import info.plateaukao.einkbro.annotation.AnnotationTool
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

private val ToolbarSurface = Color(0xFFF4F4F4)
private val ToolbarBorder = Color(0xFFD4D4D4)
private val ToolbarInk = Color(0xFF111111)
private val ToolbarMutedInk = Color(0xFF555555)
private val ToolbarDisabledInk = Color(0xFF9E9E9E)

const val PEN_WIDTH_MIN_CSS = 0.4f
const val PEN_WIDTH_MAX_CSS = 6.0f
const val HIGHLIGHTER_WIDTH_MIN_CSS = 4.0f
const val HIGHLIGHTER_WIDTH_MAX_CSS = 28.0f
const val PRESSURE_SENSITIVITY_MIN = 0.0f
const val PRESSURE_SENSITIVITY_MAX = 1.5f
const val MIN_CONTACT_PRESSURE_MIN = 0.0f
const val MIN_CONTACT_PRESSURE_MAX = 0.50f
const val TAIL_TRIM_RATIO_MIN = 0.0f
const val TAIL_TRIM_RATIO_MAX = 0.70f

@Composable
fun AnnotationToolbar(
    activeTool: AnnotationTool,
    penWidthCss: Float = 1.3f,
    highlighterWidthCss: Float = 12f,
    isWidthSliderOpen: Boolean = false,
    widthSliderTool: AnnotationTool = AnnotationTool.PEN,
    isPressureSettingsOpen: Boolean = false,
    pressureSensitivity: Float = DEFAULT_PRESSURE_SENSITIVITY,
    minContactPressure: Float = DEFAULT_MIN_CONTACT_PRESSURE,
    tailTrimRatio: Float = DEFAULT_TAIL_TRIM_RATIO,
    canUndo: Boolean = false,
    isInkVisible: Boolean = true,
    onSelectTool: (AnnotationTool) -> Unit,
    onCyclePenWidth: () -> Unit = {},
    onOpenWidthSlider: (AnnotationTool) -> Unit = {},
    onCloseWidthSlider: () -> Unit = {},
    onPenWidthChange: (Float) -> Unit = {},
    onHighlighterWidthChange: (Float) -> Unit = {},
    onTogglePressureSettings: () -> Unit = {},
    onClosePressureSettings: () -> Unit = {},
    onPressureSensitivityChange: (Float) -> Unit = {},
    onMinContactPressureChange: (Float) -> Unit = {},
    onTailTrimRatioChange: (Float) -> Unit = {},
    onUndo: () -> Unit,
    onToggleInkVisibility: () -> Unit,
    onClearPage: () -> Unit,
    onClose: () -> Unit,
    onHideToolbar: () -> Unit = {},
    onDragStateChanged: (Boolean) -> Unit = {},
    onInteractiveBoundsChanged: (windowRects: List<Rect>, localRects: List<Rect>) -> Unit = { _, _ -> },
    isPassthroughMode: Boolean = false,
    onTogglePassthrough: () -> Unit = {},
    onManagePassthroughSites: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val topMarginPx = with(density) { 12.dp.toPx() }
    val edgePaddingPx = with(density) { 8.dp.toPx() }
    val sliderGapPx = with(density) { 8.dp.toPx() }
    val trashHitRadiusPx = with(density) { 68.dp.toPx() }
    val dragHandleCenterOffsetPx = with(density) { 20.dp.toPx() }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var toolbarSize by remember { mutableStateOf(IntSize.Zero) }
    var sliderSize by remember { mutableStateOf(IntSize.Zero) }

    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var isOverTrash by remember { mutableStateOf(false) }

    val currentIsSliderOpen by rememberUpdatedState(isWidthSliderOpen)
    val currentOnCloseSlider by rememberUpdatedState(onCloseWidthSlider)
    val currentIsPressureSettingsOpen by rememberUpdatedState(isPressureSettingsOpen)
    val currentOnClosePressureSettings by rememberUpdatedState(onClosePressureSettings)
    val currentOnDragStateChanged by rememberUpdatedState(onDragStateChanged)
    val currentOnHideToolbar by rememberUpdatedState(onHideToolbar)

    var toolbarWindowRect by remember { mutableStateOf<Rect?>(null) }
    var toolbarLocalRect by remember { mutableStateOf<Rect?>(null) }
    var sliderWindowRect by remember { mutableStateOf<Rect?>(null) }
    var sliderLocalRect by remember { mutableStateOf<Rect?>(null) }
    val isPopoverOpen = isWidthSliderOpen || isPressureSettingsOpen

    fun publishBounds() {
        val windowList = buildList {
            toolbarWindowRect?.let { add(it) }
            if (isPopoverOpen) sliderWindowRect?.let { add(it) }
        }
        val localList = buildList {
            toolbarLocalRect?.let { add(it) }
            if (isPopoverOpen) sliderLocalRect?.let { add(it) }
        }
        onInteractiveBoundsChanged(windowList, localList)
    }

    LaunchedEffect(isPopoverOpen) {
        if (!isPopoverOpen) {
            sliderWindowRect = null
            sliderLocalRect = null
            publishBounds()
        }
    }

    fun clampOffsets(rawX: Float, rawY: Float): Pair<Float, Float> {
        if (containerSize.width <= 0 || containerSize.height <= 0 ||
            toolbarSize.width <= 0 || toolbarSize.height <= 0
        ) {
            return rawX to rawY
        }
        val defaultX = (containerSize.width - toolbarSize.width) / 2f
        val defaultY = topMarginPx
        val minX = edgePaddingPx - defaultX
        val maxX = (containerSize.width - edgePaddingPx - toolbarSize.width) - defaultX
        val minY = edgePaddingPx - defaultY
        val maxY = (containerSize.height - edgePaddingPx - toolbarSize.height) - defaultY

        val clampedX = if (maxX >= minX) rawX.coerceIn(minX, maxX) else 0f
        val clampedY = if (maxY >= minY) rawY.coerceIn(minY, maxY) else 0f
        return clampedX to clampedY
    }

    fun isToolbarOverTrash(curOffsetX: Float, curOffsetY: Float): Boolean {
        if (containerSize.width <= 0 || containerSize.height <= 0 ||
            toolbarSize.width <= 0 || toolbarSize.height <= 0
        ) {
            return false
        }
        val defaultX = (containerSize.width - toolbarSize.width) / 2f
        val defaultY = topMarginPx
        val toolbarLeft = defaultX + curOffsetX
        val toolbarCenterX = toolbarLeft + toolbarSize.width / 2f
        val toolbarCenterY = defaultY + curOffsetY + toolbarSize.height / 2f
        val handleCenterX = toolbarLeft + dragHandleCenterOffsetPx

        val trashCenterX = containerSize.width / 2f
        val trashCenterY = containerSize.height / 2f

        val distCenter = hypot(toolbarCenterX - trashCenterX, toolbarCenterY - trashCenterY)
        val distHandle = hypot(handleCenterX - trashCenterX, toolbarCenterY - trashCenterY)
        return distCenter <= trashHitRadiusPx || distHandle <= trashHitRadiusPx
    }

    val pillShape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it },
    ) {
        // Floating center trash drop target shown while dragging the toolbar
        if (isDragging) {
            val trashSize = if (isOverTrash) 72.dp else 64.dp
            val trashBg = if (isOverTrash) ToolbarInk else ToolbarSurface
            val trashBorder = if (isOverTrash) ToolbarInk else Color(0xFFB0B0B0)
            val trashTint = if (isOverTrash) Color.White else ToolbarMutedInk

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(trashSize)
                    .clip(CircleShape)
                    .background(trashBg)
                    .border(if (isOverTrash) 2.dp else 1.5.dp, trashBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Drop here to hide toolbar",
                    tint = trashTint,
                    modifier = Modifier.size(if (isOverTrash) 30.dp else 28.dp),
                )
            }
        }

        // Draggable floating toolbar pill
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .onSizeChanged { toolbarSize = it }
                .onGloballyPositioned { coords ->
                    val wb = coords.boundsInWindow()
                    val lb = coords.boundsInRoot()
                    toolbarWindowRect = Rect(
                        wb.left.toInt(),
                        wb.top.toInt(),
                        wb.right.toInt(),
                        wb.bottom.toInt(),
                    )
                    toolbarLocalRect = Rect(
                        lb.left.toInt(),
                        lb.top.toInt(),
                        lb.right.toInt(),
                        lb.bottom.toInt(),
                    )
                    publishBounds()
                }
                .clip(pillShape)
                .background(ToolbarSurface)
                .border(1.dp, ToolbarBorder, pillShape)
                .padding(start = 2.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Drag handle
            Box(
                modifier = Modifier
                    .width(26.dp)
                    .height(36.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = {
                                if (currentIsSliderOpen) currentOnCloseSlider()
                                if (currentIsPressureSettingsOpen) currentOnClosePressureSettings()
                                isDragging = true
                                isOverTrash = false
                                currentOnDragStateChanged(true)
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val (nx, ny) = clampOffsets(
                                    offsetX + dragAmount.x,
                                    offsetY + dragAmount.y,
                                )
                                offsetX = nx
                                offsetY = ny
                                isOverTrash = isToolbarOverTrash(nx, ny)
                            },
                            onDragEnd = {
                                val shouldHide = isOverTrash
                                isDragging = false
                                isOverTrash = false
                                currentOnDragStateChanged(false)
                                if (shouldHide) {
                                    offsetX = 0f
                                    offsetY = 0f
                                    currentOnHideToolbar()
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                                isOverTrash = false
                                currentOnDragStateChanged(false)
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.DragIndicator,
                    contentDescription = "Drag toolbar",
                    tint = ToolbarMutedInk,
                    modifier = Modifier.size(18.dp),
                )
            }

            if (isPassthroughMode) {
                PenToolButton(
                    selected = activeTool == AnnotationTool.PEN,
                    penWidthCss = penWidthCss,
                    onClick = {
                        if (activeTool == AnnotationTool.PEN) {
                            onCyclePenWidth()
                        } else {
                            onSelectTool(AnnotationTool.PEN)
                        }
                    },
                    onLongClick = {
                        onSelectTool(AnnotationTool.PEN)
                        onOpenWidthSlider(AnnotationTool.PEN)
                    },
                )

                ToolbarIconButton(
                    icon = Icons.Outlined.AutoFixHigh,
                    contentDescription = "Eraser",
                    selected = activeTool == AnnotationTool.ERASER,
                    onClick = { onSelectTool(AnnotationTool.ERASER) },
                )

                ToolbarDivider()

                ToolbarIconButton(
                    icon = Icons.Outlined.TouchApp,
                    contentDescription = "Site passthrough on",
                    selected = true,
                    onClick = onTogglePassthrough,
                )

                ToolbarIconButton(
                    icon = Icons.Outlined.Settings,
                    contentDescription = "Pressure settings",
                    selected = isPressureSettingsOpen,
                    onClick = onTogglePressureSettings,
                )

                ToolbarIconButton(
                    icon = Icons.Outlined.Tune,
                    contentDescription = "Configure passthrough sites",
                    onClick = onManagePassthroughSites,
                )

                ToolbarIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Done",
                    onClick = onClose,
                )
            } else {
                PenToolButton(
                    selected = activeTool == AnnotationTool.PEN,
                    penWidthCss = penWidthCss,
                    onClick = {
                        if (activeTool == AnnotationTool.PEN) {
                            onCyclePenWidth()
                        } else {
                            onSelectTool(AnnotationTool.PEN)
                        }
                    },
                    onLongClick = {
                        onSelectTool(AnnotationTool.PEN)
                        onOpenWidthSlider(AnnotationTool.PEN)
                    },
                )

                ToolbarIconButton(
                    icon = Icons.Outlined.BorderColor,
                    contentDescription = "Highlighter",
                    selected = activeTool == AnnotationTool.HIGHLIGHTER,
                    onClick = { onSelectTool(AnnotationTool.HIGHLIGHTER) },
                    onLongClick = {
                        onSelectTool(AnnotationTool.HIGHLIGHTER)
                        onOpenWidthSlider(AnnotationTool.HIGHLIGHTER)
                    },
                )

                ToolbarIconButton(
                    icon = Icons.Outlined.AutoFixHigh,
                    contentDescription = "Eraser",
                    selected = activeTool == AnnotationTool.ERASER,
                    onClick = { onSelectTool(AnnotationTool.ERASER) },
                )

                ToolbarDivider()

                ToolbarIconButton(
                    icon = Icons.AutoMirrored.Outlined.Undo,
                    contentDescription = "Undo",
                    enabled = canUndo,
                    onClick = onUndo,
                )

                ToolbarIconButton(
                    icon = if (isInkVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                    contentDescription = if (isInkVisible) "Hide ink" else "Show ink",
                    onClick = onToggleInkVisibility,
                )

                ToolbarIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "Clear page",
                    onClick = onClearPage,
                )

                ToolbarIconButton(
                    icon = Icons.Outlined.Settings,
                    contentDescription = "Pressure settings",
                    selected = isPressureSettingsOpen,
                    onClick = onTogglePressureSettings,
                )

                ToolbarIconButton(
                    icon = Icons.Outlined.TouchApp,
                    contentDescription = "Enable site passthrough",
                    selected = false,
                    onClick = onTogglePassthrough,
                )

                ToolbarIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Done",
                    onClick = onClose,
                )
            }
        }

        // Popover card (stroke width slider or pressure settings) below or above the toolbar pill
        if (isPopoverOpen && !isDragging) {
            val toolbarTopY = topMarginPx + offsetY
            val toolbarBottomY = toolbarTopY + toolbarSize.height
            val showAbove = containerSize.height > 0 &&
                (toolbarBottomY + sliderGapPx + sliderSize.height + edgePaddingPx > containerSize.height)
            val sliderY = if (showAbove) {
                (toolbarTopY - sliderGapPx - sliderSize.height).coerceAtLeast(edgePaddingPx)
            } else {
                toolbarBottomY + sliderGapPx
            }
            val sliderDefaultX = if (containerSize.width > 0 && sliderSize.width > 0) {
                (containerSize.width - sliderSize.width) / 2f
            } else {
                0f
            }
            val sliderOffsetX = if (containerSize.width > 0 && sliderSize.width > 0) {
                val minSX = edgePaddingPx - sliderDefaultX
                val maxSX = (containerSize.width - edgePaddingPx - sliderSize.width) - sliderDefaultX
                if (maxSX >= minSX) offsetX.coerceIn(minSX, maxSX) else 0f
            } else {
                offsetX
            }

            val popoverModifier = Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(sliderOffsetX.roundToInt(), sliderY.roundToInt()) }
                .onSizeChanged { sliderSize = it }
                .onGloballyPositioned { coords ->
                    val wb = coords.boundsInWindow()
                    val lb = coords.boundsInRoot()
                    sliderWindowRect = Rect(
                        wb.left.toInt(),
                        wb.top.toInt(),
                        wb.right.toInt(),
                        wb.bottom.toInt(),
                    )
                    sliderLocalRect = Rect(
                        lb.left.toInt(),
                        lb.top.toInt(),
                        lb.right.toInt(),
                        lb.bottom.toInt(),
                    )
                    publishBounds()
                }

            if (isPressureSettingsOpen) {
                PressureSettingsCard(
                    pressureSensitivity = pressureSensitivity,
                    minContactPressure = minContactPressure,
                    tailTrimRatio = tailTrimRatio,
                    onPressureSensitivityChange = onPressureSensitivityChange,
                    onMinContactPressureChange = onMinContactPressureChange,
                    onTailTrimRatioChange = onTailTrimRatioChange,
                    onClose = onClosePressureSettings,
                    modifier = popoverModifier,
                )
            } else if (isWidthSliderOpen) {
                val isHighlighter = widthSliderTool == AnnotationTool.HIGHLIGHTER
                val currentWidth = if (isHighlighter) highlighterWidthCss else penWidthCss
                val minWidth = if (isHighlighter) HIGHLIGHTER_WIDTH_MIN_CSS else PEN_WIDTH_MIN_CSS
                val maxWidth = if (isHighlighter) HIGHLIGHTER_WIDTH_MAX_CSS else PEN_WIDTH_MAX_CSS

                StrokeWidthSliderCard(
                    widthCss = currentWidth,
                    minWidthCss = minWidth,
                    maxWidthCss = maxWidth,
                    isHighlighter = isHighlighter,
                    onWidthChange = { newWidth ->
                        if (isHighlighter) {
                            onHighlighterWidthChange(newWidth)
                        } else {
                            onPenWidthChange(newWidth)
                        }
                    },
                    onClose = onCloseWidthSlider,
                    modifier = popoverModifier,
                )
            }
        }
    }
}

@Composable
private fun ToolbarDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .width(1.dp)
            .height(22.dp)
            .background(ToolbarBorder)
    )
}

@Composable
private fun StrokeWidthSliderCard(
    widthCss: Float,
    minWidthCss: Float,
    maxWidthCss: Float,
    isHighlighter: Boolean,
    onWidthChange: (Float) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(18.dp)
    val fraction = ((widthCss - minWidthCss) / (maxWidthCss - minWidthCss)).coerceIn(0f, 1f)
    val previewDotDp = if (isHighlighter) {
        (6f + fraction * 12f).dp
    } else {
        (2.5f + fraction * 11.5f).dp
    }
    val previewColor = if (isHighlighter) Color(0xFF888888) else ToolbarInk

    Row(
        modifier = modifier
            .width(248.dp)
            .clip(cardShape)
            .background(ToolbarSurface)
            .border(1.dp, ToolbarBorder, cardShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.size(22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(previewDotDp)
                    .clip(CircleShape)
                    .background(previewColor)
            )
        }

        Slider(
            value = widthCss.coerceIn(minWidthCss, maxWidthCss),
            onValueChange = { raw ->
                val stepped = (raw * 10f).roundToInt() / 10f
                onWidthChange(stepped.coerceIn(minWidthCss, maxWidthCss))
            },
            valueRange = minWidthCss..maxWidthCss,
            colors = SliderDefaults.colors(
                thumbColor = ToolbarInk,
                activeTrackColor = ToolbarInk,
                inactiveTrackColor = ToolbarBorder,
            ),
            modifier = Modifier.weight(1f),
        )

        Text(
            text = String.format(Locale.US, "%.1f", widthCss),
            fontSize = 12.sp,
            color = ToolbarMutedInk,
        )

        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Close stroke width slider",
                tint = ToolbarMutedInk,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun PressureSettingsCard(
    pressureSensitivity: Float,
    minContactPressure: Float,
    tailTrimRatio: Float,
    onPressureSensitivityChange: (Float) -> Unit,
    onMinContactPressureChange: (Float) -> Unit,
    onTailTrimRatioChange: (Float) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(18.dp)
    val sensitivityPct = (pressureSensitivity.coerceIn(PRESSURE_SENSITIVITY_MIN, PRESSURE_SENSITIVITY_MAX) * 100f)
        .roundToInt()
    val cutoffPct = (minContactPressure.coerceIn(MIN_CONTACT_PRESSURE_MIN, MIN_CONTACT_PRESSURE_MAX) * 100f)
        .roundToInt()
    val tailTrimPct = (tailTrimRatio.coerceIn(TAIL_TRIM_RATIO_MIN, TAIL_TRIM_RATIO_MAX) * 100f)
        .roundToInt()

    Column(
        modifier = modifier
            .width(268.dp)
            .clip(cardShape)
            .background(ToolbarSurface)
            .border(1.dp, ToolbarBorder, cardShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Pressure",
                fontSize = 13.sp,
                color = ToolbarInk,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close pressure settings",
                    tint = ToolbarMutedInk,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Sensitivity",
                fontSize = 12.sp,
                color = ToolbarInk,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (sensitivityPct == 0) "Off" else "$sensitivityPct%",
                fontSize = 12.sp,
                color = ToolbarMutedInk,
            )
        }

        Slider(
            value = pressureSensitivity.coerceIn(PRESSURE_SENSITIVITY_MIN, PRESSURE_SENSITIVITY_MAX),
            onValueChange = { raw ->
                val stepped = (raw * 10f).roundToInt() / 10f
                onPressureSensitivityChange(
                    stepped.coerceIn(PRESSURE_SENSITIVITY_MIN, PRESSURE_SENSITIVITY_MAX)
                )
            },
            valueRange = PRESSURE_SENSITIVITY_MIN..PRESSURE_SENSITIVITY_MAX,
            colors = SliderDefaults.colors(
                thumbColor = ToolbarInk,
                activeTrackColor = ToolbarInk,
                inactiveTrackColor = ToolbarBorder,
            ),
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Tail trim",
                fontSize = 12.sp,
                color = ToolbarInk,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (tailTrimPct == 0) "Off" else "$tailTrimPct%",
                fontSize = 12.sp,
                color = ToolbarMutedInk,
            )
        }

        Slider(
            value = tailTrimRatio.coerceIn(TAIL_TRIM_RATIO_MIN, TAIL_TRIM_RATIO_MAX),
            onValueChange = { raw ->
                val stepped = (raw * 20f).roundToInt() / 20f
                onTailTrimRatioChange(
                    stepped.coerceIn(TAIL_TRIM_RATIO_MIN, TAIL_TRIM_RATIO_MAX)
                )
            },
            valueRange = TAIL_TRIM_RATIO_MIN..TAIL_TRIM_RATIO_MAX,
            colors = SliderDefaults.colors(
                thumbColor = ToolbarInk,
                activeTrackColor = ToolbarInk,
                inactiveTrackColor = ToolbarBorder,
            ),
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Lift cutoff",
                fontSize = 12.sp,
                color = ToolbarInk,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (cutoffPct == 0) "Off" else "$cutoffPct%",
                fontSize = 12.sp,
                color = ToolbarMutedInk,
            )
        }

        Slider(
            value = minContactPressure.coerceIn(MIN_CONTACT_PRESSURE_MIN, MIN_CONTACT_PRESSURE_MAX),
            onValueChange = { raw ->
                val stepped = (raw * 100f).roundToInt() / 100f
                onMinContactPressureChange(
                    stepped.coerceIn(MIN_CONTACT_PRESSURE_MIN, MIN_CONTACT_PRESSURE_MAX)
                )
            },
            valueRange = MIN_CONTACT_PRESSURE_MIN..MIN_CONTACT_PRESSURE_MAX,
            colors = SliderDefaults.colors(
                thumbColor = ToolbarInk,
                activeTrackColor = ToolbarInk,
                inactiveTrackColor = ToolbarBorder,
            ),
        )

        Text(
            text = "Tail trim snips lift-off flicks; lift cutoff splits grazes",
            fontSize = 11.sp,
            color = ToolbarMutedInk,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PenToolButton(
    selected: Boolean,
    penWidthCss: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val bg = if (selected) ToolbarInk else Color.Transparent
    val fg = if (selected) Color.White else ToolbarInk
    val fraction = ((penWidthCss - PEN_WIDTH_MIN_CSS) / (PEN_WIDTH_MAX_CSS - PEN_WIDTH_MIN_CSS))
        .coerceIn(0f, 1f)
    val dotSize = (2.5f + fraction * 5.5f).dp

    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(bg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = "Pen",
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(fg)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val bg = if (selected) ToolbarInk else Color.Transparent
    val tint = when {
        selected -> Color.White
        enabled -> ToolbarInk
        else -> ToolbarDisabledInk
    }

    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    } else {
        Modifier.clickable(enabled = enabled, onClick = onClick)
    }

    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(bg)
            .then(clickModifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}
