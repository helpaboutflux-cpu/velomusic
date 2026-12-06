package com.velomusic.app.ui

import androidx.compose.animation.core.Easing

/**
 * The reference recording's curves, handed to Compose as easings.
 *
 * [WaterFlow] keeps the maths free of Compose so a unit test can read a whole move frame by
 * frame without a device; these three objects are the only bridge between it and the
 * animation clock. Each one is the cubic bezier fitted to the frames the listener pointed at
 * (see [WaterFlow.cubicBezier] and the numbers beside it), so `tween(WaterFlow.OPEN_MS,
 * easing = FlowOpenEase)` runs exactly the curve measured off the video.
 */
val FlowLogoEase: Easing = Easing { WaterFlow.flightProgress(it) }

val FlowOpenEase: Easing = Easing { WaterFlow.openProgress(it) }

val FlowCloseEase: Easing = Easing { WaterFlow.closeProgress(it) }
