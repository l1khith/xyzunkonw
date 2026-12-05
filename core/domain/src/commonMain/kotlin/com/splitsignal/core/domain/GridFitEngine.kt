package com.splitsignal.core.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class GridFitCell(val row: Int, val col: Int)

data class GridFitPiece(
    val id: Int,
    val cells: List<GridFitCell>, // Normalized so minRow = 0, minCol = 0
    val isAnchor: Boolean = false,
    val placedRow: Int? = null,
    val placedCol: Int? = null,
) {
    val isPlaced: Boolean get() = placedRow != null && placedCol != null
    val width: Int get() = (cells.maxOfOrNull { it.col } ?: 0) + 1
    val height: Int get() = (cells.maxOfOrNull { it.row } ?: 0) + 1
}

data class GridFitGameState(
    val levelNumber: Int = 1,
    val config: GridFitLevelConfig = GridFitLevelConfig.forLevel(1),
    val gridSize: Int = 6,
    val board: List<Int> = List(36) { 0 }, // 0 = empty, pieceId (>0) = occupied
    val pieces: List<GridFitPiece> = emptyList(),
    val selectedPieceId: Int? = null,
    val moves: Int = 0,
    val mistakes: Int = 0, // invalid placement attempts
    val elapsedSeconds: Int = 0,
    val starsEarned: Int = 0,
    val isSolved: Boolean = false,
    val isRace: Boolean = false,
    val isDailyStep: Boolean = false,
    val opponentProgress: SyncPacket.DuelProgress? = null,
) {
    fun cellOwner(row: Int, col: Int): Int {
        if (row !in 0 until gridSize || col !in 0 until gridSize) return 0
        return board[row * gridSize + col]
    }

    /**
     * Pure validation check for whether [piece] can be placed with its top-left at
     * ([targetRow], [targetCol]) without colliding with other pieces or board edges.
     */
    fun canPlacePieceAt(piece: GridFitPiece, targetRow: Int, targetCol: Int): Boolean {
        if (piece.isAnchor) return false
        return piece.cells.all { cell ->
            val r = targetRow + cell.row
            val c = targetCol + cell.col
            if (r !in 0 until gridSize || c !in 0 until gridSize) return@all false
            val owner = board[r * gridSize + c]
            owner == 0 || (piece.isPlaced && owner == piece.id)
        }
    }
}

/**
 * Deterministic polyomino Grid Fit engine supporting numbered Solo Campaign levels
 * (`Level 1..N`) and shared-seed 1v1 Local Wi-Fi races.
 */
