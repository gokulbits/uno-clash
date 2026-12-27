package dev.colorclash.app.ui.game

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.colorclash.app.colorClash
import dev.colorclash.app.data.FeedbackSettings
import dev.colorclash.app.data.PlaySettings
import dev.colorclash.app.feedback.Buzz
import dev.colorclash.app.ui.components.AvatarBadge
import dev.colorclash.app.ui.components.BigButton
import dev.colorclash.app.ui.components.ButtonLabel
import dev.colorclash.app.ui.components.ButtonTone
import dev.colorclash.app.ui.components.RoundButton
import dev.colorclash.app.ui.components.RoundIconButton
import dev.colorclash.app.ui.components.HintText
import dev.colorclash.app.ui.components.SheetSurface
import dev.colorclash.app.ui.components.SmallButton
import dev.colorclash.app.ui.components.Tag
import dev.colorclash.app.ui.components.Toast
import dev.colorclash.app.ui.components.chevronIcon
import dev.colorclash.app.ui.components.colorDotsIcon
import dev.colorclash.app.ui.components.offlineIcon
import dev.colorclash.app.ui.components.robotIcon
import dev.colorclash.app.ui.components.smileIcon
import dev.colorclash.app.ui.game.fx.Anchor
import dev.colorclash.app.ui.game.fx.FxLayer
import dev.colorclash.app.ui.game.fx.TableFx
import dev.colorclash.app.ui.room.RulesDialog
import dev.colorclash.app.ui.settings.QuickSettingsDialog
import dev.colorclash.app.ui.theme.GameTheme
import dev.colorclash.app.ui.theme.LocalTableStyle
import dev.colorclash.protocol.PhaseKind
import dev.colorclash.protocol.REACTION_GAP_MILLIS
import dev.colorclash.protocol.PlayerIntent
import dev.colorclash.protocol.PlayerView
import dev.colorclash.protocol.SeatView
import dev.colorclash.rules.Card
import dev.colorclash.rules.Direction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil

/** The game table. Every move goes to the host as an intent; this only ever shows what the host sent back. */
@Composable
fun GameScreen(
    view: PlayerView,
    fx: TableFx,
    log: List<String>,
    history: List<RoundResult>,
    notice: String?,
    isHost: Boolean,
    feedback: FeedbackSettings,
    onFeedbackChange: (FeedbackSettings) -> Unit,
    play: PlaySettings,
    onPlayChange: (PlaySettings) -> Unit,
    recentPlays: List<RecentPlay>,
    onIntent: (PlayerIntent) -> Unit,
    onReact: (Int) -> Unit,
    onNextRound: () -> Unit,
    onRematch: () -> Unit,
    onResume: () -> Unit,
    onBackToLobby: () -> Unit,
    onLeave: () -> Unit,
    onTick: () -> Unit,
    onColorTap: () -> Unit,
    /** The phone is short on memory, saving battery or running warm: nothing moves unless something happens. */
    calm: Boolean = false,
) {
    // One slow heartbeat for the whole table; see TableClock.
    val clock = rememberTableClock(running = view.phase.isLive(), calm = calm)
    CompositionLocalProvider(
        LocalColorShapes provides play.colorShapes,
        LocalTableClock provides clock,
        LocalPulse provides clock.pulse,
        LocalCardSide provides view.side,
    ) {
        GameTable(
            view, fx, log, history, notice, isHost, feedback, onFeedbackChange, play, onPlayChange, recentPlays,
            onIntent, onReact, onNextRound, onRematch, onResume, onBackToLobby, onLeave, onTick, onColorTap,
        )
    }
}

