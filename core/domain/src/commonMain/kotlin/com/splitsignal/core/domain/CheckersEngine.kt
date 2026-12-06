package com.splitsignal.core.domain

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

@Serializable
enum class CheckersSide {
    LIGHT,
    DARK;

    fun opposite(): CheckersSide = if (this == LIGHT) DARK else LIGHT
}

@Serializable
enum class CheckersPiece {
    EMPTY,
    LIGHT_MAN,
    LIGHT_KING,
    DARK_MAN,
    DARK_KING;

    val isLight: Boolean get() = this == LIGHT_MAN || this == LIGHT_KING
    val isDark: Boolean get() = this == DARK_MAN || this == DARK_KING
    val isKing: Boolean get() = this == LIGHT_KING || this == DARK_KING

    val side: CheckersSide?
        get() = when (this) {
            LIGHT_MAN, LIGHT_KING -> CheckersSide.LIGHT
            DARK_MAN, DARK_KING -> CheckersSide.DARK
            EMPTY -> null
        }
}

@Serializable
enum class CheckersDifficulty {
    EASY,
    MEDIUM,
    HARD,
}

@Serializable
data class CheckersMove(
    val fromRow: Int,
    val fromCol: Int,
    val toRow: Int,
    val toCol: Int,
    val isJump: Boolean = false,
    val capturedRow: Int = -1,
    val capturedCol: Int = -1,
)

@Serializable
data class CheckersGameState(
    val board: List<List<CheckersPiece>>,
    val activeSide: CheckersSide = CheckersSide.LIGHT,
    val selectedSquare: Pair<Int, Int>? = null,
    val validDestinations: List<Pair<Int, Int>> = emptyList(),
    val inMultiJump: Boolean = false,
    val multiJumpSquare: Pair<Int, Int>? = null,
    val winner: CheckersSide? = null,
    val isFinished: Boolean = false,
    val isDraw: Boolean = false,
    val isVsAi: Boolean = true,
    val aiDifficulty: CheckersDifficulty = CheckersDifficulty.MEDIUM,
    val isThinkingAi: Boolean = false,
    val lastMove: CheckersMove? = null,
    val moveCount: Int = 0,
    val lightCaptured: Int = 0, // Dark pieces taken by Light
    val darkCaptured: Int = 0,  // Light pieces taken by Dark
    val isDuel: Boolean = false,
    val roomCode: String? = null,
    val localSide: CheckersSide = CheckersSide.LIGHT,
) {
    val isLightTurn: Boolean get() = activeSide == CheckersSide.LIGHT
    val isDarkTurn: Boolean get() = activeSide == CheckersSide.DARK

    val isLocalTurn: Boolean
        get() = if (isDuel) activeSide == localSide else (if (isVsAi) activeSide == CheckersSide.LIGHT else true)

    val lightPiecesRemaining: Int
        get() = board.sumOf { row -> row.count { it.isLight } }

    val darkPiecesRemaining: Int
        get() = board.sumOf { row -> row.count { it.isDark } }
}

/**
 * Deterministic, high-performance engine for standard 8×8 Checkers (Draughts)
 * supporting local 1v1 duels and Solo play vs Minimax AI.
 */
object CheckersEngine {

    const val BOARD_SIZE = 8

    /**
     * Creates a new standard 8×8 checkers board.
     * Dark pieces on rows 0..2, Light pieces on rows 5..7 (on dark squares where (r + c) % 2 == 1).
     */
    fun createInitialBoard(): List<List<CheckersPiece>> {
        return List(BOARD_SIZE) { r ->
            List(BOARD_SIZE) { c ->
                val isPlayableDarkSquare = (r + c) % 2 == 1
                when {
                    isPlayableDarkSquare && r < 3 -> CheckersPiece.DARK_MAN
                    isPlayableDarkSquare && r > 4 -> CheckersPiece.LIGHT_MAN
                    else -> CheckersPiece.EMPTY
                }
            }
        }
    }

