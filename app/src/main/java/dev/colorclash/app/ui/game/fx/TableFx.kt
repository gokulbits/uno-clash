package dev.colorclash.app.ui.game.fx

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.toSize
import dev.colorclash.app.feedback.Feedback
import dev.colorclash.app.feedback.Sfx
import dev.colorclash.app.feedback.YOUR_TURN_CUE
import dev.colorclash.app.feedback.buzzesOnArrival
import dev.colorclash.app.feedback.cueFor
import dev.colorclash.app.feedback.seatOf
import dev.colorclash.app.feedback.Buzz
import dev.colorclash.app.ui.game.Announcement
import dev.colorclash.app.ui.game.SeatStamp
import dev.colorclash.app.ui.game.HAND_CARD_WIDTH
import dev.colorclash.app.ui.game.TABLE_CARD_WIDTH
import dev.colorclash.app.ui.game.announcementFor
import dev.colorclash.app.ui.game.seatStampsFor
import dev.colorclash.app.ui.theme.GameTheme
import dev.colorclash.protocol.EventView
import dev.colorclash.protocol.PhaseKind
import dev.colorclash.protocol.PlayerView
import dev.colorclash.protocol.ServerMessage
import dev.colorclash.rules.Card
import dev.colorclash.rules.Direction
import dev.colorclash.rules.Face
import dev.colorclash.rules.Side
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.math.cos
import kotlin.math.sin

/** Places on screen that effects fly between. */
sealed interface Anchor {
    data class Seat(val seat: Int) : Anchor
    data class HandCard(val cardId: Int) : Anchor
    data object DrawPile : Anchor
    data object DiscardPile : Anchor
}

/** Hand cards lean around a point [pivotY] of their height down. */
class Spot(val bounds: Rect, val rotation: Float = 0f, val pivotY: Float = 0.5f) {
    val center: Offset
        get() {
            if (rotation == 0f) return bounds.center
            val pivot = Offset(bounds.center.x, bounds.top + bounds.height * pivotY)
            val d = bounds.center - pivot
            val r = Math.toRadians(rotation.toDouble())
            return pivot + Offset((d.x * cos(r) - d.y * sin(r)).toFloat(), (d.x * sin(r) + d.y * cos(r)).toFloat())
        }
}

/**
 * One card in the air. [to] is read every frame, so a card can land in a hand slot that's still
 * sliding into place. A card that [flips] starts face down and turns over on the way.
 */
class Flight(
    val card: Card?,
    val from: Offset,
    val to: () -> Offset,
    val fromScale: Float,
    val toScale: Float,
    val fromRotation: Float,
    val toRotation: Float,
    val flips: Boolean,
    val fadesOut: Boolean,
    /** Extra degrees of spin at the top of the arc, gone again by the landing. */
    val spin: Float = 0f,
) {
    val progress = Animatable(0f)
}

class StampFx(val at: Offset, val forYou: Boolean, val stamp: SeatStamp) {
    val progress = Animatable(0f)
}

class Flash(val at: Offset, val text: String, val color: Color) {
    val progress = Animatable(0f)
}

class Burst(val at: Offset, val color: Color) {
    val progress = Animatable(0f)
}

class Banner(val announcement: Announcement) {
    val progress = Animatable(0f)
}

/** A light travelling from [from] to [to], bowed away from the table's [middle] so it runs round the edge. */
class TurnSweep(val from: Offset, val to: Offset, val middle: Offset) {
    val progress = Animatable(0f)

    fun at(p: Float): Offset {
        val mid = (from + to) / 2f
        val out = mid - middle
        val length = out.getDistance().takeIf { it > 1f } ?: 1f
        val control = mid + out / length * ((to - from).getDistance() * 0.3f)
        val inv = 1 - p
        return from * (inv * inv) + control * (2 * inv * p) + to * (p * p)
    }
}

class ReactionFx(val id: Int, val at: Offset, val reaction: Int)

/**
 * Turns host updates into animations, one update at a time. The table shows [displayed], which
 * only moves on once an update's events have played, so effects never trip over each other.
 * If updates pile up (a burst of bot moves, a resync) it skips the effects and catches up.
 */