@Composable
private fun GameTable(
    view: PlayerView,
    fx: TableFx,
    log: List<String>,
    history: List<RoundResult>,
    notice: String?,
    isHost: Boolean,
    feedback: FeedbackSettings,
    onFeedbackChange: (FeedbackSettings) -> Unit,
    play: PlaySettings,
    onPlayChange: (PlaySettings) -> Unit,
    recentPlays: List<RecentPlay>,
    onIntent: (PlayerIntent) -> Unit,
    onReact: (Int) -> Unit,
    onNextRound: () -> Unit,
    onRematch: () -> Unit,
    onResume: () -> Unit,
    onBackToLobby: () -> Unit,
    onLeave: () -> Unit,
    onTick: () -> Unit,
    onColorTap: () -> Unit,
) {
    val controls = tableControls(view)
    var showPeek by remember { mutableStateOf(false) }
    var showScores by remember { mutableStateOf(false) }
    // Flip turns every hand outward, so a seat can be opened to see what it's facing you with.
    var facingSeat by remember { mutableStateOf<Int?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showRules by remember { mutableStateOf(false) }
    var showReactions by remember { mutableStateOf(false) }
    // The host rations reactions; grey the button out on the same numbers so a drop is never a surprise.
    var reactionsSent by remember { mutableIntStateOf(0) }
    var canReact by remember { mutableStateOf(true) }
    LaunchedEffect(reactionsSent) {
        if (reactionsSent == 0) return@LaunchedEffect
        canReact = false
        delay(REACTION_GAP_MILLIS)
        canReact = true
    }
    val roundOver = view.phase == PhaseKind.ROUND_OVER || view.phase == PhaseKind.GAME_OVER
    // Closing the scoreboard lasts until the next round ends; then it opens again by itself.
    var scoresClosed by remember(view.round, view.phase) { mutableStateOf(false) }
    BackHandler(enabled = roundOver && !scoresClosed) { scoresClosed = true }

    Box(Modifier.fillMaxSize()) {
        if (view.settings.rules.flip) DarkSideBackdrop(fx)
        Column(
            Modifier.fillMaxSize().graphicsLayer {
                translationX = fx.shake.value
                rotationY = fx.tableTurn.value
                cameraDistance = 14f * density
            },
        ) {
            TableTopBar(
                view,
                onLeave = onLeave,
                onRules = { showRules = true },
                onSettings = { showSettings = true },
                // At the end of a round the real scoreboard is the one to bring back.
                onScores = { if (roundOver) scoresClosed = false else showScores = true },
            )

            Box(Modifier.fillMaxWidth().weight(1f)) {
                // The opponents sit round the far end of the table; you're at the near end, below it.
                TableFelt(
                    clockwise = view.direction == Direction.CLOCKWISE,
                    fx = fx,
                    modifier = Modifier.matchParentSize().padding(start = 8.dp, end = 8.dp, top = FELT_TOP, bottom = 2.dp),
                )
                Column(Modifier.fillMaxSize()) {
                    OpponentsArc(
                        view = view,
                        fx = fx,
                        next = nextSeat(view),
                        catchTarget = controls.catchTarget,
                        onCatch = { onIntent(PlayerIntent.Catch(it)) },
                        onPeek = { facingSeat = it },
                        modifier = Modifier.fillMaxWidth().height(200.dp),
                    )

                    CenterTable(
                        view = view,
                        fx = fx,
                        controls = controls,
                        onDraw = { onIntent(PlayerIntent.Draw) },
                        onPeek = { showPeek = true },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            }

            YouRow(view, log, onTick = onTick, onLog = { showPeek = true })

            Box(Modifier.fillMaxWidth()) {
                val sides = Modifier.padding(horizontal = REACTION_BUTTON_SIZE)
                if (roundOver && scoresClosed) {
                    RoundOverBar(
                        gameOver = view.phase == PhaseKind.GAME_OVER,
                        isHost = isHost,
                        onScores = { scoresClosed = false },
                        onNextRound = onNextRound,
                        onRematch = onRematch,
                        modifier = sides,
                    )
                } else {
                    ActionBar(view, controls, onIntent, sides)
                }
                SortSwitch(
                    byNumber = play.sortByNumber,
                    onToggle = { onPlayChange(play.copy(sortByNumber = !play.sortByNumber)) },
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
                )
                ReactionButton(
                    open = showReactions,
                    enabled = canReact,
                    onClick = { if (canReact) showReactions = !showReactions else showReactions = false },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
                )
            }

            Hand(view, fx, play, onPlay = { onIntent(PlayerIntent.Play(it)) })
        }

        // Always shown and always the same, so it never hints when to press it. Out of turn it does nothing.
        if (!roundOver) {
            ClashBuzzer(
                onPress = { if (controls.canCallLastCard) onIntent(PlayerIntent.CallLastCard) },
                // Docked at the right end of your row, centred on it.
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 4.dp, bottom = HAND_HEIGHT + ACTION_BAR_HEIGHT + YOU_ROW_HEIGHT / 2 - BUZZER_SIZE * 0.65f),
            )
        }

        FxLayer(fx)

        // Timed out too often: a bot has your seat until you say you're back.
        val you = view.seats[view.you].info
        if (you.botControlled && you.connected && view.phase.isLive()) {
            AwayBanner(onResume, Modifier.align(Alignment.Center))
        }

        if (showReactions && canReact) {
            ReactionTray(
                onPick = {
                    onReact(it)
                    reactionsSent++
                    showReactions = false
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = HAND_HEIGHT + ACTION_BAR_HEIGHT),
            )
        }

        if (showPeek) RecentPlays(view, recentPlays, onDismiss = { showPeek = false })
        if (showScores && !roundOver) Standings(view, history, onDismiss = { showScores = false })
        // Gone the moment that hand stops facing outward, so it can't sit there showing a stale one.
        val peeking = facingSeat?.takeIf { view.seats.getOrNull(it)?.facing?.isNotEmpty() == true }
        LaunchedEffect(peeking) { if (peeking == null) facingSeat = null }
        peeking?.let { seat ->
            FacingHand(view.nameOf(seat), view.seats[seat].facing, onDismiss = { facingSeat = null })
        }
        if (controls.pickingColor) {
            ColorPicker(
                view.hand,
                view.side,
                caughtUp = { fx.caughtUp },
                onPick = { onIntent(PlayerIntent.ChooseColor(it)) },
                onTap = onColorTap,
            )
        }
        if (controls.pickingSwapTarget) SwapPicker(view, onPick = { onIntent(PlayerIntent.SwapWith(it)) })
        if (roundOver && !scoresClosed) {
            ScoreBoard(view, controls.headline, history, isHost, onNextRound, onRematch, onBackToLobby, onLeave, onClose = { scoresClosed = true })
        }

        notice?.let { Toast(it, Modifier.align(Alignment.Center)) }
    }

    if (showSettings) QuickSettingsDialog(feedback, onFeedbackChange, play, onPlayChange, onDismiss = { showSettings = false })
    if (showRules) {
        RulesDialog(view.settings, onDismiss = { showRules = false }) {
            BigButton("Got it", ButtonTone.PRIMARY, { showRules = false })
        }
    }
}

@Composable
private fun OpponentsArc(
    view: PlayerView,
    fx: TableFx,
    next: Int?,
    catchTarget: Int?,
    onCatch: (Int) -> Unit,
    onPeek: (Int) -> Unit,
    modifier: Modifier,
) {
    val opponents = opponentOrder(view)
    val positions = arcPositions(opponents.size)
    BoxWithConstraints(modifier.padding(horizontal = 4.dp)) {
        // Narrower when five won't fit side by side; the fan inside stays centred.
        val seatWidth = seatWidth(opponents.size, maxWidth.value, SEAT_WIDTH.value).dp
        val seatHeight = 136.dp
        opponents.forEachIndexed { i, seat ->
            val (fx0, fy) = positions[i]
            val x = (maxWidth - seatWidth) * fx0
            // The outer seats hang below the strip, down the table's sides; nothing clips them.
            val y = (maxHeight - seatHeight) * fy.coerceAtLeast(0f)
            OpponentSeat(
                seat = view.seats[seat],
                isCurrent = seat == view.current && view.phase.isLive(),
                isNext = seat == next && seat != view.current,
                turnMillisLeft = view.turnMillisLeft.takeIf { seat == view.current },
                turnSeconds = view.settings.turnTimerSeconds,
                canCatch = catchTarget == seat,
                onCatch = { onCatch(seat) },
                onPeek = if (view.seats[seat].facing.isEmpty()) null else ({ onPeek(seat) }),
                modifier = Modifier
                    .offset(x, y)
                    .width(seatWidth)
                    .then(fx.anchor(Anchor.Seat(seat)))
                    .graphicsLayer {
                        if (fx.joltedSeat == seat) translationX = fx.jolt.value
                        if (fx.cheeredSeat == seat) {
                            translationY = -14.dp.toPx() * fx.cheer.value
                            scaleX = 1f + 0.12f * fx.cheer.value
                            scaleY = 1f + 0.12f * fx.cheer.value
                        }
                    },
            )
        }
    }
}

@Composable
private fun OpponentSeat(
    seat: SeatView,
    isCurrent: Boolean,
    isNext: Boolean,
    turnMillisLeft: Long?,
    turnSeconds: Int?,
    canCatch: Boolean,
    onCatch: () -> Unit,
    /** Set when this hand faces outward: opens it in full, since the fan is too small to read. */
    onPeek: (() -> Unit)?,
    modifier: Modifier,
) {
    val pulse = LocalPulse.current
    // A plate under whoever's playing (yellow) and whoever's next (blue). Only those two: with five
    // opponents the seats overlap, and a plate on every one turned the arc into a pile of boxes.
    // The plate fades and recolors as the turn moves on instead of popping, so the eye can follow it.
    // Both values are read only while drawing, so the fade doesn't recompose the seat.
    val plateOn by animateFloatAsState(if (isCurrent || isNext) 1f else 0f, tween(PLATE_FADE_MILLIS), label = "plate")
    val plateEdge by animateColorAsState(if (isNext && !isCurrent) GameTheme.blue else GameTheme.highlight, tween(PLATE_FADE_MILLIS), label = "plateEdge")
    Column(
        modifier
            .alpha(if (seat.knockedOut) 0.5f else 1f)
            .drawWithCache {
                val outline = SEAT_SHAPE.createOutline(size, layoutDirection, this)
                val edge = Stroke(2.dp.toPx())
                onDrawBehind {
                    val on = plateOn
                    if (on > 0.01f) {
                        drawOutline(outline, GameTheme.shadow, alpha = 0.32f * on)
                        drawOutline(outline, plateEdge, alpha = on, style = edge)
                    }
                }
            }
            .padding(top = 6.dp, bottom = 4.dp)
            .then(
                if (onPeek != null) {
                    Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onPeek)
                } else {
                    Modifier
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isCurrent) TurnRing(turnMillisLeft, turnSeconds, size = 58.dp)
            AvatarBadge(
                seat.info,
                size = 46.dp,
                ring = if (isCurrent) GameTheme.highlight else null,
                modifier = if (isCurrent) Modifier.pulsing(pulse) else Modifier,
            )
            if (isNext) {
                Tag("NEXT", GameTheme.blue, Modifier.align(Alignment.TopStart).offset(x = (-12).dp, y = (-4).dp))
            }
            // Beside the avatar rather than after the name, where a long name would ellipsize it away.
            when {
                seat.info.botControlled -> SeatMark(Modifier.align(Alignment.BottomEnd)) { robotIcon(it) }
                !seat.info.connected -> SeatMark(Modifier.align(Alignment.BottomEnd)) { offlineIcon(it) }
            }
        }
        Box(contentAlignment = Alignment.Center) {
            HandFan(seat.cardCount, Modifier.offset(y = (-8).dp), facing = seat.facing)
            // The clip says the fan opens, and takes no height of its own: the seats are already tight.
            // Always shown: big hands bunch up in the fan, and the count is what you're watching.
            if (onPeek != null) {
                PeekClip(seat.cardCount, Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = (-6).dp), onPeek)
            } else if (!seat.knockedOut) {
                CountChip(seat.cardCount, Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = (-6).dp))
            }
        }
        // Dark so it reads over anything; yellow on their turn.
        Tag(
            seat.info.name,
            GameTheme.scrim,
            Modifier.offset(y = (-6).dp),
            color = if (isCurrent) GameTheme.highlight else GameTheme.text,
            style = MaterialTheme.typography.labelMedium,
        )
        when {
            seat.knockedOut -> Tag("OUT", GameTheme.danger)
            canCatch -> Tag(
                "CATCH!",
                GameTheme.danger,
                Modifier
                    .pulsing(pulse, 1.15f)
                    .clip(GameTheme.tagShape)
                    .clickable(role = Role.Button, onClick = onCatch),
                style = MaterialTheme.typography.labelMedium,
            )
            seat.cardCount == 1 && seat.calledLastCard -> Tag("CLASH", GameTheme.highlight)
        }
    }
}