    /**
     * Initializes a fresh Checkers game state.
     */
    fun newGame(
        isVsAi: Boolean = true,
        aiDifficulty: CheckersDifficulty = CheckersDifficulty.MEDIUM,
        isDuel: Boolean = false,
        roomCode: String? = null,
        localSide: CheckersSide = CheckersSide.LIGHT,
    ): CheckersGameState {
        return CheckersGameState(
            board = createInitialBoard(),
            activeSide = CheckersSide.LIGHT,
            selectedSquare = null,
            validDestinations = emptyList(),
            inMultiJump = false,
            multiJumpSquare = null,
            winner = null,
            isFinished = false,
            isDraw = false,
            isVsAi = isVsAi,
            aiDifficulty = aiDifficulty,
            isThinkingAi = false,
            lastMove = null,
            moveCount = 0,
            lightCaptured = 0,
            darkCaptured = 0,
            isDuel = isDuel,
            roomCode = roomCode,
            localSide = localSide,
        )
    }

    /**
     * Returns all legal moves for the given side.
     * Enforces mandatory capture: if any jump exists, only jumps are legal.
     * If [forceFrom] is specified (e.g. during a multi-jump sequence), only jumps from that square are returned.
     */
    fun getLegalMoves(
        board: List<List<CheckersPiece>>,
        side: CheckersSide,
        forceFrom: Pair<Int, Int>? = null,
    ): List<CheckersMove> {
        val jumps = mutableListOf<CheckersMove>()
        val simpleMoves = mutableListOf<CheckersMove>()

        val rows = if (forceFrom != null) listOf(forceFrom.first) else 0 until BOARD_SIZE
        val cols = if (forceFrom != null) listOf(forceFrom.second) else 0 until BOARD_SIZE

        for (r in rows) {
            for (c in cols) {
                val piece = board[r][c]
                if (piece.side != side) continue

                val directions = getPieceDirections(piece)
                for ((dr, dc) in directions) {
                    // Check jump
                    val jumpRow = r + 2 * dr
                    val jumpCol = c + 2 * dc
                    val midRow = r + dr
                    val midCol = c + dc

                    if (isValidSquare(jumpRow, jumpCol) && board[jumpRow][jumpCol] == CheckersPiece.EMPTY) {
                        val midPiece = board[midRow][midCol]
                        if (midPiece.side == side.opposite()) {
                            jumps.add(
                                CheckersMove(
                                    fromRow = r,
                                    fromCol = c,
                                    toRow = jumpRow,
                                    toCol = jumpCol,
                                    isJump = true,
                                    capturedRow = midRow,
                                    capturedCol = midCol,
                                )
                            )
                        }
                    }

                    // Simple move (only if not forced from a multi-jump)
                    if (forceFrom == null) {
                        val toR = r + dr
                        val toC = c + dc
                        if (isValidSquare(toR, toC) && board[toR][toC] == CheckersPiece.EMPTY) {
                            simpleMoves.add(
                                CheckersMove(
                                    fromRow = r,
                                    fromCol = c,
                                    toRow = toR,
                                    toCol = toC,
                                    isJump = false,
                                )
                            )
                        }
                    }
                }
            }
        }

        // Mandatory capture rule
        return if (jumps.isNotEmpty()) jumps else simpleMoves
    }

    private fun getPieceDirections(piece: CheckersPiece): List<Pair<Int, Int>> {
        return when (piece) {
            CheckersPiece.LIGHT_MAN -> listOf(-1 to -1, -1 to 1)
            CheckersPiece.DARK_MAN -> listOf(1 to -1, 1 to 1)
            CheckersPiece.LIGHT_KING, CheckersPiece.DARK_KING -> listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
            CheckersPiece.EMPTY -> emptyList()
        }
    }

    private fun isValidSquare(r: Int, c: Int): Boolean {
        return r in 0 until BOARD_SIZE && c in 0 until BOARD_SIZE && (r + c) % 2 == 1
    }

