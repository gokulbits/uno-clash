# Color Clash — notes for working on this repo

Offline multiplayer shed-your-hand card game for Android (2–6 phones on a LAN or hotspot). Private
project, never published. See README.md for the player-facing overview.

## Modules and the rules they live by

- `:rules` — pure Kotlin. No Android, Ktor or coroutines imports, ever. `GameEngine.reduce(state, action)`
  is the single source of truth; `validate` decides legality and `legalActions` is just `validate` over
  candidates, so the UI and host can't disagree. `Transition` is a mutable scratch copy used inside one
  reduce call only. Randomness only through `Rng` (state stored in `GameState.rngState`).
- `RuleSet.mode` picks Classic or Mayhem. Mayhem brings its own deck (`Deck.forMode`, 168 cards) and
  forces most house rules, so the engine reads the derived accessors (`stacking`, `swaps`, `drawsUntilPlayable`,
  `canChallenge`, `powerFinish`) and never the raw toggles — that way flipping back to Classic restores what
  the host had set. A knocked-out seat keeps `knockedOut = true` with an empty hand and its cards in
  `GameState.setAside` until the next reshuffle; `seatAfter` steps over it, so nothing else has to know.
- Names players see stay clear of trademarks: the last-card call is CLASH, the modes are Classic, Mayhem
  and Flipside, and the special cards are Sweep, Color Dump, Color Hunt and Wild Hunt. The code and the wire
  format keep the old identifiers (`GameMode.NO_MERCY`, `Face.WILD_COLOR_ROULETTE`, `@SerialName("roulette")`)
  so phones on older builds still decode each other; don't rename those without bumping `PROTOCOL_VERSION`.
- Flip (112 two-sided cards) stacks depending on the side: the dark side always does, the light side
  only with the host's toggle. So the engine asks `GameState.stacking` (`rules.stackingOn(side)`), never
  `rules.stacking`. A Flip in the color in play answers a stack and bounces it onto the next player.
- `:protocol` — serializable messages and per-player views. `GameState.viewFor` and `GameEvent.toView`
  are where hidden information is stripped: other players' cards and their card ids must never reach a
  client (ids map to fixed cards, so an id is as good as the card). `ClientMessage.Hello` must stay
  decodable across versions; bump `PROTOCOL_VERSION` on any message change.
- `:net` — `GameHost` is a single-coroutine actor: all room state is touched only from its command loop.
  Clients send intents with no seat; the seat comes from the connection. `HostServer`/`GameClient` are
  thin Ktor transports.
- `:app` — Compose UI. `SessionManager` (process-wide) owns the current room; `HostService` only holds
  the foreground slot and Wi-Fi/wake locks. `TableFx` plays host updates one at a time and the game
  screen renders `fx.displayed`, not the latest view. Logic worth testing goes in pure functions
  (`TableLogic.kt`, `Feedback.kt`, `AddressRanking.kt`) with JVM unit tests.

Budget phones come first: nothing on the table may animate every frame while idle. Ambient motion (the turn
pulse, the mat's stripes, the turn ring) reads `TableClock`, which ticks ~25 times a second during a live round
and not at all off screen; `PowerWatch.calm` (low-RAM, battery saver, or the phone warming up) stops it and trims
the busiest effects. The window asks for 60 Hz. Short one-off effects in `TableFx` are fine.

Sound: call-outs are recorded clips (`tools/voice/generate_voice.py`, played from `SoundEngine.speak`); text-to-speech
only covers lines without one and isn't bound until then. Music is an `AudioTrack` fed by `LoopMixer`, so it loops
without a gap and glides its volume and speed. Add a new spoken line? Add it to the script too, or `VoiceLinesTest` fails.

Every color, shape, the title (`GAME_TITLE`) and fonts come from `GameTheme`; don't hardcode colors elsewhere.
Portrait only. Cards are drawn in code, not bitmaps, and so are icons (`ui/components/Icons.kt`), not emoji or
text arrows. Reactions and avatars are the only emoji.

UI chrome goes through `ui/components/Components.kt` rather than Material directly: `BigButton`/`SmallButton` with
a `ButtonTone` for what the button means, `RoundIconButton`, `ScreenHeader`, `Panel`, `SheetSurface`/`GameDialog`
(which take the table's color, so no `AlertDialog`), `GameTextField`, `NoticeBar`, `Tag`, `SegmentedPicker`. Text
takes its size from `MaterialTheme.typography`; `GameTheme.highlight` is the one color for selected or switched on;
`GameTheme.contentOn(fill)` picks readable text for a colored fill.

## Commands

```bash
./gradlew test                           # rules + protocol + net + app unit tests
./gradlew :rules:test -PfuzzGames=20000  # heavier fuzzing (default 2000 games)
./gradlew :net:test --rerun              # re-run the socket integration tests
./gradlew :app:assembleDebug :app:lintDebug
python tools/sfx/generate_sounds.py      # regenerate res/raw sounds (stdlib only)
python tools/voice/generate_voice.py     # re-record announcer clips (needs edge-tts + internet)
```

## Gotchas

- JUnit silently skips test methods that don't return `Unit`. Write `fun x(): Unit = runBlocking { ... }`.
- On Windows `--rerun-tasks` across modules can fail on locked build files; prefer `--rerun` on one task.
- The Kotlin daemon here crashes now and then (an internal error, or a stale classes dir giving
  `NoClassDefFoundError` in tests). It's the environment, not the code: `./gradlew --stop` and re-run.
- AGP 9.4 needs Gradle 9.6+. Compile/target SDK is 37: Android 17 requires the runtime
  `ACCESS_LOCAL_NETWORK` permission before any LAN traffic (`Permissions.network()`).
- JVM modules compile with `-Xjdk-release=17` so JDK 21-only APIs (e.g. `List.removeLast`) can't sneak in
  and crash older Androids.
- Guests bind the process to Wi-Fi (`WifiBinder`); the host doesn't, because its own client uses loopback.
- New dependencies need a reason: the brief limits the stack to Kotlin, Compose/Material 3, Ktor,
  kotlinx.serialization and coroutines. ZXing core + CameraX were added for QR codes.

## Working agreements

- Work in phases; finish each with a green build and tests, a summary, and a proposed commit.
- Never commit or push without the owner's approval. Show what changed and how it was verified, then wait.
- Commit messages under 10 words, plain. No AI co-author lines.
- Commits here go out as `gokulbits <gokulgk55@proton.me>`. The global git identity is a different
  account, so this repo sets `user.name`/`user.email` locally — check `git config --local user.email`
  before committing, and don't touch the global config.
- Short, human comments. Don't build features outside the brief; list ideas at the end of a phase instead.

## Network resilience

- `ChaosTest` (`:net`) puts a `ChaosProxy` in front of clients: one test plays a full game through ~100
  dropped connections, another freezes a link without closing it. Run them after touching
  `GameClient`/`HostServer`/`GameHost`.
- `GameClient` never waits on Ktor's close or handshake: each connection runs in its own job, and the
  reconnect loop moves on as soon as the read loop stops (a dead link otherwise hangs for ages).
- What can only be checked on phones lives in `docs/DEVICE_TESTING.md`.

## Status

All six phases are done, plus the Mayhem mode. Remaining risk is real-device behaviour; work from
`docs/DEVICE_TESTING.md` results. Mayhem has not been played on phones yet: the 168-card deck means much
bigger hands, so check the hand strip and the seat fans at 25 cards.