/** The tab on an outward-facing fan: the count, and a nudge that it opens. */
@Composable
private fun PeekClip(count: Int, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .clip(GameTheme.tagShape)
            .background(GameTheme.scrim)
            .border(1.dp, GameTheme.glassEdge, GameTheme.tagShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("$count", color = GameTheme.highlight, style = MaterialTheme.typography.labelMedium)
        Canvas(Modifier.size(8.dp)) { chevronIcon(GameTheme.mutedText) }
    }
}

@Composable
private fun CountChip(count: Int, modifier: Modifier) {
    Text(
        "$count",
        modifier
            .clip(GameTheme.tagShape)
            .background(GameTheme.scrim)
            .border(1.dp, GameTheme.glassEdge, GameTheme.tagShape)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        color = if (count == 1) GameTheme.danger else GameTheme.text,
        style = MaterialTheme.typography.labelMedium,
    )
}

/** A small badge on a seat's avatar saying something's up with that player. */
@Composable
private fun SeatMark(modifier: Modifier, icon: DrawScope.(Color) -> Unit) {
    Box(
        modifier
            .offset(x = 6.dp, y = 2.dp)
            .size(20.dp)
            .clip(CircleShape)
            .background(GameTheme.ink)
            .border(1.dp, GameTheme.glassEdge, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(13.dp)) { icon(GameTheme.text) }
    }
}

