# VeloMusic — R8 shrinker rules (v2.14.6, first release built with
# isMinifyEnabled + isShrinkResources).
#
# Everything here was decided from an audit of the sources in app/src/main, not from
# copying a template: which libraries load classes by name, which values are written to
# disk as strings, and what must survive an upgrade from v2.14.5 (which had R8 off, so
# every class and resource in that build already exists on the device under its real
# name).
#
# The audit found the app itself uses no reflection at all: no Class.forName, no
# java.lang.reflect, no @JavascriptInterface (the two WebViews only load pages and read
# cookies), no Gson / kotlinx.serialization (all JSON is built and read by hand with
# org.json), and no getIdentifier(), so nothing is looked up by a name R8 could change.
# The rules below therefore protect the surfaces that *frameworks* reach by name, and the
# string values the app persists across versions.

# ---------------------------------------------------------------------------
# 1. Attributes: stack traces the app itself writes (VeloApp's crash log uses
#    stackTraceToString()) and annotation metadata Compose/lifecycle read.
# ---------------------------------------------------------------------------
-keepattributes Signature,InnerClasses,EnclosingMethod,MethodParameters,Exceptions,*Annotation*,SourceFile,LineNumberTable

# Kotlin's metadata annotation: harmless to keep, and it keeps the class shapes that
# normal (non-reflective) Kotlin use never needs but tooling reads.
-keep class kotlin.Metadata { *; }

# ---------------------------------------------------------------------------
# 2. Names stay readable inside the app's own package.
#    The crash log and several user-facing error strings show class names
#    (e.g. "...: ${error.javaClass.simpleName}"), and the update/report screens quote them.
#    This keeps class names only — bodies are still shrunk and optimized — so the cost is
#    a small string table, not code.
# ---------------------------------------------------------------------------
-keepnames class com.velomusic.app.**

# ---------------------------------------------------------------------------
# 3. Entry points declared in AndroidManifest.xml.
#    AGP keeps manifest components on its own; they are restated so a future member
#    added to them cannot be shrunk by accident, and so the MediaSessionService /
#    AppWidgetProvider contracts (no-arg constructors, onUpdate, onBind) stay whole.
# ---------------------------------------------------------------------------
-keep class com.velomusic.app.VeloApp { <init>(); }
-keep class com.velomusic.app.MainActivity { *; }
-keep class com.velomusic.app.player.PlaybackService { *; }
-keep class com.velomusic.app.util.DownloadService { *; }
-keep class com.velomusic.app.util.ExportService { *; }
-keep class * extends android.appwidget.AppWidgetProvider { *; }
-keep class com.velomusic.app.widget.WidgetActions { *; }

# RemoteViews inflate the widget layouts by resource id at runtime; their ids live in R,
# which R8 rewrites in one pass, so nothing extra is needed for them. The provider classes
# above are the only part Android instantiates by name.

# ---------------------------------------------------------------------------
# 4. ViewModel: androidx.lifecycle's default factory creates it reflectively through its
#    no-arg constructor (MainViewModel is obtained with viewModel() in App.kt).
# ---------------------------------------------------------------------------
-keepclassmembers class * extends androidx.lifecycle.ViewModel { <init>(); }

# WorkManager's own consumer rules already keep every ListenableWorker subclass (name and
# constructors). That matters doubly here: the 15-minute UpdateWorker was scheduled by
# v2.14.5 under its real class name in WorkManager's database, and v2.14.6 asks for the
# same unique work with ExistingPeriodicWorkPolicy.KEEP, so the row handed over from the
# previous build must still resolve to the same class name.

# ---------------------------------------------------------------------------
# 5. Enums whose *names* are persisted and read back.
#    TrackKind is written into cached JSON and into MediaSession extras and read with
#    TrackKind.valueOf(...); ExportFormat is read from an Intent extra with valueOf(...);
#    the settings enums (ThemeMode, MusicSearch, LyricFlow, ChartSource, ...) are stored in
#    SharedPreferences by name. R8 may rename enum constants, which would turn a stored
#    "MUSIC" into a value valueOf() cannot find, so every app enum's members keep their
#    names. Enum unboxing/optimization is disabled for them by the same rule.
# ---------------------------------------------------------------------------
-keepclassmembers enum com.velomusic.app.** { *; }

