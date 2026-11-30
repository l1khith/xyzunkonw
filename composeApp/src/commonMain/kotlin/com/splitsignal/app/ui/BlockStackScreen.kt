package com.splitsignal.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.splitsignal.core.domain.ActivePiece
import com.splitsignal.core.domain.BlockStackEngine
import com.splitsignal.core.domain.BlockStackGameState
import com.splitsignal.core.domain.ProgressionState
import com.splitsignal.core.domain.SolveRewardBreakdown
import com.splitsignal.core.domain.TetrominoType

/**
 * Minimalist Linear-dark Block Stack screen with endless flow-state mechanics:
 * - 10x20 well with 1.dp hairline border (`#101114` surface on `#08090A` canvas)
 * - Tabular (`tnum`) Combo Pill (`2x STREAK` .. `8x STREAK`) in `#26B57B`
 * - Danger-zone `#E5484D` border tint & pulsing badge when stacked to row >= 15
 * - Zero-latency 1-tap `Play Again` Peak-End overlay (`#5E6AD2`) + Space/Enter restart
 */
@Composable
fun BlockStackScreen(
    state: BlockStackGameState,
    progression: ProgressionState,
    reward: SolveRewardBreakdown?,
    roomCode: String?,
    widthSizeClass: WindowWidthSizeClass,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onRotate: () -> Unit,
    onSoftDrop: () -> Unit,
    onHardDrop: () -> Unit,
    onPlayAgain: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val pulseTransition = rememberInfiniteTransition(label = "dangerPulse")
    val dangerPulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dangerAlpha",
    )

    val wellBorderColor by animateColorAsState(
        targetValue = when {
            state.isDangerZone -> SplitSignalColors.AccentCrimson.copy(alpha = 0.78f)
            state.isQuadClear || state.comboStreak >= 2 -> SplitSignalColors.AccentEmerald.copy(alpha = 0.65f)
            else -> SplitSignalColors.BorderSubtle
        },
        animationSpec = tween(durationMillis = 200),
        label = "wellBorder",
    )

    val maxContentWidth = if (widthSizeClass == WindowWidthSizeClass.Expanded) 680.dp else 460.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SplitSignalColors.BgCanvas)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                if (state.isGameOver) {
                    if (event.key == Key.Spacebar || event.key == Key.Enter) {
                        onPlayAgain()
                        return@onKeyEvent true
                    }
                    return@onKeyEvent false
                }
                when (event.key) {
                    Key.DirectionLeft, Key.A -> { onMoveLeft(); true }
                    Key.DirectionRight, Key.D -> { onMoveRight(); true }
                    Key.DirectionUp, Key.W -> { onRotate(); true }
                    Key.DirectionDown, Key.S -> { onSoftDrop(); true }
                    Key.Spacebar -> { onHardDrop(); true }
                    else -> false
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = maxContentWidth)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top bar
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
                            text = if (state.isRace && roomCode != null) "BLOCK STACK · $roomCode" else "BLOCK STACK",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.5.sp,
                            ),
                            color = SplitSignalColors.TextPrimary,
                        )
                        Text(
                            text = "${state.linesCleared} lines · ${state.dropIntervalMs}ms",
                            style = LinearTextStyles.TabularLabel.copy(fontSize = 11.sp),
                            color = SplitSignalColors.TextSecondary,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedVisibility(
                        visible = state.comboStreak >= 2,
                        enter = fadeIn(tween(140)),
                        exit = fadeOut(tween(140)),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(SplitSignalColors.AccentEmerald.copy(alpha = 0.16f))
                                .border(1.dp, SplitSignalColors.AccentEmerald, RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "${state.comboStreak}x STREAK",
                                style = LinearTextStyles.TabularLabel.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = SplitSignalColors.AccentEmerald,
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = state.isDangerZone,
                        enter = fadeIn(tween(140)),
                        exit = fadeOut(tween(140)),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(SplitSignalColors.AccentCrimson.copy(alpha = 0.18f * dangerPulseAlpha))
                                .border(
                                    1.dp,
                                    SplitSignalColors.AccentCrimson.copy(alpha = dangerPulseAlpha),
                                    RoundedCornerShape(999.dp),
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "DANGER",
                                style = LinearTextStyles.TabularLabel.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = SplitSignalColors.AccentCrimson,
                            )
                        }
                    }
                }
            }

            // Metrics strip + Next Preview
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SplitSignalColors.SurfaceCard)
                    .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MetricReadout(label = "SCORE", value = state.score.toString())
                MetricReadout(label = "BEST STREAK", value = "${state.bestCombo}x")
                MetricReadout(label = "TIME", value = "${state.elapsedSeconds}s")
                NextPiecePreview(pieceType = state.nextQueue.firstOrNull())
            }

            // Opponent banner in 1v1 mode
            val opp = state.opponentProgress
            if (state.isRace && opp != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SplitSignalColors.SurfaceTile)
                        .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "OPPONENT",
                        style = MaterialTheme.typography.labelSmall,
                        color = SplitSignalColors.TextSecondary,
                    )
                    Text(
                        text = "${opp.score} pts · ${if (opp.finished) "Topped Out" else "Active"}",
                        style = LinearTextStyles.TabularLabel,
                        color = SplitSignalColors.TextPrimary,
                    )
                }
            }

            // 10x20 Block Stack Well
            Box(
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(0.5f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SplitSignalColors.SurfaceCard)
                    .border(1.dp, wellBorderColor, RoundedCornerShape(12.dp))
                    .padding(4.dp),
            ) {
                BlockStackWellCanvas(
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Touch Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ControlButton(
                    icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = "Move Left",
                    onClick = onMoveLeft,
                    modifier = Modifier.weight(1f),
                )
                ControlButton(
                    icon = Icons.Rounded.RotateRight,
                    contentDescription = "Rotate",
                    onClick = onRotate,
                    modifier = Modifier.weight(1f),
                )
                ControlButton(
                    icon = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Soft Drop",
                    onClick = onSoftDrop,
                    modifier = Modifier.weight(1f),
                )
                ControlButton(
                    icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = "Move Right",
                    onClick = onMoveRight,
                    modifier = Modifier.weight(1f),
                )
                ControlButton(
                    icon = Icons.Rounded.VerticalAlignBottom,
                    contentDescription = "Hard Drop",
                    onClick = onHardDrop,
                    accent = true,
                    modifier = Modifier.weight(1.15f),
                )
            }
        }

        // Peak-End Zero-Latency Game Over Overlay
        if (state.isGameOver) {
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
                        text = if (state.isRace) "DUEL COMPLETE" else "RUN COMPLETE",
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                        color = SplitSignalColors.TextSecondary,
                    )
                    Text(
                        text = "${state.score}",
                        style = LinearTextStyles.TabularDigit.copy(fontSize = 36.sp),
                        color = SplitSignalColors.TextPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        MetricReadout(label = "LINES", value = state.linesCleared.toString())
                        MetricReadout(label = "MAX STREAK", value = "${state.bestCombo}x")
                        val eloStr = reward?.eloDelta?.let { if (it >= 0) "+$it" else "$it" } ?: "+${progression.elo}"
                        MetricReadout(label = if (reward != null) "ELO DELTA" else "ELO", value = eloStr)
                    }
                    Button(
                        onClick = onPlayAgain,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SplitSignalColors.AccentIndigo,
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text(
                            text = "Play Again",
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
private fun MetricReadout(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = SplitSignalColors.TextMuted,
        )
        Text(
            text = value,
            style = LinearTextStyles.TabularDigit.copy(fontSize = 16.sp),
            color = SplitSignalColors.TextPrimary,
        )
    }
}