@Composable
private fun CenterTable(
    view: PlayerView,
    fx: TableFx,
    controls: TableControls,
    onDraw: () -> Unit,
    onPeek: () -> Unit,
    modifier: Modifier,
) {
    val pulse = LocalPulse.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(
                Modifier
                    .then(fx.anchor(Anchor.DrawPile))
                    .then(if (controls.canDraw) Modifier.pulsing(pulse, 1.05f) else Modifier),
            ) {
                // A couple of cards peeking out underneath, so it reads as a deck. A reshuffle fans them
                // out to either side and snaps them back (read in the layer, so it only redraws).
                if (view.drawPileCount > 2 || fx.riffling) {
                    CardBack(TABLE_CARD_WIDTH, Modifier.offset(3.dp, 5.dp).riffled(fx, -1f), elevation = 1.dp)
                }
                if (view.drawPileCount > 1 || fx.riffling) {
                    CardBack(TABLE_CARD_WIDTH, Modifier.offset(1.5.dp, 2.5.dp).riffled(fx, 1f), elevation = 1.dp)
                }
                Box(
                    Modifier
                        .graphicsLayer { translationY = -RIFFLE_LIFT.toPx() * fx.riffle.value }
                        .clip(PILE_SHAPE)
                        .then(if (controls.canDraw) Modifier.border(3.dp, GameTheme.highlight, PILE_SHAPE) else Modifier)
                        .clickable(enabled = controls.canDraw, onClick = onDraw),
                ) {
                    CardBack(TABLE_CARD_WIDTH, elevation = 3.dp)
                    Tag(view.drawPileCount.toString(), GameTheme.scrim, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
                }
            }

            // The mat reaches 35dp past the card, so the piles keep their distance.
            Spacer(Modifier.size(40.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = fx.anchor(Anchor.DiscardPile).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onPeek),
            ) {
                // The active color, which matters most after a wild, glowing out from under the cards.
                ColorAura(
                    color = view.activeColor,
                    beat = (fx.pileTop ?: view.topCard).id.takeUnless { fx.pileCleared },
                    cardWidth = TABLE_CARD_WIDTH,
                )
                fx.pileUnder.forEach { card ->
                    key(card.id) { CardFace(card, TABLE_CARD_WIDTH, Modifier.graphicsLayer { rotationZ = TableFx.discardTilt(card) }, elevation = 1.dp) }
                }
                if (!fx.pileCleared) {
                    val top = fx.pileTop ?: view.topCard
                    key(top.id) {
                        CardFace(
                            top,
                            TABLE_CARD_WIDTH,
                            Modifier.graphicsLayer {
                                // The bump's spring swings past zero, so the card twists a touch and settles.
                                rotationZ = TableFx.discardTilt(top) + LAND_TWIST * fx.pileBump.value
                                val bump = 1f + 0.06f * fx.pileBump.value
                                scaleX = bump
                                scaleY = bump
                            },
                            elevation = 3.dp,
                        )
                    }
                }
            }
        }
        Text(
            controls.headline,
            Modifier
                .padding(top = 12.dp, start = 16.dp, end = 16.dp)
                .then(if (view.isYourTurn && view.phase.isLive()) Modifier.pulsing(pulse, 1.04f) else Modifier),
            style = MaterialTheme.typography.titleLarge,
            color = if (view.isYourTurn) GameTheme.highlight else GameTheme.text,
            textAlign = TextAlign.Center,
        )
        if (view.pendingDraw > 0) {
            // A stack that's still growing beats like the headline, so it reads as a threat.
            Tag("+${view.pendingDraw} waiting", GameTheme.danger, Modifier.padding(top = 4.dp).pulsing(pulse, 1.1f), style = MaterialTheme.typography.labelMedium)
        }
        if (nextSeat(view) == view.you && !view.isYourTurn) {
            HintText("You're up next")
        }
    }
}

