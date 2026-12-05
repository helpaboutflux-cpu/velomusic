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
