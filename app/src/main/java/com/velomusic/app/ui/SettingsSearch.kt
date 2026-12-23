package com.velomusic.app.ui

/**
 * The settings page's own index (v2.6.0).
 *
 * The page is long and grouped by subject; this is every group written down with the words
 * a listener is likely to search for - in Korean and in the English the switches print -
 * so the search field and the category chips above the page can answer "where is the
 * translation switch" without scrolling to guess.
 *
 * Pure data and pure matching, so the page and the tests read the same answer.
 */
data class SettingEntry(
    /** Index into [SettingsSpec.categories]. */
    val category: Int,
    val group: String,
    /** The switches inside the group that are worth naming in a result. */
    val items: List<String>,
    val keywords: List<String>
)

object SettingsSearch {

    val entries: List<SettingEntry> = listOf(
        SettingEntry(
            category = 0,
            group = "유튜브 계정",
            items = listOf("로그인", "로그아웃"),
            keywords = listOf("유튜브", "계정", "로그인", "구독", "재생목록", "youtube", "account", "cookie")
        ),
        SettingEntry(
            category = 1,
            group = "다음 곡",
            items = listOf("곡 사이 쉼", "자동 재생", "추천에서 반주 빼기", "다음 곡 출처"),
            keywords = listOf(
                "쉼", "간격", "크로스페이드", "자동재생", "다음곡", "추천", "gap", "autoplay",
                // v2.14.4: the switch that keeps backing tracks out of the shelves.
                "반주", "인스트루멘탈", "instrumental", "inst", "mr", "노래방", "karaoke",
                "추천 필터", "recommendation"
            )
        ),
        SettingEntry(
            category = 1,
            group = "Velo Connect",
            items = listOf("기기 연결", "홈 카드", "원격 재생"),
            keywords = listOf("velo connect", "기기", "연결", "원격", "이어듣기", "홈카드", "remote", "device")
        ),
        SettingEntry(
            category = 1,
            group = "저장 공간",
            items = listOf("캐시 지우기", "다운로드", "모바일 데이터에서도 대기열 미리 받기", "스마트 캐시"),
            keywords = listOf("저장", "용량", "캐시", "오프라인", "다운로드", "cache", "storage", "download", "모바일", "데이터", "프리캐시", "프리페치", "prefetch", "mobile")
        ),
        SettingEntry(
            category = 2,
            group = "영상 화질",
            items = listOf("자동", "고화질", "표준", "데이터 절약"),
            keywords = listOf("화질", "영상", "동영상", "video", "quality", "1080", "720", "480", "뮤직비디오", "mv", "loop")
        ),
        SettingEntry(
            category = 2,
            group = "고급 오디오 & 이퀄라이저",
            items = listOf("이퀄라이저", "공간 음향", "모노 오디오", "Dolby Atmos"),
            keywords = listOf("음질", "오디오", "이퀄라이저", "eq", "공간음향", "모노", "돌비", "atmos", "audio", "sound")
        ),
        SettingEntry(
            category = 2,
            group = "실험실",
            items = listOf("안드로이드 오디오 효과"),
            keywords = listOf("실험실", "lab", "실험", "오디오 효과", "bass", "boost")
        ),
        SettingEntry(
            category = 3,
            group = "가사 표시",
            items = listOf("가사 스타일", "줄 간격", "글자 크기", "단어별 가사", "번역"),
            keywords = listOf("가사", "번역", "글자", "크기", "간격", "단어", "lyrics", "translation", "font")
        ),
        SettingEntry(
            category = 4,
            group = "테마 및 화면",
            items = listOf("라이트/다크", "애니메이션 속도"),
            keywords = listOf("테마", "다크", "라이트", "밝기", "애니메이션", "속도", "모션", "theme", "dark", "light", "motion")
        ),
        SettingEntry(
            category = 4,
            group = "시작 로딩",
            items = listOf("나눠 불러오기", "한 번에 모두 불러오기"),
            keywords = listOf("시작", "로딩", "빠른 시작", "로딩 속도", "홈 로딩", "startup", "loading", "home")
        ),
        SettingEntry(
            category = 4,
            group = "개인화",
            items = listOf("플레이어만 다크"),
            keywords = listOf("개인화", "플레이어", "다크 모드", "player")
        ),
        SettingEntry(
            category = 4,
            group = "보관함 · 재생목록",
            items = listOf("플레이리스트 배경", "보관함 기본 탭", "단색 그라데이션"),
            keywords = listOf("보관함", "재생목록", "플레이리스트", "배경", "그라데이션", "블러", "기본 탭", "library", "playlist", "tab")
        ),
        SettingEntry(
            category = 4,
            group = "움직이는 재생 화면",
            items = listOf("Canvas", "뮤직비디오"),
            keywords = listOf("움직이는", "canvas", "뮤직비디오", "영상", "재생 화면", "video")
        ),
        SettingEntry(
            category = 5,
            group = "음악 검색 방식",
            items = listOf("iTunes", "유튜브 뮤직", "유튜브 본체"),
            keywords = listOf("검색", "itunes", "유튜브", "뮤직", "search", "source")
        ),
        SettingEntry(
            category = 5,
            group = "차트",
            items = listOf("TOP 100 차트", "지금 인기"),
            keywords = listOf("차트", "멜론", "애플뮤직", "인기", "top100", "chart")
        ),
        SettingEntry(
            category = 6,
            group = "홈 배너",
            items = listOf("오늘의 믹스", "내 플레이리스트", "통계", "큐레이션"),
            keywords = listOf("홈", "배너", "믹스", "큐레이션", "banner", "home")
        ),
        SettingEntry(
            category = 6,
            group = "추천 제외",
            items = listOf("차단한 곡", "차단 해제"),
            keywords = listOf("추천", "차단", "제외", "알고리즘", "block", "recommend")
        ),
        SettingEntry(
            category = 7,
            group = "데이터 관리",
            items = listOf("기록 삭제", "전체 초기화"),
            keywords = listOf("데이터", "삭제", "초기화", "백업", "data", "reset", "delete")
        ),
        SettingEntry(
            category = 7,
            group = "재생 진단 로그",
            items = listOf("재생 기록 복사", "진단", "로그"),
            keywords = listOf("진단", "로그", "재생", "끊김", "오류", "log", "diagnostics", "playback")
        ),
        SettingEntry(
            category = 7,
            group = "앱 정보",
            items = listOf("버전", "업데이트", "라이선스", "개인정보 처리방침"),
            keywords = listOf("버전", "업데이트", "정보", "라이선스", "개인정보", "about", "version", "update", "license")
        )
    )

    /** Every entry whose group, switches or words match [query]. An empty query matches all. */
    fun search(query: String): List<SettingEntry> {
        val q = normalize(query)
        if (q.isBlank()) return entries
        return entries.filter { entry ->
            val haystack = buildString {
                append(entry.group).append(' ')
                entry.items.forEach { append(it).append(' ') }
                entry.keywords.forEach { append(it).append(' ') }
                append(SettingsSpec.categories.getOrElse(entry.category) { "" })
            }
            val hay = normalize(haystack)
            // Every word of the query has to be somewhere: "가사 번역" finds the lyric row,
            // "가사 배경" finds nothing rather than everything about either word.
            q.split(' ').all { word -> hay.contains(word) }
        }
    }

    fun matches(category: Int, query: String): Int =
        search(query).count { it.category == category }

    /** The groups a category would show for this query, in page order. */
    fun groups(category: Int, query: String): List<String> =
        search(query).filter { it.category == category }.map { it.group }

    /** How many categories the query leaves standing. */
    fun categoryCount(query: String): Int =
        search(query).map { it.category }.distinct().size

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("\\s+"), " ").trim()
}