class GridFitEngine(
    initialConfig: GridFitLevelConfig = GridFitLevelConfig.forLevel(1),
    private val isRace: Boolean = false,
    private val isDailyStep: Boolean = false,
    private val roundIndex: Int = 0,
    private val transport: SyncTransport? = null,
    private val scope: CoroutineScope? = null,
    autoStartTimer: Boolean = true,
) {
    private val _state = MutableStateFlow(
        buildInitialState(initialConfig, isRace, isDailyStep),
    )
    val state: StateFlow<GridFitGameState> = _state.asStateFlow()

    private var timerJob: Job? = null
    private var incomingJob: Job? = null

    init {
        if (autoStartTimer && scope != null) {
            startTimer()
            listenIncoming()
        }
    }

    private fun startTimer() {
        val sc = scope ?: return
        timerJob?.cancel()
        timerJob = sc.launch {
            while (isActive) {
                delay(1000L)
                val current = _state.value
                if (!current.isSolved) {
                    _state.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1) }
                }
            }
        }
    }

    private fun listenIncoming() {
        val sc = scope ?: return
        val tr = transport ?: return
        incomingJob?.cancel()
        incomingJob = sc.launch {
            tr.incomingPackets.collect { packet ->
                if (packet is SyncPacket.DuelProgress && packet.roundIndex == roundIndex) {
                    _state.update { it.copy(opponentProgress = packet) }
                }
            }
        }
    }

    fun selectPiece(pieceId: Int) {
        val current = _state.value
        if (current.isSolved) return
        val piece = current.pieces.firstOrNull { it.id == pieceId } ?: return
        if (piece.isAnchor) return
        _state.update {
            it.copy(selectedPieceId = if (it.selectedPieceId == pieceId) null else pieceId)
        }
    }

    /**
     * Attempts to place the currently selected piece (or [pieceId]) at ([targetRow], [targetCol]).
     * Returns `true` if placement succeeded, or `false` (incrementing [GridFitGameState.mistakes]) if invalid.
     */
    fun placePieceAt(targetRow: Int, targetCol: Int, pieceId: Int? = _state.value.selectedPieceId): Boolean {
        val current = _state.value
        if (current.isSolved || pieceId == null) return false
        val piece = current.pieces.firstOrNull { it.id == pieceId } ?: return false
        if (piece.isAnchor) return false

        val size = current.gridSize
        val boardCopy = current.board.toMutableList()
        // If already placed elsewhere, temporarily clear its old cells
        if (piece.isPlaced) {
            for (i in boardCopy.indices) {
                if (boardCopy[i] == piece.id) boardCopy[i] = 0
            }
        }

        val targetCells = piece.cells.map { GridFitCell(targetRow + it.row, targetCol + it.col) }
        val isValid = targetCells.all { cell ->
            cell.row in 0 until size &&
                cell.col in 0 until size &&
                boardCopy[cell.row * size + cell.col] == 0
        }

        if (!isValid) {
            _state.update { it.copy(mistakes = it.mistakes + 1) }
            return false
        }

        for (cell in targetCells) {
            boardCopy[cell.row * size + cell.col] = piece.id
        }

        val updatedPieces = current.pieces.map { p ->
            if (p.id == piece.id) p.copy(placedRow = targetRow, placedCol = targetCol) else p
        }
        val solved = boardCopy.all { it != 0 }
        val stars = if (solved) {
            GridFitLevelConfig.computeStars(
                solveDurationMs = current.elapsedSeconds * 1000L,
                targetParMs = current.config.targetParMs,
                invalidDrops = current.mistakes,
            )
        } else {
            0
        }
        val nextSelected = if (solved) {
            null
        } else {
            updatedPieces.firstOrNull { !it.isPlaced && !it.isAnchor }?.id
        }

        _state.update {
            it.copy(
                board = boardCopy,
                pieces = updatedPieces,
                selectedPieceId = nextSelected,
                moves = it.moves + 1,
                isSolved = solved,
                starsEarned = stars,
            )
        }

        if (isRace) {
            val filledCount = boardCopy.count { it != 0 }
            val percent = (filledCount * 100) / boardCopy.size
            scope?.launch {
                transport?.send(
                    SyncPacket.DuelProgress(
                        roundIndex = roundIndex,
                        percent = percent,
                        mistakes = _state.value.mistakes,
                        elapsedSeconds = _state.value.elapsedSeconds,
                        finished = solved,
                        score = stars * 100,
                    ),
                )
            }
        }
        return true
    }

    /**
     * Removes a placed non-anchor piece from the board back to the tray.
     */
    fun removePiece(pieceId: Int) {
        val current = _state.value
        if (current.isSolved) return
        val piece = current.pieces.firstOrNull { it.id == pieceId } ?: return
        if (piece.isAnchor || !piece.isPlaced) return

        val boardCopy = current.board.toMutableList()
        for (i in boardCopy.indices) {
            if (boardCopy[i] == pieceId) boardCopy[i] = 0
        }
        val updatedPieces = current.pieces.map { p ->
            if (p.id == pieceId) p.copy(placedRow = null, placedCol = null) else p
        }
        _state.update {
            it.copy(
                board = boardCopy,
                pieces = updatedPieces,
                selectedPieceId = pieceId,
            )
        }
    }

    /**
     * Loads a new level immediately in-place for zero-friction level chaining.
     */
    fun loadLevel(config: GridFitLevelConfig) {
        _state.value = buildInitialState(config, isRace, isDailyStep)
    }

    fun dispose() {
        timerJob?.cancel()
        incomingJob?.cancel()
    }

    companion object {
        /**
         * Deterministically partitions a `gridSize x gridSize` board into `pieceCount`
         * contiguous polyominoes using region-growing from [DeterministicRng], ensuring 100%
         * of generated levels have an exact tiling solution.
         */
        fun buildInitialState(
            config: GridFitLevelConfig,
            isRace: Boolean = false,
            isDailyStep: Boolean = false,
        ): GridFitGameState {
            val size = config.gridSize
            val totalCells = size * size
            val rng = DeterministicRng(config.seed)
            val ownerGrid = IntArray(totalCells) { 0 }
            val targetPieces = config.pieceCount.coerceIn(2, totalCells / 2)

            // 1. Pick distinct seed cells for each piece
            val allIndices = (0 until totalCells).toMutableList()
            rng.shuffle(allIndices)
            val queues = Array(targetPieces) { mutableListOf<Int>() }
            for (p in 0 until targetPieces) {
                val idx = allIndices[p]
                ownerGrid[idx] = p + 1
                queues[p].add(idx)
            }

            // 2. Round-robin BFS flood-fill so every cell belongs to a contiguous polyomino
            var remaining = totalCells - targetPieces
            var safety = 0
            while (remaining > 0 && safety < totalCells * 4) {
                safety++
                var grewAny = false
                for (p in 0 until targetPieces) {
                    if (queues[p].isEmpty()) continue
                    val qIdx = rng.nextInt(queues[p].size)
                    val cellIdx = queues[p][qIdx]
                    val r = cellIdx / size
                    val c = cellIdx % size
                    val neighbors = listOf(
                        (r - 1) to c,
                        (r + 1) to c,
                        r to (c - 1),
                        r to (c + 1),
                    ).filter { (nr, nc) ->
                        nr in 0 until size && nc in 0 until size && ownerGrid[nr * size + nc] == 0
                    }
                    if (neighbors.isEmpty()) {
                        queues[p].removeAt(qIdx)
                    } else {
                        val (nr, nc) = neighbors[rng.nextInt(neighbors.size)]
                        val nIdx = nr * size + nc
                        ownerGrid[nIdx] = p + 1
                        queues[p].add(nIdx)
                        remaining--
                        grewAny = true
                    }
                }
                if (!grewAny) break
            }

            // Fallback: attach any isolated unowned cell to an adjacent piece
            while (ownerGrid.any { it == 0 }) {
                for (idx in 0 until totalCells) {
                    if (ownerGrid[idx] != 0) continue
                    val r = idx / size
                    val c = idx % size
                    val adjOwner = listOf(
                        (r - 1) to c,
                        (r + 1) to c,
                        r to (c - 1),
                        r to (c + 1),
                    ).firstNotNullOfOrNull { (nr, nc) ->
                        if (nr in 0 until size && nc in 0 until size) {
                            val o = ownerGrid[nr * size + nc]
                            if (o != 0) o else null
                        } else null
                    }
                    if (adjOwner != null) {
                        ownerGrid[idx] = adjOwner
                    }
                }
            }

            // 3. Extract normalized pieces and mark anchor pieces as pre-placed
            val rawPieces = (1..targetPieces).mapNotNull { pid ->
                val rawCells = mutableListOf<GridFitCell>()
                for (r in 0 until size) {
                    for (c in 0 until size) {
                        if (ownerGrid[r * size + c] == pid) {
                            rawCells.add(GridFitCell(r, c))
                        }
                    }
                }
                if (rawCells.isEmpty()) null
                else {
                    val minR = rawCells.minOf { it.row }
                    val minC = rawCells.minOf { it.col }
                    val normalized = rawCells.map { GridFitCell(it.row - minR, it.col - minC) }
                    val isAnchor = pid <= config.anchorCount
                    GridFitPiece(
                        id = pid,
                        cells = normalized,
                        isAnchor = isAnchor,
                        placedRow = if (isAnchor) minR else null,
                        placedCol = if (isAnchor) minC else null,
                    )
                }
            }

            val anchorIds = rawPieces.filter { it.isAnchor }.map { it.id }.toSet()
            val initialBoard = ownerGrid.map { pid -> if (pid in anchorIds) pid else 0 }
            val firstPlayable = rawPieces.firstOrNull { !it.isAnchor }?.id

            return GridFitGameState(
                levelNumber = config.levelNumber,
                config = config,
                gridSize = size,
                board = initialBoard,
                pieces = rawPieces,
                selectedPieceId = firstPlayable,
                isRace = isRace,
                isDailyStep = isDailyStep,
            )
        }
    }
}
