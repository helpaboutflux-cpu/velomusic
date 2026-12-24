package dev.lelonio.square.velo.data

import java.net.URLDecoder

/**
 * The three actions VeloMusic hands to Android as static launcher shortcuts (v2.15.2).
 *
 * The same shortcuts are what Samsung Modes and Routines lists under "앱 동작 실행": it
 * reads the app's static shortcuts (the menu a long press on the app icon shows) and runs
 * the one a routine names. Each shortcut is an explicit VIEW intent of this activity with a
 * `velomusic://action/<id>` link, so the action can also be started from a link or from an
 * explicit action / extra by an automation app.
 *
 * Pure, so the routing is checked in a unit test without an Activity.
 */
object AppShortcut {

    enum class Action(val id: String) {
        /** Opens the profile picker over the shell. */
        Profile("profile"),
        /** Loads today's mix and starts it at once. */
        TodayMix("mix"),
        /** Opens the search tab with the field focused. */
        Search("search")
    }

    const val SCHEME = "velomusic"
    const val HOST = "action"

    /** Action strings an explicit intent (a routine or an automation app) may send. */
    const val ACTION_PROFILE = "dev.lelonio.square.velo.action.PROFILE"
    const val ACTION_TODAY_MIX = "dev.lelonio.square.velo.action.TODAY_MIX"
    const val ACTION_SEARCH = "dev.lelonio.square.velo.action.SEARCH"

    /** An intent extra that names the action by id: "profile", "mix" or "search". */
    const val EXTRA_ACTION = "velo_action"

    /** The link the static shortcut for [action] carries. */
    fun uriOf(action: Action): String = "$SCHEME://$HOST/${action.id}"

    /** The action a custom intent action string names, if it is one of the three. */
    fun actionOf(intentAction: String?): Action? = when (intentAction?.trim()) {
        ACTION_PROFILE -> Action.Profile
        ACTION_TODAY_MIX -> Action.TodayMix
        ACTION_SEARCH -> Action.Search
        else -> null
    }

    /** Reads an id as written in a link or an extra. Case and surrounding blanks are ignored. */
    fun fromId(id: String?): Action? = when (id?.trim()?.lowercase()) {
        "profile", "profiles", "switch_profile", "profile_switch" -> Action.Profile
        "mix", "today_mix", "todaymix", "daily_mix", "dailymix" -> Action.TodayMix
        "search" -> Action.Search
        else -> null
    }

    /**
     * The action an incoming intent asks for, read from its action, its link
     * (`velomusic://action/mix`) or its extra. Null when the intent names none of the three,
     * so every other link or extra is left to its own handler.
     */
    fun parse(action: String?, data: String?, extra: String? = null): Action? {
        actionOf(action)?.let { return it }
        fromId(extra)?.let { return it }
        val uri = data?.trim().orEmpty()
        if (uri.isEmpty()) return null
        val prefix = "$SCHEME://$HOST"
        if (!uri.startsWith(prefix, ignoreCase = true)) return null
        val rest = uri.substring(prefix.length)
        // The link of this action only, not a longer host that merely starts with it.
        if (rest.isNotEmpty() && rest[0] != '/' && rest[0] != '?') return null
        val path = rest.substringBefore('?').trim('/')
        fromId(percentDecode(path))?.let { return it }
        val query = rest.substringAfter('?', "")
        if (query.isNotEmpty()) {
            query.split('&').forEach { pair ->
                val key = pair.substringBefore('=').trim().lowercase()
                if (key == "action" || key == "a" || key == "id") {
                    fromId(percentDecode(pair.substringAfter('=', "")))?.let { return it }
                }
            }
        }
        return null
    }

    private fun percentDecode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