@Stable
class TableFx {
    var displayed by mutableStateOf<PlayerView?>(null)
        private set

    val flights = mutableStateListOf<Flight>()
    val flashes = mutableStateListOf<Flash>()
    val bursts = mutableStateListOf<Burst>()
    /** Cards of yours that are mid-flight to the pile, so they don't show in the hand twice. */
    val hiddenCards = mutableStateListOf<Int>()
    /** Cards already in your hand's layout but still flying in; their slot stays empty until they land. */
    val incomingCards = mutableStateListOf<Int>()

    /** The pile as it looks now: a thrown card joins it as it lands, not when the update is done. */
    var pileTop by mutableStateOf<Card?>(null)
        private set
    val pileUnder = mutableStateListOf<Card>()
    /** Between dealing and the starter being turned over, the pile is empty. */
    var pileCleared by mutableStateOf(false)
        private set
    val pileBump = Animatable(0f)

    var banner by mutableStateOf<Banner?>(null)
        private set
    val reactions = mutableStateListOf<ReactionFx>()

    val arrowSpin = Animatable(0f)
    /** A reshuffle: the deck's cards fan out and snap back together, 0 at rest. */
    val riffle = Animatable(0f)
    /** True only while [riffle] moves, so the deck can show its spare cards without reading it in composition. */
    var riffling by mutableStateOf(false)
        private set
    val shake = Animatable(0f)
    /** Flip: the whole table turning over, in degrees about its vertical axis. */
    val tableTurn = Animatable(0f)
    /** Flip: 0 on the light side, 1 on the dark, in between while it turns. */
    val darkness = Animatable(0f)
    val stamps = mutableStateListOf<StampFx>()
    /** The light that runs from one seat to the next when the turn moves on. */
    val sweeps = mutableStateListOf<TurnSweep>()
    /**
     * The phone is short on memory, saving battery or warm: fewer cards in the air, no turn light, a
     * smaller celebration. Set from composition; read here on the main thread.
     */
    var calm = false
    /** How much faster than normal effects are playing, to catch up with a backlog of updates. */
    private var pace = 1f
    /** Your buzz for the event in flight, held until its card actually lands. */
    private var arrivalBuzz: Buzz? = null
    /** The seat a bad stamp is knocking sideways (yours means your hand). */
    var joltedSeat by mutableStateOf<Int?>(null)
        private set
    val jolt = Animatable(0f)
    /** The seat a good stamp is bouncing. */
    var cheeredSeat by mutableStateOf<Int?>(null)
        private set
    val cheer = Animatable(0f)
    val penaltyGlow = Animatable(0f)
    var confettiBursts by mutableIntStateOf(0)
        private set
    var bigConfetti by mutableStateOf(false)
        private set

    // Written during layout, read by the effects coroutine and flights, all on the main thread, so no snapshot state needed.
    private val anchors = HashMap<Anchor, Spot>()
    private var layerOrigin = Offset.Zero
    private var layerWidth = 0f
    private val pending = AtomicInteger(0)
    /**
     * Frames stop while the app is out of sight but updates don't, and a host with its screen off can
     * play for hours. Every view is complete, so when the queue is full the oldest can simply go.
     */
    private val queue = Channel<ServerMessage.Game>(MAX_QUEUED, BufferOverflow.DROP_OLDEST) { pending.decrementAndGet() }
    /**
     * False while an update is queued or playing, so the table is behind what the host has already
     * sent. Written only from [run] and [reset], both on the main thread.
     */
    var caughtUp by mutableStateOf(true)
        private set

    /** For effects that shouldn't hold up the next event, like the pile settling. */
    private var sideEffects: CoroutineScope? = null
    private var bannerJob: Job? = null
    private var nextReactionId = 0

    fun submit(update: ServerMessage.Game) {
        pending.incrementAndGet()
        queue.trySend(update)
    }

    fun anchor(anchor: Anchor, rotation: Float = 0f, pivotY: Float = 0.5f): Modifier = Modifier.onGloballyPositioned {
        // Not boundsInWindow: that clips to what's visible, and a hand card half off screen would land in the wrong place.
        anchors[anchor] = Spot(Rect(it.positionInWindow(), it.size.toSize()), rotation, pivotY)
    }

