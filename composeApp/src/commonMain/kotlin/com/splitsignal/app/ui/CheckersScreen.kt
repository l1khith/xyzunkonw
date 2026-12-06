package com.splitsignal.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.splitsignal.core.domain.CheckersEngine
import com.splitsignal.core.domain.CheckersGameState
import com.splitsignal.core.domain.CheckersPiece
import com.splitsignal.core.domain.CheckersSide
import com.splitsignal.core.domain.ProgressionState
import com.splitsignal.core.domain.SolveRewardBreakdown

/**
 * Clean, tactile Compose Multiplatform Checkers screen with 8×8 board,
 * glowing valid move indicators, piece crowned status, and AI turn feedback.
 */
@Composable
fun CheckersScreen(
    state: CheckersGameState,
    progression: ProgressionState,
    reward: SolveRewardBreakdown?,
    widthSizeClass: WindowWidthSizeClass,
    onSelectSquare: (row: Int, col: Int) -> Unit,
    onPlayAgain: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SplitSignalColors.BgCanvas),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header Bar
            CheckersTopBar(
                state = state,
                onExit = onExit,
            )

            // Board Container
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val boardDim = min(maxWidth - 16.dp, maxHeight - 24.dp).coerceIn(280.dp, 560.dp)
                val squareSize = boardDim / CheckersEngine.BOARD_SIZE

                Box(
                    modifier = Modifier
                        .size(boardDim)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SplitSignalColors.SurfaceCard)
                        .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(16.dp))
                        .padding(4.dp),
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        for (r in 0 until CheckersEngine.BOARD_SIZE) {
                            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                for (c in 0 until CheckersEngine.BOARD_SIZE) {
                                    val isDarkSquare = (r + c) % 2 == 1
                                    val piece = state.board[r][c]
                                    val isSelected = state.selectedSquare?.first == r && state.selectedSquare?.second == c
                                    val isValidDestination = state.validDestinations.any { it.first == r && it.second == c }
                                    val isLastMoveSquare = state.lastMove?.let {
                                        (it.fromRow == r && it.fromCol == c) || (it.toRow == r && it.toCol == c)
                                    } ?: false

                                    CheckersSquareView(
                                        row = r,
                                        col = c,
                                        piece = piece,
                                        isDarkSquare = isDarkSquare,
                                        isSelected = isSelected,
                                        isValidDestination = isValidDestination,
                                        isLastMove = isLastMoveSquare,
                                        onClick = { onSelectSquare(r, c) },
                                        modifier = Modifier.weight(1f).aspectRatio(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Turn & Pieces Status Row
            CheckersBottomStatusBar(state = state)
        }

        // Victory / Game Finished Overlay
        if (state.isFinished && reward != null) {
            CognitiveRewardOverlay(
                reward = reward,
                progression = progression,
                isDailyWorkoutStep = false,
                onPlayAgain = onPlayAgain,
                onExitToHub = onExit,
            )
        } else if (state.isFinished) {
            CheckersGameOverModal(
                winner = state.winner,
                localSide = state.localSide,
                isVsAi = state.isVsAi,
                onPlayAgain = onPlayAgain,
                onExit = onExit,
            )
        }
    }
}

@Composable
private fun CheckersTopBar(
    state: CheckersGameState,
    onExit: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TactileTile(
                onClick = onExit,
                backgroundColor = SplitSignalColors.SurfaceTile,
                restingBorderColor = SplitSignalColors.BorderSubtle,
                cornerRadius = 10.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = SplitSignalColors.TextPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Hub",
                        style = MaterialTheme.typography.labelMedium,
                        color = SplitSignalColors.TextPrimary,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "CHECKERS",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = SplitSignalColors.TextPrimary,
                )
                Text(
                    text = when {
                        state.isDuel -> "1v1 Wi-Fi Duel · Room ${state.roomCode ?: ""}"
                        state.isVsAi -> "Solo vs Machine · ${state.aiDifficulty.name.lowercase().replaceFirstChar { it.uppercase() }}"
                        else -> "Local 2-Player Match"
                    },
                    style = LinearTextStyles.TabularLabel.copy(fontSize = 11.sp, color = SplitSignalColors.TextSecondary),
                )
            }
        }

        // Active Turn Badge
        val turnBg = when {
            state.isThinkingAi -> SplitSignalColors.AccentIndigo.copy(alpha = 0.16f)
            state.isLocalTurn -> SplitSignalColors.AccentEmerald.copy(alpha = 0.16f)
            else -> SplitSignalColors.SurfaceTile
        }
        val turnColor = when {
            state.isThinkingAi -> SplitSignalColors.AccentIndigo
            state.isLocalTurn -> SplitSignalColors.AccentEmerald
            else -> SplitSignalColors.TextSecondary
        }
        val turnText = when {
            state.isFinished -> "Game Finished"
            state.isThinkingAi -> "Machine Thinking…"
            state.isLocalTurn -> "Your Turn"
            state.isVsAi -> "AI's Turn"
            else -> "${if (state.activeSide == CheckersSide.LIGHT) "White" else "Indigo"}'s Turn"
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(turnBg)
                .border(1.dp, turnColor.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = turnText,
                style = LinearTextStyles.TabularLabel.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = turnColor,
            )
        }
    }
}

