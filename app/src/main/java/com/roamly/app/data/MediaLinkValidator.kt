package com.roamly.app.data

import java.net.URI

object MediaLinkValidator {
    fun isAllowed(provider: String, rawUrl: String): Boolean {
        return try {
            val uri = URI(rawUrl.trim())
            if (uri.scheme != "https" || uri.userInfo != null || uri.host == null) return false
            val host = uri.host.lowercase().removePrefix("www.")
            val path = uri.path.orEmpty()
            when (provider.lowercase()) {
                "instagram" -> host == "instagram.com" && Regex("^/(p|reel|tv)/[A-Za-z0-9_-]+/?$|^/[A-Za-z0-9_.]+/?$").matches(path)
                "youtube" -> (host == "youtube.com" && (
                    (path == "/watch" && Regex("(^|&)v=[A-Za-z0-9_-]+(&|$)").containsMatchIn(uri.rawQuery.orEmpty())) ||
                    Regex("^/shorts/[A-Za-z0-9_-]+/?$").matches(path)
                )) || (host == "youtu.be" && path.matches(Regex("^/[A-Za-z0-9_-]+/?$")))
                else -> false
            }
        } catch (_: Exception) { false }
    }
}