    fun forget(anchor: Anchor) {
        anchors.remove(anchor)
    }

    fun layer(): Modifier = Modifier.onGloballyPositioned {
        layerOrigin = it.positionInWindow()
        layerWidth = it.size.width.toFloat()
    }

    /** Shown straight away, not queued behind the game's effects. */
    fun react(seat: Int, reaction: Int) {
        val at = center(Anchor.Seat(seat)) ?: return
        reactions += ReactionFx(nextReactionId++, at, reaction)
        while (reactions.size > MAX_REACTIONS) reactions.removeAt(0)
    }

    fun reactionDone(reaction: ReactionFx) {
        reactions -= reaction
    }

    /** Launch from composition so animations have a frame clock. */
    suspend fun run(feedback: Feedback) = coroutineScope {
        sideEffects = this
        for (update in queue) {
            val backlog = pending.decrementAndGet()
            caughtUp = false
            // Behind by a move or two (a run of bot turns): play them quicker rather than jump to the end.
            pace = paceFor(backlog)
            try {
                if (backlog < MAX_BACKLOG && update.events.isNotEmpty()) {
                    play(update, feedback)
                }
            } finally {
                // Even when cancelled partway (the activity was recreated), or the table stays on
                // whatever the animation had got to, like the empty one from before a deal.
                commit(update.view, feedback)
                caughtUp = pending.get() == 0
            }
        }
    }

    /** Back in the lobby: forget the last table so the next game doesn't flash the old one. */
    fun reset() {
        while (queue.tryReceive().isSuccess) pending.decrementAndGet()
        caughtUp = true
        displayed = null
        hiddenCards.clear()
        incomingCards.clear()
        clearPile(cleared = false)
        reactions.clear()
        banner = null
    }

    private suspend fun play(update: ServerMessage.Game, feedback: Feedback) {
        val view = update.view
        if (update.events.any { it is EventView.RoundStarted }) {
            // Empty hands and table while the cards fly out, instead of last round's.
            displayed = preDeal(view)
            clearPile(cleared = true)
            // Every round opens on the light side.
            sideEffects?.launch { darkness.animateTo(0f, tween(600)) }
            anchors.keys.removeAll { it is Anchor.HandCard }
            awaitAnchor(Anchor.DrawPile)
        }
        var dealt = false
        for (event in update.events) {
            if (event is EventView.Dealt) {
                if (!dealt) deal(update.events.filterIsInstance<EventView.Dealt>(), view, feedback)
                dealt = true
                continue
            }
            val cue = cueFor(event, view.you)
            val pan = seatOf(event)?.let(::panFor) ?: 0f
            val callout = announcementFor(event, view, update.events)
            val seatStamps = seatStampsFor(event, view.you)
            // A played card is called out as it lands; a picked color or a CLASH call straight away.
            if (event !is EventView.CardPlayed) callout?.let { announce(it, feedback) }
            // Stamps land first; the event's own animation (cards flying to the victim) starts as they hit.
            val stamped = seatStamps.isNotEmpty()
            // Sounds and buzzes land with the thing they're about: a stamp's hit, a card reaching the pile.
            if (!stamped) {
                feedback.sound(cue, pan)
                if (buzzesOnArrival(event)) arrivalBuzz = cue?.buzz else feedback.buzz(cue?.buzz)
            }
            coroutineScope {
                seatStamps.forEach { launch { stamp(it, view.you) } }
                if (stamped) {
                    delay(scaled(STAMP_IMPACT_MILLIS))
                    feedback.cue(cue, pan)
                }
                animate(event, view, feedback)
            }
            // Nothing arrived (no slot on screen, effects cut short): buzz anyway, just late.
            arrive(feedback)
            if (event is EventView.CardPlayed) callout?.let { announce(it, feedback) }
        }
    }

