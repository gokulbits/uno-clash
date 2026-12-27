package dev.colorclash.app.ui.room

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.colorclash.app.colorClash
import dev.colorclash.app.feedback.Buzz
import dev.colorclash.app.feedback.Sfx
import dev.colorclash.app.session.Session
import dev.colorclash.app.ui.components.BigButton
import dev.colorclash.app.ui.components.BusyRow
import dev.colorclash.app.ui.components.ButtonTone
import dev.colorclash.app.ui.components.GameDialog
import dev.colorclash.app.ui.components.HintText
import dev.colorclash.app.ui.components.LocalPressFeedback
import dev.colorclash.app.ui.components.LocalSeatPhotos
import dev.colorclash.app.ui.components.Panel
import dev.colorclash.app.ui.components.SheetTitle
import dev.colorclash.app.ui.components.SmallButton
import dev.colorclash.app.ui.components.Toast
import dev.colorclash.app.ui.components.rememberSeatPhotos
import dev.colorclash.app.ui.game.GameScreen
import dev.colorclash.app.ui.game.tensionFor
import dev.colorclash.app.ui.theme.GameTheme
import dev.colorclash.net.client.ClientStatus
import kotlinx.coroutines.delay

/** Everything once you're in a room: connecting, lobby, game, and the ways it can end. */
@Composable
fun RoomScreen(session: Session, onLeave: () -> Unit) {
    val app = LocalContext.current.colorClash
    // Owns the log, history, stats and the FX queue, and outlives this composition.
    val presenter = remember(session) { app.presenterFor(session) }
    val fx = presenter.fx
    val hostControls = remember(session) {
        session.hosting?.let { hosting ->
            LobbyHostControls(
                port = hosting.port,
                start = { hosting.host.startGame() },
                addBot = { hosting.host.addBot() },
                removeBot = { hosting.host.removeBot(it) },
            )
        }
    }

    val status by session.client.status.collectAsStateWithLifecycle()
    val lobby by session.client.lobby.collectAsStateWithLifecycle()
    val game by session.client.game.collectAsStateWithLifecycle()
    val photoData by session.client.photos.collectAsStateWithLifecycle()
    val photos = rememberSeatPhotos(photoData)
    val log by presenter.log.collectAsStateWithLifecycle()
    val history by presenter.history.collectAsStateWithLifecycle()
    val recentPlays by presenter.recentPlays.collectAsStateWithLifecycle()
    val notice by presenter.notice.collectAsStateWithLifecycle()
    val feedbackSettings by app.prefs.feedback.collectAsStateWithLifecycle()
    val playSettings by app.prefs.play.collectAsStateWithLifecycle()
    var confirmLeave by remember { mutableStateOf(false) }
    var startError by remember { mutableStateOf<String?>(null) }

    // Started from composition because Animatable needs a frame clock, which only composition has.
    LaunchedEffect(fx) { fx.run(app.feedback) }
    val calm by app.power.calm.collectAsStateWithLifecycle()
    SideEffect { fx.calm = calm }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler { confirmLeave = true }

    val current = game
    // The animated view lags the latest one by an effect or two; fall back to it until the first lands.
    val playing = if (current == null) null else fx.displayed ?: current
    val waiting = lobby
    val phase = when {
        status is ClientStatus.Failed || status is ClientStatus.Closed -> RoomPhase.ENDED
        playing != null -> RoomPhase.GAME
        waiting != null -> RoomPhase.LOBBY
        else -> RoomPhase.CONNECTING
    }
    val tense = phase == RoomPhase.GAME && playing?.let(::tensionFor) == true
    DisposableEffect(tense) {
        app.feedback.setTension(tense)
        onDispose { app.feedback.setTension(false) }
    }

    CompositionLocalProvider(LocalSeatPhotos provides photos) {
        Box(Modifier.fillMaxSize()) {
            // A quick cross-fade between connecting, the lobby, the table and the end card, instead of a snap.
            AnimatedContent(
                targetState = phase,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    (fadeIn(tween(PHASE_MILLIS)) togetherWith fadeOut(tween(PHASE_MILLIS / 2)))
                        // Unclipped, so the table's overlays can still reach under the system bars.
                        .using(SizeTransform(clip = false))
                },
                label = "room phase",
            ) { shown ->
                // The phase on its way out may have lost what it showed; then it just fades as nothing.
                when (shown) {
                    RoomPhase.ENDED -> when (val s = status) {
                        is ClientStatus.Failed -> EndCard("Couldn't stay connected", s.message, onLeave)
                        is ClientStatus.Closed -> EndCard("Room closed", s.reason, onLeave)
                        else -> Unit
                    }
                    // The table keeps its own haptics, so buttons there don't add a press tick on top.
                    RoomPhase.GAME -> playing?.let { table ->
                        CompositionLocalProvider(LocalPressFeedback provides NO_PRESS_FEEDBACK) {
                            GameScreen(
                                view = table,
                                fx = fx,
                                log = log,
                                history = history,
                                notice = notice,
                                isHost = session.isHost,
                                feedback = feedbackSettings,
                                onFeedbackChange = app.prefs::updateFeedback,
                                play = playSettings,
                                onPlayChange = app.prefs::updatePlay,
                                recentPlays = recentPlays,
                                onTick = {
                                    app.feedback.sfx(Sfx.TICK, 0.6f)
                                    app.feedback.buzz(Buzz.TICK)
                                },
                                onColorTap = {
                                    app.feedback.sfx(Sfx.POP)
                                    app.feedback.buzz(Buzz.BUMP)
                                },
                                calm = calm,
                                onIntent = session.client::send,
                                onReact = session.client::react,
                                onNextRound = { session.hosting?.host?.startNextRound() },
                                onRematch = { session.hosting?.host?.rematch() },
                                onResume = session.client::resume,
                                onBackToLobby = { session.hosting?.host?.returnToLobby() },
                                onLeave = { confirmLeave = true },
                            )
                        }
                    }
                    RoomPhase.LOBBY -> waiting?.let { room ->
                        LobbyScreen(
                            lobby = room,
                            hosting = hostControls,
                            startError = startError,
                            onStartError = { startError = it },
                            onReady = { session.client.setReady(it) },
                            onSettingsChange = { settings ->
                                session.hosting?.host?.updateSettings(settings)
                                app.prefs.lobbySettings = settings
                            },
                            onLeave = { confirmLeave = true },
                        )
                    }
                    RoomPhase.CONNECTING -> Connecting(onCancel = { confirmLeave = true })
                }
            }

            // Slides down from the top while the link is down, and back up once it's back.
            AnimatedVisibility(
                visible = status is ClientStatus.Reconnecting,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 60.dp),
                enter = slideInVertically(tween(TOAST_MILLIS)) { -it } + fadeIn(tween(TOAST_MILLIS)),
                exit = slideOutVertically(tween(TOAST_MILLIS)) { -it } + fadeOut(tween(TOAST_MILLIS)),
                label = "reconnecting",
            ) {
                Toast("Connection lost. Reconnecting…", fill = GameTheme.danger, busy = true)
            }
        }
    }

    if (confirmLeave) {
        GameDialog(
            title = if (session.isHost) "Close the room?" else "Leave the room?",
            onDismiss = { confirmLeave = false },
            actions = {
                BigButton("Stay", ButtonTone.QUIET, { confirmLeave = false }, Modifier.weight(1f))
                BigButton(
                    if (session.isHost) "Close it" else "Leave",
                    ButtonTone.DANGER,
                    {
                        confirmLeave = false
                        onLeave()
                    },
                    Modifier.weight(1f),
                )
            },
        ) {
            HintText(if (session.isHost) "This ends the game for everyone." else "A bot will take your seat if a game is running.", textAlign = TextAlign.Center)
        }
    }
}

