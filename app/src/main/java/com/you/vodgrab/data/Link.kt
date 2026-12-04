package com.you.vodgrab.data

enum class Site { TWITCH, KICK, UNKNOWN }
enum class Kind { LIVE, VOD, UNKNOWN }

class LinkInfo(val site: Site, val kind: Kind)

object Link {
    private val unknown = LinkInfo(Site.UNKNOWN, Kind.UNKNOWN)

    private val reserved = setOf(
        "videos", "directory", "downloads", "jobs", "turbo", "settings",
        "subscriptions", "friends", "wallet", "p", "search", "popout", "video"
    )

    fun parse(raw: String): LinkInfo {
        val s = raw.trim()
        val m = Regex("^(?:https?://)?([A-Za-z0-9.-]+)(?:/(.*))?$").find(s) ?: return unknown
        var host = m.groupValues[1].lowercase()
        if (host.startsWith("www.")) host = host.removePrefix("www.")
        if (host.startsWith("m.")) host = host.removePrefix("m.")
        val path = m.groupValues[2].substringBefore('?').substringBefore('#').trim('/')
        val segs = if (path.isEmpty()) emptyList() else path.split('/')

        if (host == "clips.twitch.tv") {
            return if (segs.isNotEmpty()) LinkInfo(Site.TWITCH, Kind.VOD) else unknown
        }

        if (host == "twitch.tv") {
            if (segs.isEmpty()) return unknown
            if (segs[0].equals("videos", true)) {
                return if (segs.size >= 2) LinkInfo(Site.TWITCH, Kind.VOD) else unknown
            }
            if (segs.size == 1) {
                return if (segs[0].lowercase() in reserved) unknown
                else LinkInfo(Site.TWITCH, Kind.LIVE)
            }
            if (segs.size >= 3 && segs[1].lowercase() in setOf("v", "video", "videos", "clip")) {
                return LinkInfo(Site.TWITCH, Kind.VOD)
            }
            return unknown
        }

        if (host == "kick.com") {
            if (segs.isEmpty()) return unknown
            if (segs[0].equals("video", true)) {
                return if (segs.size >= 2) LinkInfo(Site.KICK, Kind.VOD) else unknown
            }
            if (segs.size == 1) {
                return if (segs[0].lowercase() in reserved) unknown
                else LinkInfo(Site.KICK, Kind.LIVE)
            }
            if (segs.size >= 3 && segs[1].lowercase() in setOf("clips", "videos", "video")) {
                return LinkInfo(Site.KICK, Kind.VOD)
            }
            return unknown
        }

        return unknown
    }
}