    private fun commit(view: PlayerView, feedback: Feedback) {
        val before = displayed
        displayed = view
        hiddenCards.clear()
        incomingCards.clear()
        // A round whose effects were skipped still shouldn't leave last round's cards on the pile.
        if (before != null && before.round != view.round) clearPile(cleared = false)
        placeOnPile(view.topCard)
        // Effects skipped or cut short still leave the table lit for the side it's on.
        val lit = if (view.side == Side.DARK) 1f else 0f
        if (darkness.value != lit && !darkness.isRunning) sideEffects?.launch { darkness.snapTo(lit) }
        if (tableTurn.value != 0f && !tableTurn.isRunning) sideEffects?.launch { tableTurn.snapTo(0f) }
        if (riffle.value != 0f && !riffle.isRunning) sideEffects?.launch { riffle.snapTo(0f) }
        if (before != null && before.round == view.round && before.current != view.current && view.phase == PhaseKind.TURN) {
            sweepTurn(before.current, view.current)
        }
        val turnStarts = view.isYourTurn && view.phase == PhaseKind.TURN &&
            (before == null || !before.isYourTurn || before.round != view.round || before.phase != PhaseKind.TURN)
        if (turnStarts) feedback.cue(YOUR_TURN_CUE)
    }

    private suspend fun animate(event: EventView, view: PlayerView, feedback: Feedback) {
        when (event) {
            is EventView.RoundStarted -> delay(scaled(350L))
            is EventView.StarterFlipped -> {
                fly(event.card, Anchor.DrawPile, Anchor.DiscardPile, toRotation = discardTilt(event.card), flips = true)
                land(event.card, feedback)
            }
            is EventView.CardPlayed -> {
                if (event.player == view.you) {
                    // A card scrolled out of sight in a big hand has no slot on screen; throw it from the hand instead.
                    val from = Anchor.HandCard(event.card.id).takeIf { it in anchors } ?: Anchor.Seat(view.you)
                    hiddenCards += event.card.id
                    fly(event.card, from, Anchor.DiscardPile, fromScale = HAND_SCALE, toRotation = discardTilt(event.card), spin = tossSpin(event.card))
                } else {
                    fly(event.card, Anchor.Seat(event.player), Anchor.DiscardPile, fromScale = SEAT_SCALE, toRotation = discardTilt(event.card), flips = true, spin = tossSpin(event.card))
                }
                land(event.card, feedback)
                if (event.card.face.isDraw) shakeTable()
            }
            is EventView.Drew -> {
                val cards = event.cards
                if (event.player == view.you && cards != null) {
                    drawIntoHand(cards, feedback)
                } else {
                    coroutineScope {
                        repeat(event.count.coerceAtMost(drawFlights())) { i ->
                            launch {
                                delay(scaled(i * 80L))
                                fly(null, Anchor.DrawPile, Anchor.Seat(event.player), weight = 0.9f, toScale = SEAT_SCALE, fadesOut = true)
                            }
                        }
                    }
                }
            }
            is EventView.Skipped -> Unit // its stamp is the whole effect
            is EventView.EveryoneSkipped -> {
                flash(Anchor.DiscardPile, "Sweep!", GameTheme.red)
                shakeTable()
            }
            is EventView.DiscardedAll -> {
                burst(Anchor.DiscardPile, GameTheme.cardColor(event.color))
                flash(Anchor.Seat(event.player), "-${event.cards.size}", GameTheme.green)
            }
            // The Drew event right behind it flies the cards over.
            is EventView.ColorRoulette -> flash(Anchor.DiscardPile, event.color.name.lowercase(), GameTheme.cardColor(event.color))
            is EventView.KnockedOut -> coroutineScope {
                launch { flash(Anchor.Seat(event.player), "OUT!", GameTheme.red) }
                launch { shakeTable() }
                if (event.player == view.you) launch { glowRed() }
            }
            is EventView.Reversed -> {
                val turn = if (event.direction == Direction.CLOCKWISE) 360f else -360f
                arrowSpin.animateTo(arrowSpin.value + turn, tween(scaled(550), easing = FastOutSlowInEasing))
            }
            is EventView.SideFlipped -> turnTableOver(event, view)
            is EventView.WildColorChosen -> burst(Anchor.DiscardPile, GameTheme.cardColor(event.color))
            is EventView.LastCardCalled -> flash(Anchor.Seat(event.player), "CLASH!", GameTheme.yellow)
            is EventView.PenaltyApplied -> coroutineScope {
                launch { flash(Anchor.Seat(event.player), "+${event.cards}", GameTheme.red) }
                if (event.player == view.you) launch { glowRed() }
            }
            is EventView.Challenged -> Unit // both players' stamps say it
            is EventView.HandsSwapped -> coroutineScope {
                launch { fly(null, Anchor.Seat(event.player), Anchor.Seat(event.target), fromScale = SEAT_SCALE, toScale = SEAT_SCALE) }
                launch { fly(null, Anchor.Seat(event.target), Anchor.Seat(event.player), fromScale = SEAT_SCALE, toScale = SEAT_SCALE) }
            }
            is EventView.HandsRotated -> flash(Anchor.DiscardPile, "Pass hands!", GameTheme.blue)
            is EventView.DeckReshuffled -> reshuffle()
            is EventView.RoundWon -> coroutineScope {
                // When this round also ends the game, GameWon right behind it throws the big confetti instead.
                if (event.player == view.you && view.phase != PhaseKind.GAME_OVER) celebrate(big = false)
                // Everyone sees who went out: a ring of light and a hop on the winner's seat.
                launch { burst(Anchor.Seat(event.player), GameTheme.highlight) }
                launch { cheerSeat(event.player) }
            }
            is EventView.GameWon -> celebrate(big = true)
            is EventView.Dealt -> Unit
        }
    }