@Composable
private fun NextPiecePreview(pieceType: TetrominoType?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "NEXT",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = SplitSignalColors.TextMuted,
        )
        Canvas(modifier = Modifier.size(34.dp)) {
            if (pieceType != null) {
                val cells = ActivePiece.shapeOffsets(pieceType, 0)
                val cellSize = size.minDimension / 4f
                val color = blockColorForIndex(pieceType.colorIndex)
                for ((cx, cy) in cells) {
                    val drawY = (3 - cy) * cellSize
                    val drawX = cx * cellSize
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(drawX + 1f, drawY + 1f),
                        size = Size(cellSize - 2f, cellSize - 2f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (accent) SplitSignalColors.AccentIndigo else SplitSignalColors.SurfaceCard)
            .border(
                1.dp,
                if (accent) SplitSignalColors.AccentIndigo else SplitSignalColors.BorderSubtle,
                RoundedCornerShape(10.dp),
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (accent) Color.White else SplitSignalColors.TextPrimary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun BlockStackWellCanvas(
    state: BlockStackGameState,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val cols = BlockStackEngine.WELL_WIDTH
        val rows = BlockStackEngine.WELL_HEIGHT
        val cellW = size.width / cols
        val cellH = size.height / rows

        // Subtle hairline grid
        val gridLineColor = Color(0x0DFFFFFF)
        for (c in 1 until cols) {
            val x = c * cellW
            drawLine(gridLineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
        }
        for (r in 1 until rows) {
            val y = r * cellH
            drawLine(gridLineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }

        // Danger-zone threshold line (row 15 from bottom -> top 5 rows)
        val dangerY = (rows - BlockStackEngine.DANGER_ZONE_ROW) * cellH
        drawLine(
            color = SplitSignalColors.AccentCrimson.copy(alpha = if (state.isDangerZone) 0.55f else 0.16f),
            start = Offset(0f, dangerY),
            end = Offset(size.width, dangerY),
            strokeWidth = 1.5f,
        )

        // Locked cells
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val colorIdx = state.cellAt(c, r)
                if (colorIdx != 0) {
                    val drawRow = rows - 1 - r
                    drawRoundRect(
                        color = blockColorForIndex(colorIdx),
                        topLeft = Offset(c * cellW + 1.5f, drawRow * cellH + 1.5f),
                        size = Size(cellW - 3f, cellH - 3f),
                        cornerRadius = CornerRadius(4f, 4f),
                    )
                }
            }
        }

        // Ghost piece
        val active = state.activePiece
        if (active != null) {
            val ghostCells = active.copy(row = state.ghostRow).cells()
            val ghostColor = blockColorForIndex(active.type.colorIndex).copy(alpha = 0.25f)
            for (pt in ghostCells) {
                if (pt.col in 0 until cols && pt.row in 0 until rows) {
                    val drawRow = rows - 1 - pt.row
                    drawRoundRect(
                        color = ghostColor,
                        topLeft = Offset(pt.col * cellW + 2f, drawRow * cellH + 2f),
                        size = Size(cellW - 4f, cellH - 4f),
                        cornerRadius = CornerRadius(4f, 4f),
                        style = Stroke(width = 1.5f),
                    )
                }
            }

            // Active piece
            val activeColor = blockColorForIndex(active.type.colorIndex)
            for (pt in active.cells()) {
                if (pt.col in 0 until cols && pt.row in 0 until rows) {
                    val drawRow = rows - 1 - pt.row
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(pt.col * cellW + 1.5f, drawRow * cellH + 1.5f),
                        size = Size(cellW - 3f, cellH - 3f),
                        cornerRadius = CornerRadius(4f, 4f),
                    )
                }
            }
        }
    }
}

private fun blockColorForIndex(index: Int): Color = when (index) {
    1 -> Color(0xFF5E6AD2) // I - Indigo
    2 -> Color(0xFFF7F8F8) // O - Monochrome White
    3 -> Color(0xFF8A8F98) // T - Slate
    4 -> Color(0xFF26B57B) // S - Emerald
    5 -> Color(0xFFE5484D) // Z - Crimson
    6 -> Color(0xFF7A85E0) // J - Soft Indigo
    7 -> Color(0xFFFF9F1C) // L - Amber
    else -> Color(0xFF555A64) // Garbage - Muted Gray
}
