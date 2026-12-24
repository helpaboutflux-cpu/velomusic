# VeloMusic — third-party notices

The app bundles the following third-party components.

## NewPipeExtractor

`com.github.TeamNewPipe:NewPipeExtractor:v0.27.1` — GPLv3.
Used to search YouTube and to fall back to a second stream resolver.
Source: https://github.com/TeamNewPipe/NewPipeExtractor

## jump3r (LAME MP3 encoder, pure Java)

`de.sciss:jump3r:1.0.5` — LGPL-2.1+.
Used only when a song is saved into `Download/VeloMusic` as a `.mp3`: the audio is decoded
with the phone's own decoder and encoded again with this library. The library is included
unmodified; its source is available at https://git.iem.at/sciss/jump3r and the original
LAME project at https://lame.sourceforge.io/. To replace it with another MP3 encoder, the
app calls it from exactly one place, `util/Mp3Encoder.kt`.

## AndroidX / Media3 / OkHttp / Coil / Haze

Apache-2.0 (AndroidX, Media3, Coil, OkHttp) and Apache-2.0 (Haze).

## Mochy Music — motion specification (GPL-3.0)

VeloMusic's 1.9.0 motion work — the player's four-element morph (cover, words, keys, the
mirror under the cover), its page springs, the lyric stagger, the container transform and
the yearly story's scenes — was built against the reference app **Mochy Music**, licensed
GPL-3.0. Its timings, curves, offsets and layout numbers (e.g. `spring(0.96, 80)`, the 55ms
lyric stagger, the container transform's `dampingRatio = 0.88 / stiffness = 150` and its
560ms `cubic-bezier(0.4, 0, 0.1, 1)`, the story's 401x874 concept frame) are reproduced
here; the code in `ui/PlayerMotion.kt`, `ui/ContainerTransform.kt` and `moment/` is written
for VeloMusic, not copied. Where the two meet can be checked line by line against the
numbers listed in those files.

Source: the reference app's repository as supplied to the author; this notice is kept so
the licence's attribution travels with the numbers taken from it.

## Mochy Music — playback pipeline & search numbers (GPL-3.0), v1.1.7 / v1.1.8

VeloMusic Lite 1.1.7 (and VeloMusic 1.1.8) playback/search work — the 1 MiB sequential
range reader (`player/ChunkedStreamDataSource.kt`), the up-to-3 retries one second apart
with a cache clear before each (`player/PlaybackErrors.kt`), the 10-second early-end guard
(`EarlyStop.MIN_REMAINING_MS`), the 0/120/180ms search debounce and the 5-minute view-state
memory — was written against **Mochy Music**'s published pipeline analysis (GPL-3.0). The
numbers and behaviour (1 MiB chunk, 3 retries, 1s delay, 10s remaining threshold, 416/403
distinction) come from that reference; the code here is written by and for VeloMusic, not
copied from Mochy Music.