    /**
     * Flip: the whole table swings round edge-on like a card, swaps to the other side while nobody can
     * see it, and swings back, while the lights go down (or come back up) around it.
     */
    private suspend fun turnTableOver(event: EventView.SideFlipped, view: PlayerView) = coroutineScope {
        val toDark = event.side == Side.DARK
        launch { darkness.animateTo(if (toDark) 1f else 0f, tween(scaled(TURN_MILLIS + 400), easing = FastOutSlowInEasing)) }
        tableTurn.animateTo(90f, tween(scaled(TURN_MILLIS / 2), easing = FastOutLinearInEasing))
        showOtherSide(event, view)
        tableTurn.snapTo(-90f)
        launch { burst(Anchor.DiscardPile, GameTheme.cardColor(event.top.color)) }
        if (toDark || event.bounced > 0) launch { shakeTable() }
        tableTurn.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
    }

    /**
     * What the table looks like the moment it's over: your cards' new faces, the sides the others now
     * face you with, and the pile's new top. Cards still to be drawn in this update stay out of it.
     */
    private fun showOtherSide(event: EventView.SideFlipped, view: PlayerView) {
        val shown = displayed ?: return
        val turned = view.hand.associateBy { it.id }
        displayed = shown.copy(
            side = event.side,
            activeColor = event.top.color,
            hand = shown.hand.map { turned[it.id] ?: it },
            seats = shown.seats.mapIndexed { i, seat ->
                val facing = view.seats.getOrNull(i)?.facing.orEmpty()
                if (facing.isEmpty()) seat else seat.copy(facing = facing.take(seat.cardCount))
            },
        )
        clearPile(cleared = false)
        placeOnPile(event.top)
    }

    /** A card to each player in turn; yours fly into their slots and turn over as they land. */
    private suspend fun deal(dealt: List<EventView.Dealt>, view: PlayerView, feedback: Feedback) = coroutineScope {
        val mine = dealt.firstOrNull { it.player == view.you }?.cards.orEmpty()
        val rounds = dealt.maxOf { it.count }
        var i = 0
        for (round in 0 until rounds) {
            for (d in dealt) {
                val card = if (d.player == view.you) mine.getOrNull(round) else null
                if (card == null && round >= (if (calm) 1 else DEAL_FLIGHTS_PER_PLAYER)) continue
                val wait = scaled(i++ * DEAL_GAP_MILLIS)
                launch {
                    delay(wait)
                    feedback.sfx(Sfx.DEAL, 0.5f, pan = panFor(d.player))
                    if (card != null) {
                        displayed?.let { if (it.hand.none { c -> c.id == card.id }) displayed = it.copy(hand = it.hand + card) }
                        incomingCards += card.id
                        flyIntoHand(card, weight = 0.85f)
                        incomingCards -= card.id
                    } else {
                        fly(null, Anchor.DrawPile, Anchor.Seat(d.player), weight = 0.8f, toScale = SEAT_SCALE, fadesOut = true)
                    }
                }
            }
        }
    }

