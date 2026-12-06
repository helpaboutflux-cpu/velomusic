package com.velomusic.app.ui

import androidx.compose.animation.core.Easing

/**
 * The motion's curves, handed to Compose as easings.
 *
 * [WaterFlow] keeps the maths free of Compose so a unit test can read a whole move frame by
 * frame without a device; these are the only bridge between it and the animation clock.
 *
 * The launch mark's flight is a tween on [FlowLogoEase]; its size is a second tween on
 * [FlowLogoSizeEase], interpolated geometrically by [WaterFlow.geometric]; the home's own
 * elements rise on [FlowHomeEase]. The player is a spring, not a tween, so it has no easing
 * here - [WaterFlow.PLAYER_DAMPING] and [WaterFlow.playerStiffness] describe it.
 */
val FlowLogoEase: Easing = Easing { WaterFlow.flightProgress(it) }

val FlowLogoSizeEase: Easing = Easing { WaterFlow.sizeProgress(it) }

val FlowHomeEase: Easing = Easing { WaterFlow.homeProgress(it) }
