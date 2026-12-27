package dev.colorclash.app.ui.room

import dev.colorclash.app.ui.theme.GAME_TITLE
import dev.colorclash.protocol.GameSettings
import dev.colorclash.protocol.LobbyView
import dev.colorclash.protocol.SeatInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomNameTest {
    private val host = SeatInfo(0, "Me", 0, isHost = true, ready = true)
    private val sam = SeatInfo(1, "Sam", 0)
    private val ana = SeatInfo(2, "Ana", 0)
    private fun lobby(vararg seats: SeatInfo, canStart: Boolean = false) = LobbyView("ABCD", 0, seats.toList(), GameSettings(), canStart)

    @Test
    fun `a room is named after its host`() {
        assertEquals("Sam's Clash", clashName("Sam"))
        assertEquals("Sam's Clash", clashName(" Sam "))
        assertEquals(GAME_TITLE, clashName(""))
    }

    @Test
    fun `the start button says what it's waiting for`() {
        assertEquals("Need another player", startLabel(lobby(host)))
        assertEquals("Waiting for Sam", startLabel(lobby(host, sam)))
        assertEquals("Waiting for 2 players", startLabel(lobby(host, sam, ana)))
        assertEquals("Start game", startLabel(lobby(host, sam.copy(ready = true), canStart = true)))
    }

    @Test
    fun `the start button stays short enough for one line on a small phone`() {
        val labels = listOf(startLabel(lobby(host)), startLabel(lobby(host, sam, ana)), startLabel(lobby(host, sam.copy(ready = true))))
        labels.forEach { assertTrue(it.length <= 26, it) }
    }

    @Test
    fun `everyone can see who's ready at a glance`() {
        assertEquals("1 of 3 ready", readyLine(lobby(host, sam, ana)))
        assertEquals("2 of 2 ready", readyLine(lobby(host, sam.copy(ready = true))))
    }

    @Test
    fun `a ready guest is told what the room is waiting on`() {
        val me = sam.copy(ready = true)
        assertEquals("Everyone's ready. Waiting for Me to start.", guestWaitLine(lobby(host, me)))
        assertEquals("Waiting for Ana to get ready.", guestWaitLine(lobby(host, me, ana)))
        assertEquals("Waiting for 2 players to get ready.", guestWaitLine(lobby(host, me, ana, SeatInfo(3, "Jo", 0))))
        assertEquals("Everyone's ready. Waiting for the host to start.", guestWaitLine(lobby(me)))
    }
}