# ---------------------------------------------------------------------------
# 6. NewPipeExtractor: no reflection, no ServiceLoader, no Class.forName inside the jar
#    (checked against the class files of v0.27.1) — the services are a hard-coded
#    ServiceList and JSON goes through nanojson. So R8 may shrink and optimize it freely.
#    Only the names are kept: extractor class names appear in the app's playback errors.
# ---------------------------------------------------------------------------
-keepnames class org.schabi.newpipe.extractor.**

# ---------------------------------------------------------------------------
# 7. Rhino (a transitive dependency of NewPipeExtractor, used to run YouTube's player
#    JavaScript when a stream URL has to be de-obfuscated).
#    Rhino is the one library that genuinely cannot be obfuscated: its optimizer *writes*
#    bytecode (org.mozilla.classfile.ClassFileWriter) that calls Rhino's own runtime
#    methods by their literal names (org/mozilla/javascript/optimizer/OptRuntime), and its
#    Java-member bridge looks methods up reflectively. Both packages are kept whole.
# ---------------------------------------------------------------------------
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }

# The desktop tooling that ships inside the Rhino jar (its shell and debugger GUI) needs
# Java SE only; nothing on Android can reach it.
-dontwarn org.mozilla.javascript.tools.**
-dontwarn javax.script.**

# Two more JDK-only families are referenced from inside Rhino, and neither exists on
# Android nor can be entered by this app:
#  - jdk.dynalink.*  : Rhino 1.8's invokedynamic bootstrap (optimizer.Bootstrapper and the
#    *Linker classes). It is only reachable from generated bytecode; NewPipeExtractor runs
#    Rhino in interpreted mode (its JavaScript class calls Context.setInterpretedMode), so
#    Codegen never runs and these classes are never loaded.
#  - java.beans.*    : Context.firePropertyChangeImpl (only when a listener is registered)
#    and JavaToJSONConverters (only when JSON.stringify converts a Java object). VeloMusic
#    evaluates YouTube's player script with plain JS values and registers no listener.
-dontwarn jdk.dynalink.**
-dontwarn java.beans.**

# ---------------------------------------------------------------------------
# 8. jump3r (the LAME MP3 encoder, LGPL-2.1+, used only when a song is saved as .mp3).
#    Called directly from Mp3Encoder.kt — no reflection; its only Class.forName-looking
#    call is Charset.forName. Its de.sciss.jump3r.lowlevel package is the desktop
#    java-sound output path, which VeloMusic never touches.
# ---------------------------------------------------------------------------
-keepnames class de.sciss.jump3r.**
-dontwarn javax.sound.**
-dontwarn de.sciss.jump3r.lowlevel.**

# ---------------------------------------------------------------------------
# 9. OkHttp (and its bundled okhttp3.pro, which already covers most of this). The platform
#    probe tries Conscrypt / BouncyCastle / OpenJSSE by name; those providers are not on
#    Android, and the failure is caught and falls back to the platform TLS.
# ---------------------------------------------------------------------------
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**

# ---------------------------------------------------------------------------
# 10. Resources.
#     isShrinkResources keeps everything reachable from code, the manifest and other
#     resources. Nothing in the app builds a resource name into getIdentifier() (verified:
#     no getIdentifier call in app/src/main), and there are no res/raw files read by name,
#     so no -keep here. The launcher icons, widget info xmls, FileProvider paths and the
#     theme are reached from the manifest and are kept by the shrinker.
# ---------------------------------------------------------------------------

# ---------------------------------------------------------------------------
# 11. Google Cast SDK (v2.15.4).
#     The manifest names CastOptionsProvider by class name (OPTIONS_PROVIDER_CLASS_NAME), and
#     Google Play services instantiates it by reflection, so the class and its no-arg
#     constructor must survive R8 untouched. The Cast classes the SDK reaches reflectively
#     (CastOptions, MediaInfo, MediaLoadRequestData...) are kept by the library's own consumer
#     rules; these two rules pin the app-side entry point the manifest names.
# ---------------------------------------------------------------------------
-keep class com.velomusic.app.cast.CastOptionsProvider { *; }
-keep class * extends com.google.android.gms.cast.framework.OptionsProvider { *; }
-keep class * extends com.google.android.gms.cast.framework.SessionProvider { *; }
-dontwarn com.google.android.gms.cast.framework.**
