package com.splitsignal.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CheckersEngineTest {

    @Test
    fun testInitialBoardSetup() {
        val game = CheckersEngine.newGame()
        assertEquals(12, game.lightPiecesRemaining)
        assertEquals(12, game.darkPiecesRemaining)
        assertEquals(CheckersSide.LIGHT, game.activeSide)
        assertFalse(game.isFinished)

        // Check legal opening moves for Light (row 5 pieces moving to row 4)
        val legalMoves = CheckersEngine.getLegalMoves(game.board, CheckersSide.LIGHT)
        // Light pieces at (5, 0), (5, 2), (5, 4), (5, 6) can each make 1 or 2 forward moves
        assertTrue(legalMoves.isNotEmpty())
        assertTrue(legalMoves.all { !it.isJump })
        assertTrue(legalMoves.all { it.fromRow == 5 && it.toRow == 4 })
    }

    @Test
    fun testSimpleDiagonalMove() {
        val game = CheckersEngine.newGame()
        val move = CheckersMove(fromRow = 5, fromCol = 0, toRow = 4, toCol = 1)
        val nextState = CheckersEngine.applyMove(game, move)

        assertEquals(CheckersPiece.EMPTY, nextState.board[5][0])
        assertEquals(CheckersPiece.LIGHT_MAN, nextState.board[4][1])
        assertEquals(CheckersSide.DARK, nextState.activeSide)
        assertEquals(1, nextState.moveCount)
    }

    @Test
    fun testMandatoryCaptureAndSingleJump() {
        // Setup board with a single light piece and a dark piece ready to be jumped
        val emptyBoard = List(8) { List(8) { CheckersPiece.EMPTY } }
        val customBoard = emptyBoard.map { it.toMutableList() }
        customBoard[5][2] = CheckersPiece.LIGHT_MAN
        customBoard[4][3] = CheckersPiece.DARK_MAN
        // Non-jump piece
        customBoard[5][0] = CheckersPiece.LIGHT_MAN

        val legalMoves = CheckersEngine.getLegalMoves(customBoard.map { it.toList() }, CheckersSide.LIGHT)
        // Mandatory capture rule: only the jump should be legal
        assertEquals(1, legalMoves.size)
        val jump = legalMoves.first()
        assertTrue(jump.isJump)
        assertEquals(5 to 2, jump.fromRow to jump.fromCol)
        assertEquals(3 to 4, jump.toRow to jump.toCol)
        assertEquals(4 to 3, jump.capturedRow to jump.capturedCol)

        // Execute jump
        val state = CheckersGameState(board = customBoard.map { it.toList() })
        val afterJump = CheckersEngine.applyMove(state, jump)

        assertEquals(CheckersPiece.EMPTY, afterJump.board[5][2])
        assertEquals(CheckersPiece.EMPTY, afterJump.board[4][3]) // Captured
        assertEquals(CheckersPiece.LIGHT_MAN, afterJump.board[3][4])
        assertEquals(1, afterJump.lightCaptured)
    }

    @Test
    fun testKingPromotion() {
        val emptyBoard = List(8) { List(8) { CheckersPiece.EMPTY } }
        val customBoard = emptyBoard.map { it.toMutableList() }
        customBoard[1][2] = CheckersPiece.LIGHT_MAN

        val state = CheckersGameState(board = customBoard.map { it.toList() })
        val advance = CheckersMove(fromRow = 1, fromCol = 2, toRow = 0, toCol = 3)
        val afterAdvance = CheckersEngine.applyMove(state, advance)

        assertEquals(CheckersPiece.LIGHT_KING, afterAdvance.board[0][3])
        assertTrue(afterAdvance.board[0][3].isKing)
    }

    @Test
    fun testWinConditionWhenNoMoves() {
        val emptyBoard = List(8) { List(8) { CheckersPiece.EMPTY } }
        val customBoard = emptyBoard.map { it.toMutableList() }
        customBoard[5][2] = CheckersPiece.LIGHT_MAN
        customBoard[4][3] = CheckersPiece.DARK_MAN

        val state = CheckersGameState(board = customBoard.map { it.toList() })
        val jump = CheckersMove(fromRow = 5, fromCol = 2, toRow = 3, toCol = 4, isJump = true, capturedRow = 4, capturedCol = 3)
        val afterJump = CheckersEngine.applyMove(state, jump)

        // Dark has 0 pieces left, so Light wins immediately
        assertTrue(afterJump.isFinished)
        assertEquals(CheckersSide.LIGHT, afterJump.winner)
    }

    @Test
    fun testAiGeneratesLegalMove() {
        val game = CheckersEngine.newGame(isVsAi = true, aiDifficulty = CheckersDifficulty.MEDIUM)
        // Light makes opening move
        val lightMove = CheckersMove(fromRow = 5, fromCol = 0, toRow = 4, toCol = 1)
        val afterLight = CheckersEngine.applyMove(game, lightMove)

        assertEquals(CheckersSide.DARK, afterLight.activeSide)
        val aiMove = CheckersEngine.computeAiMove(afterLight)
        assertNotNull(aiMove)
        assertEquals(2, aiMove.fromRow) // Dark opening piece
        assertEquals(3, aiMove.toRow)
    }
}
