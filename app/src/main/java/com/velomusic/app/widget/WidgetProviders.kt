package com.velomusic.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/**
 * The shared life of the five widgets: an update draws them, a resize draws them again,
 * and every widget has exactly one job - hand its ids to [VeloWidgets].
 */
abstract class BaseWidget : AppWidgetProvider() {

    abstract val kind: WidgetKind

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        super.onUpdate(context, manager, ids)
        VeloWidgets.request(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, manager, id, newOptions)
        VeloWidgets.request(context)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        VeloWidgets.request(context)
    }
}

/** 3x1: 이전 · 재생/일시정지 · 다음. */
class PlayControlWidget : BaseWidget() {
    override val kind = WidgetKind.PLAY
}

/** 4x2: 커버, 곡 정보, 재생 제어. */
class CoverWidget : BaseWidget() {
    override val kind = WidgetKind.COVER
}

/** 4x1: 지금 재생 중인 곡의 가사 한 줄. */
class LyricsWidget : BaseWidget() {
    override val kind = WidgetKind.LYRICS
}

/** 4x1: 오늘의 나만의 믹스. */
class MixWidget : BaseWidget() {
    override val kind = WidgetKind.MIX
}

/** 4x2: 최근 재생, 또는 좋아요한 곡. */
class RecentWidget : BaseWidget() {
    override val kind = WidgetKind.RECENT
}
