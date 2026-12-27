package dev.colorclash.app.ui.room

import dev.colorclash.app.ui.theme.GAME_TITLE
import dev.colorclash.protocol.LobbyView
import dev.colorclash.rules.GameEngine

/** What a room is called where people see it: "Sam's Clash". */
fun clashName(hostName: String): String = if (hostName.isBlank()) GAME_TITLE else "${hostName.trim()}'s Clash"

/**
 * The host's start button, which says what it's waiting for when it can't start yet. Kept short so it
 * fits a 360dp phone on one line; a long name only cuts off the end of the name.
 */
fun startLabel(lobby: LobbyView): String {
    val waiting = notReady(lobby)
    return when {
        lobby.canStart -> "Start game"
        lobby.seats.size < GameEngine.MIN_PLAYERS -> "Need another player"
        waiting.size == 1 -> "Waiting for ${waiting.single().trim()}"
        waiting.isNotEmpty() -> "Waiting for ${waiting.size} players"
        else -> "Waiting for everyone to be ready"
    }
}

/** "2 of 3 ready", for the players heading. The host and bots count as ready from the start. */
fun readyLine(lobby: LobbyView): String = "${lobby.seats.count { it.ready }} of ${lobby.seats.size} ready"

/** What a guest who has readied up is waiting on. */
fun guestWaitLine(lobby: LobbyView): String {
    val waiting = notReady(lobby)
    val host = lobby.seats.firstOrNull { it.isHost }?.name?.trim().orEmpty().ifBlank { "the host" }
    return when {
        waiting.isEmpty() -> "Everyone's ready. Waiting for $host to start."
        waiting.size == 1 -> "Waiting for ${waiting.single().trim()} to get ready."
        else -> "Waiting for ${waiting.size} players to get ready."
    }
}

private fun notReady(lobby: LobbyView): List<String> = lobby.seats.filter { !it.ready }.map { it.name }
