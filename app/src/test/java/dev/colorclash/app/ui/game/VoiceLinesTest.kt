package dev.colorclash.app.ui.game

import dev.colorclash.app.feedback.VOICE_LINES
import dev.colorclash.app.feedback.VOICE_MAX_STACK
import dev.colorclash.app.feedback.voiceKey
import dev.colorclash.protocol.EventView
import dev.colorclash.protocol.GameSettings
import dev.colorclash.protocol.PlayerView
import dev.colorclash.protocol.SeatInfo
import dev.colorclash.protocol.viewFor
import dev.colorclash.rules.Card
import dev.colorclash.rules.CardColor
import dev.colorclash.rules.Direction
import dev.colorclash.rules.DrawReason
import dev.colorclash.rules.Face
import dev.colorclash.rules.GameState
import dev.colorclash.rules.Phase
import dev.colorclash.rules.Player
import dev.colorclash.rules.RuleSet
import dev.colorclash.rules.Side
import kotlin.test.Test
import kotlin.test.assertTrue

/** Every line the announcer can say has a recording; rerun tools/voice/generate_voice.py if this fails. */
class VoiceLinesTest {
    private val seats = listOf("Ana", "Ben", "Cy").mapIndexed { i, n -> SeatInfo(i, n, i) }

    private val view: PlayerView = GameState(
        rules = RuleSet(),
        players = List(3) { s -> Player(List(3) { Card(100 + s * 10 + it, Face.ONE, CardColor.BLUE) }) },
        drawPile = List(10) { Card(200 + it, Face.EIGHT, CardColor.GREEN) },
        discardPile = listOf(Card(1, Face.NINE, CardColor.RED)),
        activeColor = CardColor.RED,
        direction = Direction.CLOCKWISE,
        current = 0,
        phase = Phase.Turn,
    ).viewFor(0, seats, GameSettings(RuleSet()))

    private fun spoken(event: EventView, events: List<EventView> = listOf(event)) = announcementFor(event, view, events)?.spoken

    private fun assertRecorded(lines: Collection<String>) {
        val missing = lines.filter { voiceKey(it) !in VOICE_LINES }
        assertTrue(missing.isEmpty(), "no recording for $missing")
    }

    @Test
    fun `every card that gets called out`() {
        val lines = Face.entries.mapNotNull { face ->
            val color = if (face.isWild) null else CardColor.RED
            spoken(EventView.CardPlayed(1, Card(50, face, color)))
        }
        assertTrue(lines.size > 10)
        assertRecorded(lines)
    }

    @Test
    fun `colors, CLASH, knockouts and the table turning over`() {
        val lines = CardColor.entries.mapNotNull { spoken(EventView.WildColorChosen(1, it)) } +
            listOfNotNull(
                spoken(EventView.LastCardCalled(1)),
                spoken(EventView.KnockedOut(1, 25)),
                spoken(EventView.SideFlipped(Side.DARK, Card(60, Face.FIVE, CardColor.PINK))),
                spoken(EventView.SideFlipped(Side.LIGHT, Card(61, Face.FIVE, CardColor.RED))),
                spoken(EventView.SideFlipped(Side.DARK, Card(62, Face.FIVE, CardColor.PINK), bounced = 4)),
            )
        assertRecorded(lines)
    }

    @Test
    fun `stacks up to the recorded limit, plain and reversed`() {
        val lines = listOf(Card(70, Face.DRAW_TWO, CardColor.RED), Card(71, Face.WILD_REVERSE_DRAW_FOUR, null)).flatMap { card ->
            (card.face.drawCount + 1..VOICE_MAX_STACK).mapNotNull { total ->
                val played = EventView.CardPlayed(1, card)
                spoken(played, listOf(played, EventView.Drew(2, total, DrawReason.DRAW_CARD)))
            }
        }
        assertTrue(lines.size > 100)
        assertRecorded(lines)
    }
}
