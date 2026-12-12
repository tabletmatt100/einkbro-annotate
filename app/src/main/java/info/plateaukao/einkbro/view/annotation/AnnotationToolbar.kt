package info.plateaukao.einkbro.view.annotation

import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import info.plateaukao.einkbro.annotation.AnnotationTool

private val ToolbarSurface = Color(0xFFF4F4F4)
private val ToolbarBorder = Color(0xFFD4D4D4)
private val ToolbarInk = Color(0xFF111111)
private val ToolbarDisabledInk = Color(0xFF9E9E9E)

@Composable
fun AnnotationToolbar(
    activeTool: AnnotationTool,
    penWidthIndex: Int = 1,
    canUndo: Boolean = false,
    isInkVisible: Boolean = true,
    onSelectTool: (AnnotationTool) -> Unit,
    onCyclePenWidth: () -> Unit = {},
    onUndo: () -> Unit,
    onToggleInkVisibility: () -> Unit,
    onClearPage: () -> Unit,
    onClose: () -> Unit,
    onBoundsChanged: (Rect) -> Unit = {},
    isPassthroughMode: Boolean = false,
    onTogglePassthrough: () -> Unit = {},
    onManagePassthroughSites: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val pillShape = RoundedCornerShape(24.dp)

    Row(
        modifier = modifier
            .onGloballyPositioned { coords ->
                val bounds = coords.boundsInWindow()
                onBoundsChanged(
                    Rect(
                        bounds.left.toInt(),
                        bounds.top.toInt(),
                        bounds.right.toInt(),
                        bounds.bottom.toInt(),
                    )
                )
            }
            .clip(pillShape)
            .background(ToolbarSurface)
            .border(1.dp, ToolbarBorder, pillShape)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (isPassthroughMode) {
            PenToolButton(
                selected = activeTool == AnnotationTool.PEN,
                widthIndex = penWidthIndex,
                onClick = {
                    if (activeTool == AnnotationTool.PEN) {
                        onCyclePenWidth()
                    } else {
                        onSelectTool(AnnotationTool.PEN)
                    }
                },
            )

            ToolbarIconButton(
                icon = Icons.Outlined.AutoFixHigh,
                contentDescription = "Eraser",
                selected = activeTool == AnnotationTool.ERASER,
                onClick = { onSelectTool(AnnotationTool.ERASER) },
            )

            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .width(1.dp)
                    .height(22.dp)
                    .background(ToolbarBorder)
            )

            ToolbarIconButton(
                icon = Icons.Outlined.TouchApp,
                contentDescription = "Site passthrough on",
                selected = true,
                onClick = onTogglePassthrough,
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
                widthIndex = penWidthIndex,
                onClick = {
                    if (activeTool == AnnotationTool.PEN) {
                        onCyclePenWidth()
                    } else {
                        onSelectTool(AnnotationTool.PEN)
                    }
                },
            )

            ToolbarIconButton(
                icon = Icons.Outlined.BorderColor,
                contentDescription = "Highlighter",
                selected = activeTool == AnnotationTool.HIGHLIGHTER,
                onClick = { onSelectTool(AnnotationTool.HIGHLIGHTER) },
            )

            ToolbarIconButton(
                icon = Icons.Outlined.AutoFixHigh,
                contentDescription = "Eraser",
                selected = activeTool == AnnotationTool.ERASER,
                onClick = { onSelectTool(AnnotationTool.ERASER) },
            )

            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .width(1.dp)
                    .height(22.dp)
                    .background(ToolbarBorder)
            )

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
}

@Composable
private fun PenToolButton(
    selected: Boolean,
    widthIndex: Int,
    onClick: () -> Unit,
) {
    val bg = if (selected) ToolbarInk else Color.Transparent
    val fg = if (selected) Color.White else ToolbarInk
    val dotSize = when (widthIndex.coerceIn(0, 2)) {
        0 -> 3.dp
        1 -> 5.dp
        else -> 7.dp
    }

    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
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

@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = if (selected) ToolbarInk else Color.Transparent
    val tint = when {
        selected -> Color.White
        enabled -> ToolbarInk
        else -> ToolbarDisabledInk
    }

    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick),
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