@Composable
private fun CheckersSquareView(
    row: Int,
    col: Int,
    piece: CheckersPiece,
    isDarkSquare: Boolean,
    isSelected: Boolean,
    isValidDestination: Boolean,
    isLastMove: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val squareBg = when {
        isSelected -> SplitSignalColors.AccentIndigo.copy(alpha = 0.30f)
        isLastMove && isDarkSquare -> Color(0xFF262C38)
        isDarkSquare -> Color(0xFF1B1E24)
        else -> Color(0xFF111317)
    }

    val squareBorder = when {
        isSelected -> SplitSignalColors.AccentIndigo
        isValidDestination -> SplitSignalColors.AccentEmerald
        else -> Color(0x0AFFFFFF)
    }

    Box(
        modifier = modifier
            .background(squareBg)
            .border(1.dp, squareBorder)
            .clickable(
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Valid Move Target Dot
        if (isValidDestination) {
            Canvas(modifier = Modifier.size(14.dp)) {
                drawCircle(
                    color = SplitSignalColors.AccentEmerald,
                    radius = size.minDimension / 2.5f,
                )
            }
        }

        // Piece Token
        if (piece != CheckersPiece.EMPTY) {
            CheckersPieceToken(
                piece = piece,
                modifier = Modifier.fillMaxSize(0.78f),
            )
        }
    }
}

@Composable
private fun CheckersPieceToken(
    piece: CheckersPiece,
    modifier: Modifier = Modifier,
) {
    val isLight = piece.isLight
    val gradientColors = if (isLight) {
        listOf(
            Color(0xFFFFFFFF),
            Color(0xFFE4E7EB),
            Color(0xFFC7CBD1),
        )
    } else {
        listOf(
            Color(0xFF7582F0),
            Color(0xFF5E6AD2),
            Color(0xFF4551BA),
        )
    }

    val rimColor = if (isLight) Color(0x33000000) else Color(0x33FFFFFF)

    Box(
        modifier = modifier
            .shadow(6.dp, CircleShape, ambientColor = if (isLight) Color.White else SplitSignalColors.AccentIndigo)
            .clip(CircleShape)
            .background(Brush.radialGradient(gradientColors))
            .border(1.5.dp, rimColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // Embossed Inner Ring
        Canvas(modifier = Modifier.fillMaxSize(0.68f)) {
            drawCircle(
                color = if (isLight) Color(0x24000000) else Color(0x33FFFFFF),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }

        // Crown Icon for Kings
        if (piece.isKing) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = "King",
                tint = if (isLight) SplitSignalColors.AccentAmber else Color.White,
                modifier = Modifier.fillMaxSize(0.44f),
            )
        }
    }
}

@Composable
private fun CheckersBottomStatusBar(state: CheckersGameState) {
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
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE4E7EB)),
            )
            Text(
                text = "White: ${state.lightPiecesRemaining}",
                style = LinearTextStyles.TabularDigit.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = SplitSignalColors.TextPrimary,
            )
        }

        Text(
            text = "Moves: ${state.moveCount}",
            style = LinearTextStyles.TabularLabel.copy(fontSize = 11.sp),
            color = SplitSignalColors.TextSecondary,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Indigo: ${state.darkPiecesRemaining}",
                style = LinearTextStyles.TabularDigit.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = SplitSignalColors.TextPrimary,
            )
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(SplitSignalColors.AccentIndigo),
            )
        }
    }
}

@Composable
private fun CheckersGameOverModal(
    winner: CheckersSide?,
    localSide: CheckersSide,
    isVsAi: Boolean,
    onPlayAgain: () -> Unit,
    onExit: () -> Unit,
) {
    val isWin = winner == localSide
    val title = when {
        winner == null -> "Game Drawn"
        isWin -> "Victory!"
        isVsAi -> "Defeated by Machine"
        else -> "${if (winner == CheckersSide.LIGHT) "White" else "Indigo"} Wins!"
    }
    val subtitle = if (isWin) "Dominant captures across the 8×8 board." else "Good match. Try another opening strategy."

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .padding(20.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SplitSignalColors.SurfaceCard)
                .border(1.dp, if (isWin) SplitSignalColors.AccentEmerald else SplitSignalColors.BorderSubtle, RoundedCornerShape(16.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = if (isWin) SplitSignalColors.AccentEmerald else SplitSignalColors.TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = SplitSignalColors.TextSecondary,
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TactileTile(
                    onClick = onExit,
                    backgroundColor = SplitSignalColors.SurfaceTile,
                    restingBorderColor = SplitSignalColors.BorderSubtle,
                    cornerRadius = 10.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Exit",
                        style = MaterialTheme.typography.labelMedium,
                        color = SplitSignalColors.TextPrimary,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                }

                TactileTile(
                    onClick = onPlayAgain,
                    backgroundColor = SplitSignalColors.AccentIndigo,
                    restingBorderColor = SplitSignalColors.AccentIndigo,
                    cornerRadius = 10.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Play Again",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                }
            }
        }
    }
}