    /**
     * The pile under the top card goes back into the deck: a few backs fly across, then the deck
     * fans out and snaps together. The top card stays where it is.
     */
    private suspend fun reshuffle() = coroutineScope {
        pileUnder.clear()
        launch { flash(Anchor.DrawPile, "Shuffled!", GameTheme.blue) }
        coroutineScope {
            repeat(if (calm) 1 else RESHUFFLE_FLIGHTS) { i ->
                launch {
                    delay(scaled(i * RESHUFFLE_GAP_MILLIS))
                    fly(null, Anchor.DiscardPile, Anchor.DrawPile, weight = 0.75f, spin = if (i % 2 == 0) 25f else -25f)
                }
            }
        }
        riffling = true
        try {
            riffle.animateTo(1f, tween(scaled(130), easing = FastOutSlowInEasing))
            riffle.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
        } finally {
            // Cut short, commit puts the deck back square.
            riffling = false
        }
    }

    /** Makes room in the hand first, then flies each drawn card into its slot. */
    private suspend fun drawIntoHand(cards: List<Card>, feedback: Feedback) = coroutineScope {
        val current = displayed ?: return@coroutineScope
        val fresh = cards.filter { card -> current.hand.none { it.id == card.id } }
        incomingCards += fresh.map { it.id }
        displayed = current.copy(hand = current.hand + fresh)
        fresh.forEachIndexed { i, card ->
            launch {
                if (i < drawFlights()) {
                    delay(scaled(i * 90L))
                    flyIntoHand(card)
                    if (i == 0) arrive(feedback)
                }
                incomingCards -= card.id
            }
        }
    }

    private suspend fun flyIntoHand(card: Card, weight: Float = 1f) {
        val slot = Anchor.HandCard(card.id)
        awaitAnchor(slot)
        fly(card, Anchor.DrawPile, slot, weight = weight, toScale = HAND_SCALE, toRotation = anchors[slot]?.rotation ?: 0f, flips = true)
    }

    private suspend fun fly(
        card: Card?,
        from: Anchor,
        to: Anchor,
        /** Under 1 for quick flicks like dealing, over 1 for something slower. */
        weight: Float = 1f,
        fromScale: Float = 1f,
        toScale: Float = 1f,
        toRotation: Float = 0f,
        flips: Boolean = false,
        fadesOut: Boolean = false,
        spin: Float = 0f,
    ) {
        val start = anchors[from] ?: anchors[Anchor.DrawPile] ?: return
        val fallback = center(to) ?: return
        // Timed by how far it goes, in card widths, so a short hop doesn't crawl and a long throw doesn't zip.
        val cardWidth = anchors[Anchor.DrawPile]?.bounds?.width?.takeIf { it > 0f } ?: (start.bounds.width.takeIf { it > 0f } ?: 1f)
        val millis = scaled((flightMillis((fallback - (start.center - layerOrigin)).getDistance() / cardWidth) * weight).toInt())
        val flight = Flight(
            card = card,
            from = start.center - layerOrigin,
            to = { center(to) ?: fallback },
            fromScale = fromScale,
            toScale = toScale,
            fromRotation = start.rotation,
            toRotation = toRotation,
            flips = flips,
            fadesOut = fadesOut,
            spin = if (calm) 0f else spin,
        )
        flights += flight
        try {
            flight.progress.animateTo(1f, tween(millis, easing = TOSS))
        } finally {
            flights -= flight
        }
    }

    /** Doesn't hold up the next event. */
    private fun announce(announcement: Announcement, feedback: Feedback) {
        feedback.say(announcement.spoken)
        bannerJob?.cancel()
        val shown = Banner(announcement)
        banner = shown
        bannerJob = sideEffects?.launch {
            try {
                shown.progress.animateTo(1f, tween(BANNER_MILLIS, easing = LinearEasing))
            } finally {
                if (banner === shown) banner = null
            }
        }
    }