/** Your place at the near end of the table: you, your turn clock, and the last moves (tap for the cards). */
@Composable
private fun YouRow(view: PlayerView, log: List<String>, onTick: () -> Unit, onLog: () -> Unit) {
    val pulse = LocalPulse.current
    val you = view.seats[view.you]
    val yourTurn = view.isYourTurn && view.phase.isLive()
    Row(
        // Kept clear of the CLASH buzzer, which docks at its right end.
        Modifier.fillMaxWidth().height(YOU_ROW_HEIGHT).padding(start = 12.dp, end = BUZZER_SIZE + 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            if (yourTurn) {
                TurnRing(view.turnMillisLeft, view.settings.turnTimerSeconds, size = 52.dp, secondsBadge = true, onFinalSeconds = onTick)
            }
            AvatarBadge(
                you.info,
                size = 40.dp,
                ring = if (yourTurn) GameTheme.highlight else null,
                modifier = if (yourTurn) Modifier.pulsing(pulse) else Modifier,
            )
        }
        Row(
            Modifier
                .weight(1f)
                .clip(LOG_SHAPE)
                .background(GameTheme.panel)
                .border(1.dp, GameTheme.glassEdge, LOG_SHAPE)
                .clickable(onClickLabel = "Recent plays", role = Role.Button, onClick = onLog)
                .padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                val lines = log.takeLast(2)
                if (lines.isEmpty()) {
                    Text(you.info.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                lines.forEachIndexed { i, line ->
                    Text(
                        line,
                        color = if (i == lines.lastIndex) GameTheme.text else GameTheme.mutedText,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Canvas(Modifier.size(12.dp)) { chevronIcon(GameTheme.mutedText) }
        }
    }
}

@Composable
private fun ActionBar(view: PlayerView, controls: TableControls, onIntent: (PlayerIntent) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (controls.canChallenge) SmallButton("Challenge!", ButtonTone.DANGER, { onIntent(PlayerIntent.Challenge) })
        if (controls.canDraw && view.pendingDraw > 0) SmallButton(controls.drawLabel, ButtonTone.ACTION, { onIntent(PlayerIntent.Draw) })
        if (controls.canKeep) SmallButton("Keep it", ButtonTone.ACTION, { onIntent(PlayerIntent.Pass) })
        controls.catchTarget?.let { target ->
            SmallButton("Catch ${view.nameOf(target)}!", ButtonTone.DANGER, { onIntent(PlayerIntent.Catch(target)) })
        }
    }
}

@Composable
private fun AwayBanner(onResume: () -> Unit, modifier: Modifier) {
    SheetSurface(modifier) {
        Canvas(Modifier.size(44.dp)) { robotIcon(GameTheme.text) }
        Text("You ran out of time a few turns in a row, so a bot is playing for you.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        BigButton("I'm back!", ButtonTone.PRIMARY, onResume)
    }
}

/** With the scoreboard closed: a way back to it, and for the host, a way on. */
@Composable
private fun RoundOverBar(
    gameOver: Boolean,
    isHost: Boolean,
    onScores: () -> Unit,
    onNextRound: () -> Unit,
    onRematch: () -> Unit,
    modifier: Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SmallButton("Scores", ButtonTone.QUIET, onScores)
        if (isHost) {
            if (gameOver) {
                SmallButton("Play again", ButtonTone.PRIMARY, onRematch)
            } else {
                SmallButton("Next round", ButtonTone.PRIMARY, onNextRound)
            }
        }
    }
}

/**
 * Your hand as an overlapping fan. Each item only takes a slice of width and lets its card
 * spill over the next, so the lazy row can animate cards in, out and around as the hand changes.
 */
@Composable
private fun Hand(view: PlayerView, fx: TableFx, play: PlaySettings, onPlay: (Int) -> Unit) {
    val cards = sortHand(view.hand, play.sortByNumber).filter { it.id !in fx.hiddenCards }
    var selected by remember { mutableStateOf<Int?>(null) }
    if (selected != null && selected !in view.playable) selected = null
    val mid = (cards.size - 1) / 2f
    val tilt = if (cards.size <= 1) 0f else (30f / cards.size).coerceAtMost(5f)
    val slice = if (cards.size > 6) HAND_CARD_WIDTH - 36.dp else HAND_CARD_WIDTH - 22.dp
    val feedback = LocalContext.current.colorClash.feedback
    val yourTurn = view.isYourTurn
    LazyRow(
        Modifier
            .fillMaxWidth()
            .height(HAND_HEIGHT)
            .then(fx.anchor(Anchor.Seat(view.you)))
            .graphicsLayer {
                if (fx.joltedSeat == view.you) translationX = fx.jolt.value
                if (fx.cheeredSeat == view.you) translationY = -14.dp.toPx() * fx.cheer.value
            },
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp + HAND_CARD_WIDTH - slice, top = 24.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(0.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom,
    ) {
        itemsIndexed(cards, key = { _, card -> card.id }) { i, card ->
            val rotation = (i - mid) * tilt
            // The thrown card is already flying from its slot, so it mustn't fade out there too.
            Box(Modifier.animateItem(fadeOutSpec = null, placementSpec = spring<IntOffset>(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)).width(slice)) {
                DisposableEffect(card.id) { onDispose { fx.forget(Anchor.HandCard(card.id)) } }
                HandCard(
                    card = card,
                    playable = card.id in view.playable,
                    // Off turn nothing's playable anyway, so the hand stays in full color.
                    dimmed = view.isYourTurn && card.id !in view.playable,
                    rotation = rotation,
                    drop = (abs(i - mid) * abs(i - mid) * 1.2f).dp.coerceAtMost(18.dp),
                    incoming = { card.id in fx.incomingCards },
                    selected = selected == card.id,
                    onTap = {
                        if (!play.tapToSelect || selected == card.id) {
                            selected = null
                            onPlay(card.id)
                        } else {
                            selected = card.id
                        }
                    },
                    onPlay = {
                        selected = null
                        onPlay(card.id)
                    },
                    // A card that can't go: a little buzz on your turn, where it's a real "no"; off turn just the rattle.
                    onRefused = { if (yourTurn) feedback.buzz(Buzz.TICK) },
                    anchor = fx.anchor(Anchor.HandCard(card.id), rotation, pivotY = HAND_PIVOT),
                    modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true),
                )
            }
        }
    }
}

@Composable
private fun HandCard(
    card: Card,
    playable: Boolean,
    dimmed: Boolean,
    rotation: Float,
    drop: Dp,
    incoming: () -> Boolean,
    selected: Boolean,
    onTap: () -> Unit,
    onPlay: () -> Unit,
    onRefused: () -> Unit,
    anchor: Modifier,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    // Under your finger the card rises a little and swells; let go and it springs back.
    val squeeze by animateFloatAsState(
        if (pressed) 1f else 0f,
        spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    // Side-to-side rattle for a tap on a card that can't be played.
    val refuse = remember { Animatable(0f) }
    // A card that just flew in lands with a little bounce instead of simply appearing.
    val settle = remember { Animatable(0f) }
    val landed by remember(card.id) { derivedStateOf { !incoming() } }
    var flewIn by remember(card.id) { mutableStateOf(false) }
    LaunchedEffect(landed) {
        if (!landed) {
            flewIn = true
        } else if (flewIn) {
            flewIn = false
            // Starts where the flight left it and dips on with the same downward push: no jump.
            settle.snapTo(0f)
            settle.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium), initialVelocity = -SETTLE_KICK)
        }
    }
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val playThreshold = with(LocalDensity.current) { 70.dp.toPx() }
    val refuseKick = with(LocalDensity.current) { REFUSE_SHAKE.toPx() } * REFUSE_OMEGA
    val lift by animateDpAsState(
        when {
            selected -> (-34).dp
            playable -> (-14).dp
            else -> 0.dp
        },
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
        label = "lift",
    )
    val sink by animateDpAsState(drop, spring(stiffness = Spring.StiffnessMediumLow), label = "drop")
    val tilt by animateFloatAsState(rotation, spring(stiffness = Spring.StiffnessMediumLow), label = "tilt")
    val pull by animateFloatAsState(
        dragY,
        if (dragging) snap<Float>() else spring<Float>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "pull",
    )
    Box(
        modifier
            // The lambda form reads these springs in layout, so the card doesn't recompose on every frame.
            .offset { IntOffset(0, (sink + lift).roundToPx()) }
            .then(anchor)
            .graphicsLayer {
                rotationZ = tilt
                val pop = squeeze + settle.value
                translationX = refuse.value
                translationY = pull - PRESS_LIFT.toPx() * pop
                transformOrigin = TransformOrigin(0.5f, HAND_PIVOT)
                val reach = (1f + 0.08f * (-pull / playThreshold).coerceIn(0f, 1f)) * (1f + 0.05f * pop)
                scaleX = reach
                scaleY = reach
                alpha = if (incoming()) 0f else 1f
            }
            .then(
                if (playable) {
                    Modifier
                        .clickable(interactionSource = press, indication = LocalIndication.current, onClick = onTap)
                        .pointerInput(card.id) {
                            detectVerticalDragGestures(
                                onDragStart = { dragging = true },
                                onDragEnd = {
                                    if (dragY < -playThreshold) onPlay()
                                    dragging = false
                                    dragY = 0f
                                },
                                onDragCancel = {
                                    dragging = false
                                    dragY = 0f
                                },
                            ) { _, dy -> dragY = (dragY + dy).coerceAtMost(0f) }
                        }
                } else {
                    Modifier.clickable(interactionSource = press, indication = null) {
                        onRefused()
                        scope.launch {
                            // Same kick-and-spring as the table's wobble: one quick, dying rattle.
                            refuse.snapTo(0f)
                            refuse.animateTo(
                                0f,
                                spring(dampingRatio = 0.3f, stiffness = REFUSE_STIFFNESS),
                                initialVelocity = refuseKick,
                            )
                        }
                    }
                },
            ),
    ) {
        CardFace(
            card,
            HAND_CARD_WIDTH,
            Modifier.then(if (selected) Modifier.border(3.dp, GameTheme.highlight, RoundedCornerShape(HAND_CARD_WIDTH * 0.11f)) else Modifier),
            dimmed = dimmed,
            elevation = if (selected) 10.dp else 3.dp,
        )
    }
}

/** Turn timer ring, counted down locally from what the host said was left. */
@Composable
fun TurnRing(
    millisLeft: Long?,
    totalSeconds: Int?,
    size: Dp,
    showSeconds: Boolean = false,
    /** Seconds in a chip on the ring's corner, leaving the middle for an avatar. */
    secondsBadge: Boolean = false,
    onFinalSeconds: (() -> Unit)? = null,
) {
    if (millisLeft == null || totalSeconds == null) return
    val total = totalSeconds * 1000f
    val pulse = LocalPulse.current
    val clock = LocalTableClock.current
    // Counted down on the table clock: a frame-rate tween here kept the screen redrawing all turn.
    val startedAt = remember(millisLeft) { Snapshot.withoutReadObservation { clock.millis } }
    val progress = remember(millisLeft, total) {
        derivedStateOf { ((millisLeft - (clock.millis - startedAt)) / total).coerceIn(0f, 1f) }
    }
    // Recompose once a second for the number, not every tick.
    val seconds by remember(totalSeconds, progress) { derivedStateOf { ceil(progress.value * totalSeconds).toInt() } }
    val urgent by remember(progress) { derivedStateOf { progress.value < 0.25f } }
    LaunchedEffect(seconds) { if (seconds in 1..FINAL_SECONDS && progress.value > 0f) onFinalSeconds?.invoke() }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 4.dp.toPx()
            drawArc(
                if (progress.value < 0.25f) GameTheme.danger else GameTheme.highlight,
                startAngle = -90f, sweepAngle = 360f * progress.value, useCenter = false,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(this.size.width - stroke, this.size.height - stroke),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        if (secondsBadge) {
            Text(
                seconds.toString(),
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 6.dp, y = 2.dp)
                    .then(if (urgent) Modifier.pulsing(pulse, 1.15f) else Modifier)
                    .clip(CircleShape)
                    .background(if (urgent) GameTheme.danger else GameTheme.ink)
                    .border(1.5.dp, if (urgent) GameTheme.text else GameTheme.highlight, CircleShape)
                    .size(24.dp)
                    .wrapContentHeight(Alignment.CenterVertically),
                color = GameTheme.text,
                fontSize = 13.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
            )
        } else if (showSeconds) {
            Text(
                seconds.toString(),
                if (urgent) Modifier.pulsing(pulse, 1.15f) else Modifier,
                color = if (urgent) GameTheme.danger else GameTheme.text,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Black,
            )
        }
    }
}

/** The CLASH call as an arcade buzzer that sinks into its base when pressed. */
@Composable
private fun ClashBuzzer(onPress: () -> Unit, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessHigh), label = "sink")
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)) }
    Box(
        modifier
            .size(BUZZER_SIZE * 1.3f)
            .graphicsLayer {
                scaleX = appear.value
                scaleY = appear.value
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onPress),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val d = BUZZER_SIZE.toPx()
            val rim = d * 0.5f
            val dome = d * 0.4f
            val lift = d * 0.07f
            val top = center + Offset(0f, -lift + d * 0.05f * sink)
            drawOval(GameTheme.shadow.copy(alpha = 0.35f), center - Offset(rim, rim * 0.97f - d * 0.06f), Size(rim * 2, rim * 1.94f))
            drawCircle(Brush.radialGradient(listOf(GameTheme.buzzerRim, GameTheme.buzzerRimDeep), center - Offset(0f, rim * 0.3f), rim * 1.4f), rim)
            drawCircle(GameTheme.text.copy(alpha = 0.18f), rim * 0.98f, style = Stroke(d * 0.015f))
            // The side of the dome shows while it's up; pressing sinks the cap down over it.
            drawCircle(GameTheme.buzzerSide, dome, center + Offset(0f, lift * 0.35f))
            drawCircle(
                Brush.radialGradient(
                    0f to (if (pressed) GameTheme.red else GameTheme.buzzerShine),
                    0.6f to (if (pressed) GameTheme.buzzerPressed else GameTheme.red),
                    1f to GameTheme.buzzerDeep,
                    center = top - Offset(dome * 0.3f, dome * 0.4f),
                    radius = dome * 1.6f,
                ),
                dome,
                top,
            )
            rotate(-20f, pivot = top - Offset(dome * 0.25f, dome * 0.45f)) {
                drawOval(
                    GameTheme.text.copy(alpha = if (pressed) 0.18f else 0.35f),
                    top - Offset(dome * 0.7f, dome * 0.65f),
                    Size(dome * 0.9f, dome * 0.4f),
                )
            }
        }
        Text(
            "CLASH!",
            Modifier.graphicsLayer { translationY = BUZZER_SIZE.toPx() * (-0.07f + 0.05f * sink) },
            color = GameTheme.text,
            // Six letters across the dome, so a size smaller than a short word would get.
            fontSize = (BUZZER_SIZE.value * 0.17f).sp,
            fontWeight = FontWeight.Black,
            fontFamily = GameTheme.displayFont,
            style = TextStyle(shadow = Shadow(GameTheme.shadow.copy(alpha = 0.4f), Offset(2f, 3f), blurRadius = 3f)),
        )
    }
}

