package com.splitsignal.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.splitsignal.core.domain.GridFitGameState
import com.splitsignal.core.domain.GridFitPiece
import com.splitsignal.core.domain.ProgressionState
import com.splitsignal.core.domain.SolveRewardBreakdown

/**
 * Minimalist Linear-dark Grid Fit screen with numbered Solo Campaign series (`Level 1..N`),
 * live tabular (`tnum`) par star indicator, interactive polyomino tray, and zero-friction
 * `Level N+1 ->` Peak-End chaining.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GridFitScreen(
    state: GridFitGameState,
    progression: ProgressionState,
    reward: SolveRewardBreakdown?,
    roomCode: String?,
    widthSizeClass: WindowWidthSizeClass,
    onSelectPiece: (Int) -> Unit,
    onPlaceAt: (row: Int, col: Int) -> Unit,
    onRemovePiece: (Int) -> Unit,
    onNextLevel: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxContentWidth = if (widthSizeClass == WindowWidthSizeClass.Expanded) 680.dp else 460.dp
    val parSec = (state.config.targetParMs / 1000L).toInt()
    val projectedStars = when {
        state.elapsedSeconds <= parSec && state.mistakes == 0 -> 3
        state.elapsedSeconds <= parSec -> 2
        else -> 1
    }
    val formattedTime = formatMinSec(state.elapsedSeconds)
    val density = LocalDensity.current
    val fingerOffsetPx = with(density) { 56.dp.toPx() }
    val boardPaddingPx = with(density) { 12.dp.toPx() }
    val cellSpacingPx = with(density) { 4.dp.toPx() }

    var rootBounds by remember { mutableStateOf(Rect.Zero) }
    var boardBounds by remember { mutableStateOf(Rect.Zero) }
    var draggingPiece by remember { mutableStateOf<GridFitPiece?>(null) }
    var dragPointerInRoot by remember { mutableStateOf(Offset.Zero) }

    // Compute snapped (row, col) on the board from the finger-offset preview center
    val hoverPlacement: Pair<Int, Int>? = remember(draggingPiece, dragPointerInRoot, boardBounds, state.gridSize) {
        val piece = draggingPiece ?: return@remember null
        if (boardBounds.isEmpty || state.gridSize <= 0) return@remember null
        val innerLeft = boardBounds.left + boardPaddingPx
        val innerTop = boardBounds.top + boardPaddingPx
        val innerWidth = (boardBounds.width - boardPaddingPx * 2f).coerceAtLeast(1f)
        val cellStep = (innerWidth + cellSpacingPx) / state.gridSize.toFloat()
        val previewCenterX = dragPointerInRoot.x
        val previewCenterY = dragPointerInRoot.y - fingerOffsetPx
        val topLeftX = previewCenterX - (piece.width * cellStep) / 2f
        val topLeftY = previewCenterY - (piece.height * cellStep) / 2f
        val col = ((topLeftX - innerLeft) / cellStep).roundToInt()
        val row = ((topLeftY - innerTop) / cellStep).roundToInt()
        if (row in -1 until state.gridSize && col in -1 until state.gridSize) {
            row to col
        } else {
            null
        }
    }
    val isHoverValid = remember(draggingPiece, hoverPlacement, state) {
        val piece = draggingPiece ?: return@remember false
        val (r, c) = hoverPlacement ?: return@remember false
        state.canPlacePieceAt(piece, r, c)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SplitSignalColors.BgCanvas)
            .onGloballyPositioned { rootBounds = it.boundsInRoot() },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = maxContentWidth)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Series Header: <- Grid Fit · Level 14 | ★ ★ ★ | 00:34
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(SplitSignalColors.SurfaceCard)
                            .border(1.dp, SplitSignalColors.BorderSubtle, CircleShape)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(role = Role.Button, onClick = onExit),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = SplitSignalColors.TextPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Column {
                        Text(
                            text = if (state.isRace && roomCode != null) {
                                "GRID FIT · $roomCode"
                            } else {
                                "GRID FIT · LEVEL ${state.levelNumber}"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.4.sp,
                            ),
                            color = SplitSignalColors.TextPrimary,
                        )
                        Text(
                            text = "${state.gridSize}×${state.gridSize} · Par ${formatMinSec(parSec)}",
                            style = LinearTextStyles.TabularLabel.copy(fontSize = 11.sp),
                            color = SplitSignalColors.TextSecondary,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (star in 1..3) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = if (star <= projectedStars) {
                                    SplitSignalColors.AccentAmber
                                } else {
                                    SplitSignalColors.TextMuted.copy(alpha = 0.4f)
                                },
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(SplitSignalColors.SurfaceCard)
                            .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = formattedTime,
                            style = LinearTextStyles.TabularLabel.copy(fontSize = 12.sp),
                            color = SplitSignalColors.TextPrimary,
                        )
                    }
                }
            }

            // Grid Board
            val previewCells = remember(draggingPiece, hoverPlacement) {
                val piece = draggingPiece ?: return@remember emptySet<Pair<Int, Int>>()
                val (baseR, baseC) = hoverPlacement ?: return@remember emptySet()
                piece.cells.map { (baseR + it.row) to (baseC + it.col) }.toSet()
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { boardBounds = it.boundsInRoot() }
                    .clip(RoundedCornerShape(14.dp))
                    .background(SplitSignalColors.SurfaceCard)
                    .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (r in 0 until state.gridSize) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (c in 0 until state.gridSize) {
                            val ownerId = state.cellOwner(r, c)
                            val ownerPiece = if (ownerId > 0) {
                                state.pieces.firstOrNull { it.id == ownerId }
                            } else null
                            val isAnchor = ownerPiece?.isAnchor == true
                            val isPreviewCell = (r to c) in previewCells
                            val cellColor = when {
                                isPreviewCell && isHoverValid -> SplitSignalColors.AccentEmerald.copy(alpha = 0.28f)
                                isPreviewCell && !isHoverValid -> SplitSignalColors.AccentCrimson.copy(alpha = 0.26f)
                                ownerId == 0 -> SplitSignalColors.BgCanvas
                                isAnchor -> SplitSignalColors.TextMuted
                                else -> pieceColorForId(ownerId)
                            }
                            val cellBorderColor = when {
                                isPreviewCell && isHoverValid -> SplitSignalColors.AccentEmerald
                                isPreviewCell && !isHoverValid -> SplitSignalColors.AccentCrimson
                                ownerId == 0 -> SplitSignalColors.BorderSubtle
                                else -> Color(0x2EFFFFFF)
                            }
                            val cellBorderWidth = if (isPreviewCell) 1.5.dp else 1.dp
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(cellColor)
                                    .border(
                                        cellBorderWidth,
                                        cellBorderColor,
                                        RoundedCornerShape(6.dp),
                                    )
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable {
                                        if (ownerId == 0) {
                                            onPlaceAt(r, c)
                                        } else if (!isAnchor) {
                                            onRemovePiece(ownerId)
                                        }
                                    },
                            )
                        }
                    }
                }
            }

            // Polyomino Tray
            val trayPieces = state.pieces.filter { !it.isAnchor && !it.isPlaced }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SplitSignalColors.SurfaceCard)
                    .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "SHAPES (${trayPieces.size} LEFT)",
                        style = MaterialTheme.typography.labelSmall,
                        color = SplitSignalColors.TextSecondary,
                    )
                    Text(
                        text = "Drag to board or tap cell",
                        style = MaterialTheme.typography.bodySmall,
                        color = SplitSignalColors.TextMuted,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    trayPieces.forEach { piece ->
                        val isSelected = state.selectedPieceId == piece.id
                        val isBeingDragged = draggingPiece?.id == piece.id
                        GridFitTrayPieceTile(
                            piece = piece,
                            selected = isSelected,
                            isDragging = isBeingDragged,
                            onClick = { onSelectPiece(piece.id) },
                            onDragStart = { startInRoot ->
                                draggingPiece = piece
                                dragPointerInRoot = startInRoot
                                if (state.selectedPieceId != piece.id) {
                                    onSelectPiece(piece.id)
                                }
                            },
                            onDrag = { pointerInRoot ->
                                dragPointerInRoot = pointerInRoot
                            },
                            onDragEnd = {
                                val target = hoverPlacement
                                val active = draggingPiece
                                if (active != null && target != null && state.canPlacePieceAt(active, target.first, target.second)) {
                                    onPlaceAt(target.first, target.second)
                                }
                                draggingPiece = null
                            },
                            onDragCancel = {
                                draggingPiece = null
                            },
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(112.dp))
        }

        // Floating finger-offset drag preview
        draggingPiece?.let { piece ->
            val previewCellDp = 22.dp
            val previewCellPx = with(density) { previewCellDp.toPx() }
            val pieceWidthPx = piece.width * previewCellPx
            val pieceHeightPx = piece.height * previewCellPx
            val localX = dragPointerInRoot.x - rootBounds.left - pieceWidthPx / 2f
            val localY = dragPointerInRoot.y - rootBounds.top - fingerOffsetPx - pieceHeightPx / 2f
            val color = pieceColorForId(piece.id)
            Canvas(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(localX.roundToInt(), localY.roundToInt()) }
                    .size(
                        width = previewCellDp * piece.width,
                        height = previewCellDp * piece.height,
                    ),
            ) {
                for (cell in piece.cells) {
                    drawRoundRect(
                        color = color.copy(alpha = 0.92f),
                        topLeft = Offset(cell.col * previewCellPx + 2f, cell.row * previewCellPx + 2f),
                        size = Size(previewCellPx - 4f, previewCellPx - 4f),
                        cornerRadius = CornerRadius(6f, 6f),
                    )
                }
            }
        }

        // Peak-End Next Level Overlay
        if (state.isSolved) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SplitSignalColors.BgCanvas.copy(alpha = 0.86f))
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SplitSignalColors.SurfaceCard)
                        .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(14.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (state.isRace) "DUEL CLEARED" else "LEVEL ${state.levelNumber} CLEARED",
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                        color = SplitSignalColors.AccentEmerald,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (star in 1..3) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = if (star <= state.starsEarned) {
                                    SplitSignalColors.AccentAmber
                                } else {
                                    SplitSignalColors.TextMuted.copy(alpha = 0.35f)
                                },
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("TIME", style = MaterialTheme.typography.labelSmall, color = SplitSignalColors.TextMuted)
                            Text(formattedTime, style = LinearTextStyles.TabularDigit.copy(fontSize = 16.sp), color = SplitSignalColors.TextPrimary)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("MISTAKES", style = MaterialTheme.typography.labelSmall, color = SplitSignalColors.TextMuted)
                            Text("${state.mistakes}", style = LinearTextStyles.TabularDigit.copy(fontSize = 16.sp), color = SplitSignalColors.TextPrimary)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("ELO", style = MaterialTheme.typography.labelSmall, color = SplitSignalColors.TextMuted)
                            val delta = reward?.eloDelta ?: 0
                            Text(
                                text = if (delta >= 0) "+$delta" else "$delta",
                                style = LinearTextStyles.TabularDigit.copy(fontSize = 16.sp),
                                color = SplitSignalColors.AccentEmerald,
                            )
                        }
                    }

                    Button(
                        onClick = onNextLevel,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SplitSignalColors.AccentIndigo,
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text(
                            text = if (state.isRace) "Play Again" else "Level ${state.levelNumber + 1} ->",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    OutlinedButton(
                        onClick = onExit,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SplitSignalColors.BorderSubtle),
                        contentPadding = PaddingValues(vertical = 10.dp),
                    ) {
                        Text(
                            text = "Back to Hub",
                            style = MaterialTheme.typography.labelMedium,
                            color = SplitSignalColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GridFitTrayPieceTile(
    piece: GridFitPiece,
    selected: Boolean,
    isDragging: Boolean,
    onClick: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val color = pieceColorForId(piece.id)
    var tileOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var currentPointerInTile by remember { mutableStateOf(Offset.Zero) }
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnDragCancel by rememberUpdatedState(onDragCancel)

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 56.dp, minHeight = 56.dp)
            .onGloballyPositioned { tileOriginInRoot = it.boundsInRoot().topLeft }
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) SplitSignalColors.SurfaceTileActive else SplitSignalColors.SurfaceTile)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) SplitSignalColors.AccentIndigo else SplitSignalColors.BorderSubtle,
                shape = RoundedCornerShape(12.dp),
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(piece.id) {
                detectDragGestures(
                    onDragStart = { offset ->
                        currentPointerInTile = offset
                        currentOnDragStart(tileOriginInRoot + offset)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentPointerInTile += dragAmount
                        currentOnDrag(tileOriginInRoot + currentPointerInTile)
                    },
                    onDragEnd = { currentOnDragEnd() },
                    onDragCancel = { currentOnDragCancel() },
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val maxDim = maxOf(piece.width, piece.height).coerceAtLeast(1)
        val cellPx = 14.dp
        Canvas(modifier = Modifier.size(cellPx * maxDim)) {
            val step = size.minDimension / maxDim.toFloat()
            val alpha = if (isDragging) 0.35f else 1f
            for (cell in piece.cells) {
                drawRoundRect(
                    color = color.copy(alpha = alpha),
                    topLeft = Offset(cell.col * step + 1.5f, cell.row * step + 1.5f),
                    size = Size(step - 3f, step - 3f),
                    cornerRadius = CornerRadius(3.5f, 3.5f),
                )
            }
        }
    }
}

private fun pieceColorForId(id: Int): Color = when ((id - 1).mod(6)) {
    0 -> Color(0xFF5E6AD2) // Indigo
    1 -> Color(0xFF26B57B) // Emerald
    2 -> Color(0xFFE5E7EB) // Sand/White
    3 -> Color(0xFFFF9F1C) // Amber
    4 -> Color(0xFF7A85E0) // Soft Indigo
    else -> Color(0xFFE5484D) // Crimson
}

private fun formatMinSec(totalSeconds: Int): String {
    val mins = (totalSeconds / 60).coerceAtLeast(0)
    val secs = (totalSeconds % 60).coerceAtLeast(0)
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}
