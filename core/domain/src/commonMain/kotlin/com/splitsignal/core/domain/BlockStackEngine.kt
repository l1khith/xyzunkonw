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
import kotlin.math.pow

/**
 * 7-bag tetromino shapes for [BlockStackEngine].
 */
enum class TetrominoType(val colorIndex: Int) {
    I(1),
    O(2),
    T(3),
    S(4),
    Z(5),
    J(6),
    L(7),
}

data class GridPoint(val col: Int, val row: Int)

data class ActivePiece(
    val type: TetrominoType,
    val rotation: Int = 0,
    val col: Int = 3,
    val row: Int = 18,
) {
    fun cells(): List<GridPoint> = shapeOffsets(type, rotation).map { (dc, dr) ->
        GridPoint(col + dc, row + dr)
    }

    companion object {
        fun shapeOffsets(type: TetrominoType, rotation: Int): List<Pair<Int, Int>> {
            val rot = rotation.mod(4)
            val base = when (type) {
                TetrominoType.I -> listOf(0 to 2, 1 to 2, 2 to 2, 3 to 2)
                TetrominoType.O -> listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2)
                TetrominoType.T -> listOf(1 to 2, 0 to 1, 1 to 1, 2 to 1)
                TetrominoType.S -> listOf(1 to 2, 2 to 2, 0 to 1, 1 to 1)
                TetrominoType.Z -> listOf(0 to 2, 1 to 2, 1 to 1, 2 to 1)
                TetrominoType.J -> listOf(0 to 2, 0 to 1, 1 to 1, 2 to 1)
                TetrominoType.L -> listOf(2 to 2, 0 to 1, 1 to 1, 2 to 1)
            }
            if (type == TetrominoType.O || rot == 0) return base
            // Rotate within 4x4 bounding box (cols 0..3, rows 0..3) for I, 3x3 (0..2) for others
            val maxCoord = if (type == TetrominoType.I) 3 else 2
            var pts = base
            repeat(rot) {
                pts = pts.map { (x, y) ->
                    // Clockwise 90 deg in bottom-up coordinates (row 0 = bottom, row increases upward):
                    // (x, y) -> (y, maxCoord - x)
                    y to (maxCoord - x)
                }
            }
            return pts
        }
    }
}

/**
 * Immutable UI & domain snapshot for Block Stack (10x20 endless flow-state well).
 * Row `0` is the bottom floor; row `19` is the ceiling.
 */
data class BlockStackGameState(
    val seed: UInt = 0x424C4B53u,
    val matchDifficulty: Float = 0.5f,
    val grid: List<Int> = List(BlockStackEngine.WELL_WIDTH * BlockStackEngine.WELL_HEIGHT) { 0 },
    val activePiece: ActivePiece? = null,
    val ghostRow: Int = 0,
    val nextQueue: List<TetrominoType> = emptyList(),
    val score: Int = 0,
    val linesCleared: Int = 0,
    val comboStreak: Int = 0,
    val bestCombo: Int = 0,
    val comboDrops: Int = 0,
    val isQuadClear: Boolean = false,
    val isDangerZone: Boolean = false,
    val isLocking: Boolean = false,
    val lockDelayRemainingMs: Long = BlockStackEngine.LOCK_DELAY_MS,
    val lockResetCount: Int = 0,
    val dropIntervalMs: Long = 575L,
    val elapsedSeconds: Int = 0,
    val isGameOver: Boolean = false,
    val isRace: Boolean = false,
    val isDailyStep: Boolean = false,
    val opponentProgress: SyncPacket.DuelProgress? = null,
) {
    fun cellAt(col: Int, row: Int): Int {
        if (col !in 0 until BlockStackEngine.WELL_WIDTH || row !in 0 until BlockStackEngine.WELL_HEIGHT) return 0
        return grid[row * BlockStackEngine.WELL_WIDTH + col]
    }
}