@Composable
private fun SortSwitch(byNumber: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    RoundButton(if (byNumber) "Sort by color" else "Sort by number", onToggle, modifier) { tint ->
        if (byNumber) {
            ButtonLabel("1-9", style = MaterialTheme.typography.labelMedium, fill = tint)
        } else {
            Canvas(Modifier.size(20.dp)) { colorDotsIcon() }
        }
    }
}

@Composable
private fun ReactionButton(open: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    RoundIconButton("Reactions", onClick, modifier, enabled = enabled, selected = open) { smileIcon(it) }
}

/** Emoji and quick chat you can send. */
@Composable
private fun ReactionTray(onPick: (Int) -> Unit, modifier: Modifier) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)) }
    Column(
        modifier
            .graphicsLayer {
                scaleX = appear.value
                scaleY = appear.value
                alpha = appear.value.coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(1f, 1f)
            }
            .clip(GameTheme.panelShape)
            .background(LocalTableStyle.current.top)
            .border(1.dp, GameTheme.glassEdge, GameTheme.panelShape)
            // There are a lot of phrases now; scroll rather than run off the top of the screen.
            .heightIn(max = REACTION_TRAY_MAX_HEIGHT)
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
    ) {
        GameTheme.reactions.indices.chunked(REACTIONS_PER_ROW).forEach { row ->
            Row {
                row.forEach { i ->
                    Text(
                        GameTheme.reaction(i),
                        Modifier
                            .clip(GameTheme.tagShape)
                            .clickable { onPick(i) }
                            .padding(6.dp),
                        fontSize = 28.sp,
                    )
                }
            }
        }
        val firstPhrase = GameTheme.reactions.size
        GameTheme.phrases.indices.chunked(PHRASES_PER_ROW).forEach { row ->
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { p ->
                    Text(
                        GameTheme.reaction(firstPhrase + p),
                        Modifier
                            .clip(GameTheme.tagShape)
                            .background(GameTheme.panel)
                            .clickable { onPick(firstPhrase + p) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

/**
 * Flip's dark side: the table goes nearly black and the four dark colors smoulder at its edges,
 * breathing with the pulse. The glows are drawn once into a layer of their own and the pulse only
 * changes that layer's alpha: redrawing four screen-sized gradients every tick was real GPU work.
 */
@Composable
private fun DarkSideBackdrop(fx: TableFx) {
    val pulse = LocalPulse.current
    Canvas(Modifier.fillMaxSize()) {
        val d = fx.darkness.value
        if (d <= 0f) return@Canvas
        drawRect(Brush.verticalGradient(listOf(GameTheme.darkSideTop, GameTheme.darkSideBottom)), alpha = d)
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = 0.75f + 0.25f * pulse.value
                compositingStrategy = CompositingStrategy.Offscreen
            },
    ) {
        val d = fx.darkness.value
        if (d <= 0f) return@Canvas
        val glows = listOf(
            GameTheme.purple to Offset(0f, size.height * 0.3f),
            GameTheme.teal to Offset(size.width, size.height * 0.22f),
            GameTheme.pink to Offset(size.width, size.height * 0.78f),
            GameTheme.orange to Offset(0f, size.height * 0.9f),
        )
        val radius = size.width * 0.75f
        for ((color, at) in glows) {
            drawCircle(
                Brush.radialGradient(listOf(color.copy(alpha = 0.32f * d), Color.Transparent), center = at, radius = radius),
                radius = radius,
                center = at,
            )
        }
    }
}

private val LocalPulse = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }

/** Scales up to [peak] on [pulse]'s beat, in the draw phase, so nothing recomposes while it beats. */
private fun Modifier.pulsing(pulse: State<Float>, peak: Float = 1.08f): Modifier = graphicsLayer {
    val scale = 1f + (peak - 1f) * pulse.value
    scaleX = scale
    scaleY = scale
}

private fun PhaseKind.isLive() = this != PhaseKind.ROUND_OVER && this != PhaseKind.GAME_OVER

/** Fans a spare deck card out to one [side] (-1 left, 1 right) while a reshuffle riffles it. */
private fun Modifier.riffled(fx: TableFx, side: Float): Modifier = graphicsLayer {
    val r = fx.riffle.value
    translationX = side * RIFFLE_SPREAD.toPx() * r
    rotationZ = side * 9f * r
}

/** How far a spare deck card fans out in a reshuffle, and how far the top one lifts. */
private val RIFFLE_SPREAD = 16.dp
private val RIFFLE_LIFT = 6.dp
/** Degrees the top of the pile twists as it lands, at the bump's peak. */
private const val LAND_TWIST = 1.5f
/** How far a card you can't play rattles side to side when you tap it. */
private val REFUSE_SHAKE = 7.dp
private const val REFUSE_STIFFNESS = 1500f
/** sqrt(REFUSE_STIFFNESS): turns the shake's width into the kick that starts it. */
private const val REFUSE_OMEGA = 38.7f
/** How far a hand card rises under your finger. A landing card dips by some of the same. */
private val PRESS_LIFT = 6.dp
/** How hard a card that flew in sinks into the hand, in press-lifts a second. */
private const val SETTLE_KICK = 24f

/** Hand cards lean around a point this far down their height, below the card itself. */
private const val HAND_PIVOT = 1.2f
private const val REACTIONS_PER_ROW = 6
private val BUZZER_SIZE = 76.dp
private val YOU_ROW_HEIGHT = 60.dp
private val SEAT_WIDTH = 76.dp
private val SEAT_SHAPE = RoundedCornerShape(18.dp)
private const val PLATE_FADE_MILLIS = 260
private val LOG_SHAPE = RoundedCornerShape(16.dp)
/** How far down the opponents' strip the felt starts, so the far seats sit on its rim. */
private val FELT_TOP = 52.dp
private const val PHRASES_PER_ROW = 4
private const val FINAL_SECONDS = 5
private val REACTION_BUTTON_SIZE = 46.dp
private val REACTION_TRAY_MAX_HEIGHT = 320.dp
private val ACTION_BAR_HEIGHT = 60.dp
private val HAND_HEIGHT = HAND_CARD_WIDTH * CARD_ASPECT + 48.dp
private val PILE_SHAPE = RoundedCornerShape(TABLE_CARD_WIDTH * 0.11f)