    /** Draw cards and wilds come down harder: a deeper thud and a bigger bounce. */
    private fun land(card: Card, feedback: Feedback) {
        placeOnPile(card)
        val heavy = card.face.isDraw || card.face.isWild
        feedback.sfx(Sfx.LAND, pitch = if (heavy) 0.82f else 1f)
        arrive(feedback)
        sideEffects?.launch {
            pileBump.snapTo(if (heavy) 1.7f else 1f)
            pileBump.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
        }
    }

    /** Plays the buzz held back for this event's arrival, once. */
    private fun arrive(feedback: Feedback) {
        val buzz = arrivalBuzz ?: return
        arrivalBuzz = null
        feedback.buzz(buzz)
    }

    /** A light runs from the seat whose turn it was to the one whose turn it is. */
    private fun sweepTurn(from: Int, to: Int) {
        if (calm) return
        val start = center(Anchor.Seat(from)) ?: return
        val end = center(Anchor.Seat(to)) ?: return
        val middle = center(Anchor.DiscardPile) ?: return
        val sweep = TurnSweep(start, end, middle)
        sweeps += sweep
        sideEffects?.launch {
            try {
                sweep.progress.animateTo(1f, tween(scaled(SWEEP_MILLIS), easing = FastOutSlowInEasing))
            } finally {
                sweeps -= sweep
            }
        }
    }

    private fun drawFlights() = if (calm) 2 else MAX_DRAW_FLIGHTS

    private fun scaled(millis: Int): Int = (millis / pace).toInt()

    private fun scaled(millis: Long): Long = (millis / pace).toLong()

    /** -1 to 1 from where a seat sits across the screen, kept off the extremes so nothing is one-eared. */
    private fun panFor(seat: Int): Float {
        val at = center(Anchor.Seat(seat)) ?: return 0f
        val width = layerWidth.takeIf { it > 0f } ?: return 0f
        return ((at.x / width) * 2 - 1).coerceIn(-1f, 1f) * PAN_REACH
    }

    private fun placeOnPile(card: Card) {
        pileCleared = false
        val previous = pileTop
        if (previous?.id == card.id) return
        if (previous != null) {
            pileUnder += previous
            while (pileUnder.size > PILE_DEPTH) pileUnder.removeAt(0)
        }
        pileTop = card
    }

    private fun clearPile(cleared: Boolean) {
        pileTop = null
        pileUnder.clear()
        pileCleared = cleared
    }

    private suspend fun stamp(stamp: SeatStamp, you: Int) = coroutineScope {
        val at = center(Anchor.Seat(stamp.seat)) ?: return@coroutineScope
        val shown = StampFx(at, forYou = stamp.seat == you, stamp)
        stamps += shown
        launch { if (stamp.good) cheerSeat(stamp.seat) else joltSeat(stamp.seat) }
        try {
            shown.progress.animateTo(1f, tween(scaled(STAMP_MILLIS), easing = LinearEasing))
        } finally {
            stamps -= shown
        }
    }

    private suspend fun joltSeat(seat: Int) {
        joltedSeat = seat
        try {
            delay(scaled(STAMP_IMPACT_MILLIS)) // knocked as the stamp hits, not before
            wobble(jolt, 16f)
        } finally {
            joltedSeat = null
        }
    }

    private suspend fun cheerSeat(seat: Int) {
        cheeredSeat = seat
        try {
            delay(scaled(STAMP_IMPACT_MILLIS))
            cheer.snapTo(0f)
            cheer.animateTo(1f, tween(140))
            cheer.animateTo(0f, spring(dampingRatio = 0.3f, stiffness = Spring.StiffnessMedium))
        } finally {
            cheeredSeat = null
        }
    }

    private suspend fun flash(at: Anchor, text: String, color: Color) {
        val center = center(at) ?: return
        val flash = Flash(center, text, color)
        flashes += flash
        try {
            flash.progress.animateTo(1f, tween(scaled(700), easing = LinearEasing))
        } finally {
            flashes -= flash
        }
    }

    private suspend fun burst(at: Anchor, color: Color) {
        val center = center(at) ?: return
        val burst = Burst(center, color)
        bursts += burst
        try {
            burst.progress.animateTo(1f, tween(scaled(650), easing = FastOutSlowInEasing))
        } finally {
            bursts -= burst
        }
    }