    /**
     * Handles square selection and move execution by a player.
     */
    fun selectSquare(state: CheckersGameState, row: Int, col: Int): CheckersGameState {
        if (state.isFinished || state.isThinkingAi) return state

        // If a destination was clicked, apply the matching move
        val matchingMove = if (state.selectedSquare != null) {
            val allLegal = getLegalMoves(state.board, state.activeSide, state.multiJumpSquare)
            allLegal.firstOrNull {
                it.fromRow == state.selectedSquare.first &&
                    it.fromCol == state.selectedSquare.second &&
                    it.toRow == row &&
                    it.toCol == col
            }
        } else null

        if (matchingMove != null) {
            return applyMove(state, matchingMove)
        }

        // Otherwise, if in multi-jump, you cannot switch pieces
        if (state.inMultiJump) return state

        // Select a piece belonging to current player that has legal moves
        val piece = state.board[row][col]
        if (piece.side == state.activeSide) {
            val legalMoves = getLegalMoves(state.board, state.activeSide)
            val destinations = legalMoves
                .filter { it.fromRow == row && it.fromCol == col }
                .map { it.toRow to it.toCol }

            return state.copy(
                selectedSquare = if (destinations.isNotEmpty()) row to col else null,
                validDestinations = destinations,
            )
        }

        // Clicked elsewhere
        return state.copy(selectedSquare = null, validDestinations = emptyList())
    }

    /**
     * Executes a legal move and advances the game state.
     */
    fun applyMove(state: CheckersGameState, move: CheckersMove): CheckersGameState {
        val mutableBoard = state.board.map { it.toMutableList() }.toMutableList()
        var movingPiece = mutableBoard[move.fromRow][move.fromCol]
        mutableBoard[move.fromRow][move.fromCol] = CheckersPiece.EMPTY

        var crowned = false
        // King promotion check
        if (movingPiece == CheckersPiece.LIGHT_MAN && move.toRow == 0) {
            movingPiece = CheckersPiece.LIGHT_KING
            crowned = true
        } else if (movingPiece == CheckersPiece.DARK_MAN && move.toRow == BOARD_SIZE - 1) {
            movingPiece = CheckersPiece.DARK_KING
            crowned = true
        }

        mutableBoard[move.toRow][move.toCol] = movingPiece

        var newLightCaptured = state.lightCaptured
        var newDarkCaptured = state.darkCaptured

        if (move.isJump && move.capturedRow >= 0 && move.capturedCol >= 0) {
            mutableBoard[move.capturedRow][move.capturedCol] = CheckersPiece.EMPTY
            if (state.activeSide == CheckersSide.LIGHT) {
                newLightCaptured++
            } else {
                newDarkCaptured++
            }
        }

        val updatedBoard = mutableBoard.map { it.toList() }

        // Check for continuation jump (multi-jump)
        // If newly crowned, standard American checkers turn ends
        if (move.isJump && !crowned) {
            val followUpJumps = getLegalMoves(
                updatedBoard,
                state.activeSide,
                forceFrom = move.toRow to move.toCol,
            ).filter { it.isJump }

            if (followUpJumps.isNotEmpty()) {
                val destinations = followUpJumps.map { it.toRow to it.toCol }
                return state.copy(
                    board = updatedBoard,
                    selectedSquare = move.toRow to move.toCol,
                    validDestinations = destinations,
                    inMultiJump = true,
                    multiJumpSquare = move.toRow to move.toCol,
                    lastMove = move,
                    moveCount = state.moveCount + 1,
                    lightCaptured = newLightCaptured,
                    darkCaptured = newDarkCaptured,
                )
            }
        }

        // Turn ends, switch sides
        val nextSide = state.activeSide.opposite()
        val nextLegalMoves = getLegalMoves(updatedBoard, nextSide)

        val isFinished = nextLegalMoves.isEmpty()
        val winner = if (isFinished) state.activeSide else null

        return state.copy(
            board = updatedBoard,
            activeSide = nextSide,
            selectedSquare = null,
            validDestinations = emptyList(),
            inMultiJump = false,
            multiJumpSquare = null,
            winner = winner,
            isFinished = isFinished,
            lastMove = move,
            moveCount = state.moveCount + 1,
            lightCaptured = newLightCaptured,
            darkCaptured = newDarkCaptured,
        )
    }