/** What the room screen is showing; switching between them cross-fades. */
private enum class RoomPhase { CONNECTING, LOBBY, GAME, ENDED }

/** First contact with the host. If it drags on, say what to check and offer a way out. */
@Composable
private fun Connecting(onCancel: () -> Unit) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SLOW_CONNECT_MILLIS)
        slow = true
    }
    Column(
        Modifier.fillMaxSize().padding(GameTheme.screenPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BusyRow("Connecting to the room…")
        AnimatedVisibility(slow, enter = fadeIn(tween(PHASE_MILLIS)), label = "slow connect") {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HintText("This is taking a while. Check you're on the host's Wi-Fi or hotspot.", textAlign = TextAlign.Center)
                SmallButton("Cancel", ButtonTone.QUIET, onCancel)
            }
        }
    }
}

@Composable
private fun EndCard(title: String, message: String, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(GameTheme.screenPadding),
        verticalArrangement = Arrangement.Center,
    ) {
        Panel {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SheetTitle(title)
                HintText(message, textAlign = TextAlign.Center)
                BigButton("Back to menu", ButtonTone.PRIMARY, onBack)
            }
        }
    }
}

private const val PHASE_MILLIS = 260
private const val TOAST_MILLIS = 220
private const val SLOW_CONNECT_MILLIS = 8_000L
/** Kept as one value: handing the table a new lambda each time would redraw all of it. */
private val NO_PRESS_FEEDBACK: () -> Unit = {}