    private suspend fun shakeTable() = wobble(shake, 18f)

    /**
     * A kick and a loose spring back to rest: one smooth, dying wobble about [amplitude] pixels wide.
     * The old stepped tweens through fixed offsets moved in straight lines and read as a stutter.
     */
    private suspend fun wobble(value: Animatable<Float, AnimationVector1D>, amplitude: Float) {
        value.snapTo(0f)
        val kick = if (Random.nextBoolean()) 1f else -1f
        value.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = WOBBLE_STIFFNESS), initialVelocity = kick * amplitude * WOBBLE_OMEGA)
    }

    private suspend fun glowRed() {
        penaltyGlow.animateTo(1f, tween(120))
        penaltyGlow.animateTo(0f, tween(500))
    }

    private fun celebrate(big: Boolean) {
        bigConfetti = big && !calm
        confettiBursts++
    }

    private fun center(anchor: Anchor): Offset? = anchors[anchor]?.center?.minus(layerOrigin)

    private fun preDeal(view: PlayerView) = view.copy(
        hand = emptyList(),
        playable = emptySet(),
        seats = view.seats.map { it.copy(cardCount = 0, calledLastCard = false) },
        phase = PhaseKind.TURN,
        winner = null,
        roundPoints = null,
        pendingDraw = 0,
        exposedPlayer = null,
        canDraw = false,
        canPass = false,
        canCallLastCard = false,
        canChallenge = false,
    )

    /** Anchors only exist once their composable has laid out, which can lag a frame or two behind the state. */
    private suspend fun awaitAnchor(anchor: Anchor) {
        withTimeoutOrNull(500) {
            while (anchor !in anchors) delay(16)
        }
    }

    companion object {
        /** Past this many updates behind, effects are skipped outright; below it they speed up. */
        private const val MAX_BACKLOG = 6
        private const val SWEEP_MILLIS = 420
        private const val PAN_REACH = 0.6f
        private const val WOBBLE_STIFFNESS = 1500f
        /** sqrt(stiffness): the spring's natural frequency, which turns an amplitude into a kick. */
        private const val WOBBLE_OMEGA = 38.7f
        private const val MAX_QUEUED = 32
        private const val MAX_DRAW_FLIGHTS = 5
        private const val DEAL_FLIGHTS_PER_PLAYER = 3
        private const val DEAL_GAP_MILLIS = 55L
        private const val RESHUFFLE_FLIGHTS = 4
        private const val RESHUFFLE_GAP_MILLIS = 70L
        private const val PILE_DEPTH = 3
        private const val BANNER_MILLIS = 1400
        private const val STAMP_MILLIS = 1150
        private const val STAMP_IMPACT_MILLIS = 170L
        private const val MAX_REACTIONS = 12
        private const val TURN_MILLIS = 560
        private val HAND_SCALE = HAND_CARD_WIDTH / TABLE_CARD_WIDTH
        private const val SEAT_SCALE = 0.42f
        /** Quick off the hand, gentle into place. */
        private val TOSS = CubicBezierEasing(0.2f, 0.7f, 0.25f, 1f)

        /** Effects run this much faster with [backlog] updates still waiting behind the one playing. */
        fun paceFor(backlog: Int): Float = when {
            backlog <= 0 -> 1f
            backlog == 1 -> 1.35f
            backlog == 2 -> 1.7f
            else -> 2.2f
        }

        /** Flight time for a throw [cardWidths] long: a hop next door is quick, a cross-table toss takes longer. */
        fun flightMillis(cardWidths: Float): Int = (200 + 60 * cardWidths).toInt().coerceIn(240, 540)

        /** Which way a thrown card twirls in the air: steady per card, so it doesn't flicker between plays. */
        fun tossSpin(card: Card): Float = if (card.id % 2 == 0) TOSS_SPIN else -TOSS_SPIN

        private const val TOSS_SPIN = 18f

        /** A steady little tilt per card, so the discard pile looks tossed rather than stacked. */
        fun discardTilt(card: Card): Float = ((card.id * 7919) % 25 - 12).toFloat()
    }
}