    /**
     * Minimax AI decision maker with alpha-beta pruning.
     */
    fun computeAiMove(state: CheckersGameState): CheckersMove? {
        val legalMoves = getLegalMoves(state.board, state.activeSide, state.multiJumpSquare)
        if (legalMoves.isEmpty()) return null

        val depth = when (state.aiDifficulty) {
            CheckersDifficulty.EASY -> 1
            CheckersDifficulty.MEDIUM -> 3
            CheckersDifficulty.HARD -> 4
        }

        // Casual random variation for Easy
        if (state.aiDifficulty == CheckersDifficulty.EASY && Random.nextFloat() < 0.25f) {
            return legalMoves.random()
        }

        var bestMove: CheckersMove? = null
        var bestScore = Int.MIN_VALUE
        val aiSide = state.activeSide

        for (move in legalMoves) {
            val nextState = applyMove(state, move)
            // If in multi-jump, AI continues its turn as maximizing player
            val isNextMaximizing = nextState.activeSide == aiSide
            val score = minimax(
                state = nextState,
                depth = depth - 1,
                alpha = Int.MIN_VALUE + 1,
                beta = Int.MAX_VALUE - 1,
                isMaximizing = isNextMaximizing,
                aiSide = aiSide,
            )

            if (score > bestScore || bestMove == null) {
                bestScore = score
                bestMove = move
            }
        }

        return bestMove ?: legalMoves.first()
    }

    private fun minimax(
        state: CheckersGameState,
        depth: Int,
        alpha: Int,
        beta: Int,
        isMaximizing: Boolean,
        aiSide: CheckersSide,
    ): Int {
        if (state.isFinished) {
            return when (state.winner) {
                aiSide -> 10000 + depth
                aiSide.opposite() -> -10000 - depth
                else -> 0
            }
        }

        if (depth <= 0) {
            return evaluateBoard(state.board, aiSide)
        }

        var curAlpha = alpha
        var curBeta = beta

        val moves = getLegalMoves(state.board, state.activeSide, state.multiJumpSquare)
        if (moves.isEmpty()) {
            return if (isMaximizing) -10000 else 10000
        }

        if (isMaximizing) {
            var maxEval = Int.MIN_VALUE
            for (move in moves) {
                val nextState = applyMove(state, move)
                val nextIsMaximizing = nextState.activeSide == aiSide
                val evaluation = minimax(
                    state = nextState,
                    depth = if (nextState.inMultiJump) depth else depth - 1,
                    alpha = curAlpha,
                    beta = curBeta,
                    isMaximizing = nextIsMaximizing,
                    aiSide = aiSide,
                )
                maxEval = max(maxEval, evaluation)
                curAlpha = max(curAlpha, evaluation)
                if (curBeta <= curAlpha) break
            }
            return maxEval
        } else {
            var minEval = Int.MAX_VALUE
            for (move in moves) {
                val nextState = applyMove(state, move)
                val nextIsMaximizing = nextState.activeSide == aiSide
                val evaluation = minimax(
                    state = nextState,
                    depth = if (nextState.inMultiJump) depth else depth - 1,
                    alpha = curAlpha,
                    beta = curBeta,
                    isMaximizing = nextIsMaximizing,
                    aiSide = aiSide,
                )
                minEval = min(minEval, evaluation)
                curBeta = min(curBeta, evaluation)
                if (curBeta <= curAlpha) break
            }
            return minEval
        }
    }

    private fun evaluateBoard(board: List<List<CheckersPiece>>, aiSide: CheckersSide): Int {
        var score = 0
        for (r in 0 until BOARD_SIZE) {
            for (c in 0 until BOARD_SIZE) {
                val piece = board[r][c]
                if (piece == CheckersPiece.EMPTY) continue

                val baseValue = if (piece.isKing) 240 else 100
                // Center control bonus (rows 3..4, cols 2..5)
                val centerBonus = if (r in 3..4 && c in 2..5) 14 else 0
                // Back rank defense for regular men
                val backRankBonus = if (!piece.isKing && ((piece.isLight && r == 7) || (piece.isDark && r == 0))) 18 else 0
                // Advancement bonus
                val advanceBonus = if (!piece.isKing) {
                    if (piece.isLight) (7 - r) * 4 else r * 4
                } else 0

                val total = baseValue + centerBonus + backRankBonus + advanceBonus
                if (piece.side == aiSide) {
                    score += total
                } else {
                    score -= total
                }
            }
        }
        return score
    }
}
