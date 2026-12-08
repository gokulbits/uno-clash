"""
Records the announcer's call-outs with a neural voice from Microsoft Edge's free read-aloud service.

    python -m pip install edge-tts
    python tools/voice/generate_voice.py                       # default voice
    python tools/voice/generate_voice.py --voice en-GB-RyanNeural
    python -m edge_tts --list-voices                           # to pick another

Needs the internet while it runs; the game itself stays offline and plays the files from res/raw.
Writes vo_*.mp3 into app/src/main/res/raw (removing stale ones) and regenerates VoiceLines.kt, the
table the app looks clips up in. The phrases below must match what TableLogic.announcementFor says;
VoiceLinesTest fails if one is missing.
"""
import argparse
import asyncio
import re
import sys
from pathlib import Path

import edge_tts

ROOT = Path(__file__).resolve().parents[2]
RAW = ROOT / "app" / "src" / "main" / "res" / "raw"
KOTLIN = ROOT / "app" / "src" / "main" / "java" / "dev" / "colorclash" / "app" / "feedback" / "VoiceLines.kt"

DEFAULT_VOICE = "en-US-GuyNeural"
# A touch quicker than normal speech: call-outs should land while the card is still settling.
RATE = "+8%"
# Stacks past this fall back to the phone's own text-to-speech.
MAX_STACK = 60

SMALL_NUMBERS = [
    "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
    "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty",
]

CARD_LINES = [
    "Skip!", "Reverse!", "Draw two!", "Wild!", "Wild draw four!", "Draw four!", "Skip everyone!",
    "Discard all!", "Reverse draw four!", "Draw six!", "Draw ten!", "Color roulette!",
    "No mercy!", "UNO!",
    # Flip
    "Draw one!", "Draw five!", "Wild draw two!", "Draw color!", "Bounced!", "Dark side!", "Light side!",
]
COLORS = ["Red!", "Yellow!", "Green!", "Blue!", "Pink!", "Teal!", "Orange!", "Purple!"]


def spoken_number(n):
    return SMALL_NUMBERS[n] if n < len(SMALL_NUMBERS) else str(n)


def phrases():
    lines = CARD_LINES + COLORS
    lines += [f"Draw {spoken_number(n)}!" for n in range(2, MAX_STACK + 1)]
    lines += [f"Reverse! Draw {spoken_number(n)}!" for n in range(5, MAX_STACK + 1)]
    seen, out = set(), []
    for line in lines:
        if key(line) not in seen:
            seen.add(key(line))
            out.append(line)
    return out


def key(spoken):
    """Same as voiceKey() in the app."""
    return re.sub(r"[^a-z0-9]+", "_", spoken.lower()).strip("_")


# --- MP3 frame trimming -------------------------------------------------------
# The service pads each clip with ~90 ms of silence before the words and ~700 ms after. Whole frames
# are dropped from both ends so the call-out lands on the card, not after it.

BITRATES = {  # (MPEG-1, MPEG-2/2.5) layer III, kbps
    1: [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320],
    2: [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160],
}
SAMPLE_RATES = {3: [44100, 48000, 32000], 2: [22050, 24000, 16000], 0: [11025, 12000, 8000]}


def frames(data):
    """Offsets and sizes of each layer III frame, plus the frame length in ms. None if it isn't plain MP3."""
    out, i, frame_ms = [], 0, None
    while i + 4 <= len(data):
        h = int.from_bytes(data[i:i + 4], "big")
        if h >> 21 != 0x7FF or (h >> 17) & 3 != 1:
            return None
        version = (h >> 19) & 3
        table = 1 if version == 3 else 2
        bitrate = BITRATES[table][(h >> 12) & 15] * 1000
        rate = SAMPLE_RATES[version][(h >> 10) & 3]
        padding = (h >> 9) & 1
        samples = 1152 if version == 3 else 576
        size = samples // 8 * bitrate // rate + padding
        if size <= 4:
            return None
        frame_ms = samples * 1000 / rate
        out.append((i, size))
        i += size
    return (out, frame_ms) if out else None


def trim(data, start_ms, end_ms):
    parsed = frames(data)
    if parsed is None:
        return data, end_ms
    found, frame_ms = parsed
    # Keep a couple of frames of lead-in: the first one kept may lean on the bit reservoir of a dropped one.
    first = max(0, int((start_ms - 45) // frame_ms))
    last = min(len(found), int((end_ms + 140) // frame_ms) + 2)
    begin = found[first][0]
    end = found[last - 1][0] + found[last - 1][1]
    return data[begin:end], round(end_ms - first * frame_ms)


async def record(line, voice, semaphore):
    async with semaphore:
        for attempt in range(4):
            try:
                talk = edge_tts.Communicate(line, voice, rate=RATE, boundary="WordBoundary")
                audio, words = bytearray(), []
                async for chunk in talk.stream():
                    if chunk["type"] == "audio":
                        audio += chunk["data"]
                    elif chunk["type"] == "WordBoundary":
                        words.append((chunk["offset"] / 1e4, (chunk["offset"] + chunk["duration"]) / 1e4))
                if not audio or not words:
                    raise RuntimeError("empty response")
                clip, millis = trim(bytes(audio), words[0][0], words[-1][1])
                (RAW / f"vo_{key(line)}.mp3").write_bytes(clip)
                return key(line), millis, len(clip)
            except Exception as e:  # the service drops the odd request; try again
                if attempt == 3:
                    raise RuntimeError(f"{line!r}: {e}") from e
                await asyncio.sleep(1 + attempt)


def write_kotlin(results, voice):
    rows = "\n".join(f'    "{k}" to VoiceLine(R.raw.vo_{k}, {ms}),' for k, ms, _ in sorted(results))
    KOTLIN.write_text(
        f"""// Generated by tools/voice/generate_voice.py ({voice}). Don't edit by hand.
package dev.colorclash.app.feedback

import dev.colorclash.app.R

/** Recorded call-outs by [voiceKey], each with how long the voice talks for. */
internal val VOICE_LINES: Map<String, VoiceLine> = mapOf(
{rows}
)

/** The longest phrase with a recording; bigger stacks are left to the phone's text-to-speech. */
internal const val VOICE_MAX_STACK = {MAX_STACK}
""",
        encoding="utf-8",
    )


async def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--voice", default=DEFAULT_VOICE)
    args = parser.parse_args()
    lines = phrases()
    semaphore = asyncio.Semaphore(6)
    results = await asyncio.gather(*(record(line, args.voice, semaphore) for line in lines))
    keep = {f"vo_{k}.mp3" for k, _, _ in results}
    for stale in RAW.glob("vo_*.mp3"):
        if stale.name not in keep:
            stale.unlink()
    write_kotlin(results, args.voice)
    total = sum(size for _, _, size in results)
    print(f"{len(results)} clips, {total / 1024:.0f} KB, voice {args.voice}")


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
