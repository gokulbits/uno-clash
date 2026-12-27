package dev.colorclash.app.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.colorclash.app.data.Profile
import dev.colorclash.app.data.SavedSession
import dev.colorclash.app.ui.components.AnimatedBusy
import dev.colorclash.app.ui.components.AnimatedNotice
import dev.colorclash.app.ui.components.BigButton
import dev.colorclash.app.ui.components.ButtonTone
import dev.colorclash.app.ui.components.HintText
import dev.colorclash.app.ui.components.Logo
import dev.colorclash.app.ui.components.Panel
import dev.colorclash.app.ui.components.RoundIconButton
import dev.colorclash.app.ui.components.SectionTitle
import dev.colorclash.app.ui.components.gearIcon
import dev.colorclash.app.ui.components.riseIn
import dev.colorclash.app.ui.components.robotIcon
import dev.colorclash.app.ui.components.staggered
import dev.colorclash.app.ui.settings.ProfileEditor
import dev.colorclash.app.ui.theme.GameTheme

/**
 * [intro] plays the opening: the logo settles and everything else rises in one after another. It's
 * only wanted the first time the menu shows; [onIntroPlayed] says it has started, so coming back from
 * settings doesn't replay it.
 */
@Composable
fun HomeScreen(
    profile: Profile,
    onProfileChange: (Profile) -> Unit,
    rejoin: SavedSession?,
    busy: Boolean,
    message: String?,
    onHost: () -> Unit,
    onJoin: () -> Unit,
    onPractice: () -> Unit,
    onRejoin: (SavedSession) -> Unit,
    onSettings: () -> Unit,
    intro: Boolean = false,
    onIntroPlayed: () -> Unit = {},
) {
    val nameOk = profile.name.isNotBlank()
    // One clock for the whole opening; each piece reads its own slice of it while drawing.
    val opening = remember { Animatable(if (intro) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (opening.value < 1f) {
            onIntroPlayed()
            opening.animateTo(1f, tween(INTRO_MILLIS, easing = LinearEasing))
        }
    }
    fun Modifier.arrive(order: Int, from: Float = 1f): Modifier = riseIn(from) { staggered(opening.value, order, INTRO_PIECES) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = GameTheme.screenPadding, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(GameTheme.sectionGap),
    ) {
        RoundIconButton("Settings", onSettings, Modifier.align(Alignment.End).arrive(0)) { gearIcon(it) }
        Logo(Modifier.arrive(1, from = LOGO_START_SCALE))

        Panel(Modifier.padding(top = 4.dp).arrive(2)) {
            SectionTitle("Who's playing?")
            ProfileEditor(profile, onProfileChange)
            if (!nameOk) HintText("Pick a name to start")
        }

        // Above the buttons, where it's seen without scrolling.
        AnimatedNotice(message)
        AnimatedBusy(busy, "Getting the room ready…")

        // Turns up a moment after the screen does, once the saved game has been read, so it slides in.
        val lastRejoin = remember { LastRejoin() }
        if (rejoin != null) lastRejoin.saved = rejoin
        AnimatedVisibility(
            visible = rejoin != null,
            enter = fadeIn(tween(REJOIN_MILLIS)) + expandVertically(tween(REJOIN_MILLIS)),
            exit = fadeOut(tween(REJOIN_MILLIS / 2)) + shrinkVertically(tween(REJOIN_MILLIS)),
            label = "rejoin",
        ) {
            lastRejoin.saved?.let { saved ->
                BigButton("Rejoin game ${saved.roomCode}", ButtonTone.HIGHLIGHT, { onRejoin(saved) }, enabled = nameOk && !busy)
            }
        }
        BigButton("Host a game", ButtonTone.PRIMARY, onHost, Modifier.arrive(3), enabled = nameOk && !busy)
        BigButton("Join a game", ButtonTone.ACTION, onJoin, Modifier.arrive(4), enabled = nameOk && !busy)
        BigButton(
            "Practice vs bots",
            ButtonTone.QUIET,
            onPractice,
            Modifier.arrive(5),
            enabled = nameOk && !busy,
            icon = { robotIcon(it) },
        )
    }
}

/** Not state: keeps the rejoin button's words while it folds away. */
private class LastRejoin(var saved: SavedSession? = null)

private const val INTRO_MILLIS = 600
private const val INTRO_PIECES = 6
private const val LOGO_START_SCALE = 0.86f
private const val REJOIN_MILLIS = 240