/**
 * Deterministic Block Stack engine featuring:
 * - 7-bag tetromino stream driven by [DeterministicRng]
 * - Smooth gravity scaling every 5 lines cleared + [FlowDifficultyRegressor] [matchDifficulty]
 * - Forgiving 500ms lock delay (up to 15 move/rotate resets)
 * - Consecutive line-clear combo multiplier (1x..8x) and Quad-clear bonus
 * - Danger-zone detection when stacked blocks reach row >= 15
 */
class BlockStackEngine(
    seed: UInt,
    matchDifficulty: Float = 0.5f,
    private val isRace: Boolean = false,
    private val isDailyStep: Boolean = false,
    private val roundIndex: Int = 0,
    private val transport: SyncTransport? = null,
    private val scope: CoroutineScope? = null,
    autoStartLoop: Boolean = true,
) {
    private var rng = DeterministicRng(seed)
    private val bag = mutableListOf<TetrominoType>()
    private var currentSeed = seed
    private var currentDifficulty = matchDifficulty.coerceIn(0.05f, 1.0f)
    private var dropAccumulatorMs = 0L
    private var elapsedMs = 0L
    private var pendingGarbageLines = 0

    private val _state = MutableStateFlow(
        BlockStackGameState(
            seed = seed,
            matchDifficulty = currentDifficulty,
            isRace = isRace,
            isDailyStep = isDailyStep,
            dropIntervalMs = computeDropIntervalMs(currentDifficulty, 0),
        ),
    )
    val state: StateFlow<BlockStackGameState> = _state.asStateFlow()

    private var loopJob: Job? = null
    private var incomingJob: Job? = null

    init {
        refillBagIfNeeded()
        spawnNextPiece()
        if (autoStartLoop && scope != null) {
            startLoop()
            listenIncoming()
        }
    }

    private fun startLoop() {
        val sc = scope ?: return
        loopJob?.cancel()
        loopJob = sc.launch {
            while (isActive) {
                delay(TICK_MS)
                tick(TICK_MS)
            }
        }
    }

    private fun listenIncoming() {
        val sc = scope ?: return
        val tr = transport ?: return
        incomingJob?.cancel()
        incomingJob = sc.launch {
            tr.incomingPackets.collect { packet ->
                when (packet) {
                    is SyncPacket.DuelProgress -> {
                        if (packet.roundIndex == roundIndex) {
                            _state.update { it.copy(opponentProgress = packet) }
                        }
                    }
                    is SyncPacket.BlockStackGarbage -> {
                        if (isRace && packet.lines > 0 && !_state.value.isGameOver) {
                            pendingGarbageLines += packet.lines
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    /**
     * Resets the 10x20 grid, bag, score, and combo state immediately for zero-latency restart.
     */
    fun restart(newSeed: UInt, newDifficulty: Float = currentDifficulty) {
        currentSeed = newSeed
        currentDifficulty = newDifficulty.coerceIn(0.05f, 1.0f)
        rng = DeterministicRng(newSeed)
        bag.clear()
        dropAccumulatorMs = 0L
        elapsedMs = 0L
        pendingGarbageLines = 0
        _state.value = BlockStackGameState(
            seed = newSeed,
            matchDifficulty = currentDifficulty,
            isRace = isRace,
            isDailyStep = isDailyStep,
            dropIntervalMs = computeDropIntervalMs(currentDifficulty, 0),
        )
        refillBagIfNeeded()
        spawnNextPiece()
    }

    /**
     * Advances simulation by [deltaMs] milliseconds (gravity, lock delay, and elapsed timer).
     */
    fun tick(deltaMs: Long) {
        val current = _state.value
        if (current.isGameOver || current.activePiece == null) return

        elapsedMs += deltaMs
        val newElapsedSec = (elapsedMs / 1000L).toInt()
        if (newElapsedSec != current.elapsedSeconds) {
            _state.update { it.copy(elapsedSeconds = newElapsedSec) }
        }

        val piece = _state.value.activePiece ?: return
        val canFall = canPlace(piece.copy(row = piece.row - 1), _state.value.grid)

        if (!canFall) {
            val remaining = _state.value.lockDelayRemainingMs - deltaMs
            if (remaining <= 0L) {
                lockActivePiece()
            } else {
                _state.update {
                    it.copy(
                        isLocking = true,
                        lockDelayRemainingMs = remaining,
                    )
                }
            }
        } else {
            dropAccumulatorMs += deltaMs
            if (_state.value.isLocking) {
                _state.update { it.copy(isLocking = false, lockDelayRemainingMs = LOCK_DELAY_MS) }
            }
            val interval = _state.value.dropIntervalMs
            while (dropAccumulatorMs >= interval) {
                dropAccumulatorMs -= interval
                val latest = _state.value
                val active = latest.activePiece ?: break
                val moved = active.copy(row = active.row - 1)
                if (canPlace(moved, latest.grid)) {
                    val restingNow = !canPlace(moved.copy(row = moved.row - 1), latest.grid)
                    _state.update {
                        it.copy(
                            activePiece = moved,
                            isLocking = restingNow,
                            lockDelayRemainingMs = if (restingNow) LOCK_DELAY_MS else it.lockDelayRemainingMs,
                        )
                    }
                } else {
                    _state.update { it.copy(isLocking = true, lockDelayRemainingMs = LOCK_DELAY_MS) }
                    break
                }
            }
        }
    }

    fun moveLeft(): Boolean = tryShift(-1, 0)

    fun moveRight(): Boolean = tryShift(1, 0)

    fun softDrop(): Boolean {
        val current = _state.value
        if (current.isGameOver) return false
        val piece = current.activePiece ?: return false
        val moved = piece.copy(row = piece.row - 1)
        if (!canPlace(moved, current.grid)) return false
        dropAccumulatorMs = 0L
        val restingNow = !canPlace(moved.copy(row = moved.row - 1), current.grid)
        _state.update {
            it.copy(
                activePiece = moved,
                score = it.score + 1,
                isLocking = restingNow,
                lockDelayRemainingMs = if (restingNow) LOCK_DELAY_MS else it.lockDelayRemainingMs,
            )
        }
        return true
    }

    fun hardDrop() {
        val current = _state.value
        if (current.isGameOver) return
        val piece = current.activePiece ?: return
        val ghost = computeGhostRow(piece, current.grid)
        val dropRows = (piece.row - ghost).coerceAtLeast(0)
        _state.update {
            it.copy(
                activePiece = piece.copy(row = ghost),
                score = it.score + dropRows * 2,
            )
        }
        lockActivePiece()
    }

    fun rotateCW(): Boolean {
        val current = _state.value
        if (current.isGameOver) return false
        val piece = current.activePiece ?: return false
        if (piece.type == TetrominoType.O) return false
        val nextRot = (piece.rotation + 1).mod(4)
        // Simple wall kicks: 0, -1, +1, -2, +2, and +1 row lift
        val kicks = listOf(0 to 0, -1 to 0, 1 to 0, -2 to 0, 2 to 0, 0 to 1)
        for ((dc, dr) in kicks) {
            val candidate = piece.copy(rotation = nextRot, col = piece.col + dc, row = piece.row + dr)
            if (canPlace(candidate, current.grid)) {
                applyPieceMoveWithLockGrace(candidate)
                return true
            }
        }
        return false
    }

    private fun tryShift(dc: Int, dr: Int): Boolean {
        val current = _state.value
        if (current.isGameOver) return false
        val piece = current.activePiece ?: return false
        val candidate = piece.copy(col = piece.col + dc, row = piece.row + dr)
        if (!canPlace(candidate, current.grid)) return false
        applyPieceMoveWithLockGrace(candidate)
        return true
    }

    private fun applyPieceMoveWithLockGrace(moved: ActivePiece) {
        _state.update { current ->
            val resting = !canPlace(moved.copy(row = moved.row - 1), current.grid)
            val canResetLock = current.isLocking && current.lockResetCount < MAX_LOCK_RESETS
            val nextResets = if (canResetLock) current.lockResetCount + 1 else current.lockResetCount
            val nextLockMs = if (canResetLock) LOCK_DELAY_MS else current.lockDelayRemainingMs
            current.copy(
                activePiece = moved,
                ghostRow = computeGhostRow(moved, current.grid),
                isLocking = resting,
                lockDelayRemainingMs = if (resting) nextLockMs else LOCK_DELAY_MS,
                lockResetCount = nextResets,
            )
        }
    }

    private fun lockActivePiece() {
        val current = _state.value
        val piece = current.activePiece ?: return
        val mutableGrid = current.grid.toMutableList()

        for (pt in piece.cells()) {
            if (pt.col in 0 until WELL_WIDTH && pt.row in 0 until WELL_HEIGHT) {
                mutableGrid[pt.row * WELL_WIDTH + pt.col] = piece.type.colorIndex
            }
        }

        // Check completed lines
        val fullRows = mutableListOf<Int>()
        for (r in 0 until WELL_HEIGHT) {
            var full = true
            for (c in 0 until WELL_WIDTH) {
                if (mutableGrid[r * WELL_WIDTH + c] == 0) {
                    full = false
                    break
                }
            }
            if (full) fullRows.add(r)
        }

        val clearedCount = fullRows.size
        if (clearedCount > 0) {
            val remainingRows = (0 until WELL_HEIGHT).filter { it !in fullRows }
            val newGrid = MutableList(WELL_WIDTH * WELL_HEIGHT) { 0 }
            remainingRows.forEachIndexed { newRow, oldRow ->
                for (c in 0 until WELL_WIDTH) {
                    newGrid[newRow * WELL_WIDTH + c] = mutableGrid[oldRow * WELL_WIDTH + c]
                }
            }
            for (i in mutableGrid.indices) mutableGrid[i] = newGrid[i]
        }

        // Apply pending garbage in 1v1 mode if not cleared by a Quad
        if (isRace && pendingGarbageLines > 0) {
            if (clearedCount == 4) {
                pendingGarbageLines = (pendingGarbageLines - 2).coerceAtLeast(0)
            } else {
                val linesToAdd = pendingGarbageLines.coerceAtMost(4)
                pendingGarbageLines = 0
                val holeCol = rng.nextInt(WELL_WIDTH)
                val shifted = MutableList(WELL_WIDTH * WELL_HEIGHT) { 0 }
                for (r in linesToAdd until WELL_HEIGHT) {
                    for (c in 0 until WELL_WIDTH) {
                        shifted[r * WELL_WIDTH + c] = mutableGrid[(r - linesToAdd) * WELL_WIDTH + c]
                    }
                }
                for (r in 0 until linesToAdd) {
                    for (c in 0 until WELL_WIDTH) {
                        shifted[r * WELL_WIDTH + c] = if (c == holeCol) 0 else 8
                    }
                }
                for (i in mutableGrid.indices) mutableGrid[i] = shifted[i]
            }
        }

        // Combo & Quad Clear calculations
        val nextStreak = if (clearedCount > 0) (current.comboStreak + 1).coerceAtMost(MAX_COMBO_MULTIPLIER) else 0
        val droppedCombo = if (clearedCount == 0 && current.comboStreak > 0) 1 else 0
        val isQuad = clearedCount == 4
        val basePoints = when (clearedCount) {
            1 -> 100
            2 -> 300
            3 -> 500
            4 -> 800 * 2 // Quad clear awards double base points
            else -> 0
        }
        val earned = if (clearedCount > 0) basePoints * nextStreak.coerceAtLeast(1) else 0
        val totalLines = current.linesCleared + clearedCount
        val nextInterval = computeDropIntervalMs(currentDifficulty, totalLines)
        val danger = isDangerZoneReached(mutableGrid)

        _state.update {
            it.copy(
                grid = mutableGrid,
                activePiece = null,
                score = it.score + earned,
                linesCleared = totalLines,
                comboStreak = nextStreak,
                bestCombo = maxOf(it.bestCombo, nextStreak),
                comboDrops = it.comboDrops + droppedCombo,
                isQuadClear = isQuad,
                isDangerZone = danger,
                isLocking = false,
                lockDelayRemainingMs = LOCK_DELAY_MS,
                lockResetCount = 0,
                dropIntervalMs = nextInterval,
            )
        }

        if (isRace && isQuad) {
            scope?.launch {
                transport?.send(SyncPacket.BlockStackGarbage(lines = 2))
            }
        }

        spawnNextPiece()
        emitProgress()
    }

    private fun spawnNextPiece() {
        refillBagIfNeeded()
        val nextType = bag.removeAt(0)
        refillBagIfNeeded()
        val spawnCol = if (nextType == TetrominoType.O || nextType == TetrominoType.I) 3 else 3
        val spawnRow = 17
        val spawned = ActivePiece(type = nextType, rotation = 0, col = spawnCol, row = spawnRow)
        val currentGrid = _state.value.grid

        if (!canPlace(spawned, currentGrid)) {
            _state.update {
                it.copy(
                    activePiece = null,
                    isGameOver = true,
                    nextQueue = bag.take(3),
                )
            }
            loopJob?.cancel()
            emitProgress()
            return
        }

        val ghost = computeGhostRow(spawned, currentGrid)
        val resting = !canPlace(spawned.copy(row = spawned.row - 1), currentGrid)
        _state.update {
            it.copy(
                activePiece = spawned,
                ghostRow = ghost,
                nextQueue = bag.take(3),
                isLocking = resting,
                lockDelayRemainingMs = LOCK_DELAY_MS,
                lockResetCount = 0,
            )
        }
    }

    private fun refillBagIfNeeded() {
        while (bag.size < 7) {
            val nextBag = TetrominoType.entries.toMutableList()
            rng.shuffle(nextBag)
            bag.addAll(nextBag)
        }
    }

    private fun computeGhostRow(piece: ActivePiece, grid: List<Int>): Int {
        var r = piece.row
        while (canPlace(piece.copy(row = r - 1), grid)) {
            r--
        }
        return r
    }

    private fun canPlace(piece: ActivePiece, grid: List<Int>): Boolean {
        for (pt in piece.cells()) {
            if (pt.col !in 0 until WELL_WIDTH || pt.row < 0) return false
            if (pt.row < WELL_HEIGHT && grid[pt.row * WELL_WIDTH + pt.col] != 0) return false
        }
        return true
    }

    private fun isDangerZoneReached(grid: List<Int>): Boolean {
        for (r in DANGER_ZONE_ROW until WELL_HEIGHT) {
            for (c in 0 until WELL_WIDTH) {
                if (grid[r * WELL_WIDTH + c] != 0) return true
            }
        }
        return false
    }

    private fun emitProgress() {
        if (!isRace) return
        val s = _state.value
        scope?.launch {
            transport?.send(
                SyncPacket.DuelProgress(
                    roundIndex = roundIndex,
                    percent = (s.linesCleared * 5).coerceIn(0, 100),
                    mistakes = s.comboDrops,
                    elapsedSeconds = s.elapsedSeconds,
                    finished = s.isGameOver,
                    score = s.score,
                ),
            )
        }
    }

    fun dispose() {
        loopJob?.cancel()
        incomingJob?.cancel()
    }

    companion object {
        const val WELL_WIDTH = 10
        const val WELL_HEIGHT = 20
        const val DANGER_ZONE_ROW = 15
        const val LOCK_DELAY_MS = 500L
        const val MAX_LOCK_RESETS = 15
        const val MAX_COMBO_MULTIPLIER = 8
        const val TICK_MS = 50L

        /**
         * Continuous gravity curve scaled by [matchDifficulty] (from FlowDifficultyRegressor)
         * and accelerating smoothly every 5 lines cleared.
         */
        fun computeDropIntervalMs(matchDifficulty: Float, linesCleared: Int): Long {
            val clampedDiff = matchDifficulty.coerceIn(0.05f, 1.0f)
            val baseMs = 750f - clampedDiff * 350f
            val tier = (linesCleared / 5).coerceAtLeast(0)
            return (baseMs * 0.90f.pow(tier)).toLong().coerceIn(85L, 800L)
        }
    }
}
