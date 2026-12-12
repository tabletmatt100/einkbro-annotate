package info.plateaukao.einkbro.annotation

import android.content.Context
import android.content.SharedPreferences
import java.net.URI
import java.util.Locale

object PassthroughSiteMatcher {

    fun normalizeSiteKey(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val hasScheme = trimmed.contains("://")
        val candidate = if (hasScheme) trimmed else "https://$trimmed"

        parseWithUri(candidate)?.let { return it }
        return parseFallback(trimmed, hasScheme)
    }

    fun matches(url: String?, configuredKeys: Set<String>): Boolean {
        if (url.isNullOrBlank() || configuredKeys.isEmpty()) return false
        val siteKey = normalizeSiteKey(url) ?: return false
        val hostOnly = extractHostOnly(siteKey)
        return siteKey in configuredKeys || hostOnly in configuredKeys
    }

    internal fun extractHostOnly(siteKey: String): String {
        if (siteKey.startsWith("[")) {
            val endBracket = siteKey.indexOf(']')
            if (endBracket > 0) {
                return siteKey.substring(0, endBracket + 1)
            }
        }
        return siteKey.substringBefore(':')
    }

    private fun parseWithUri(candidate: String): String? {
        val uri = try {
            URI(candidate)
        } catch (_: Exception) {
            return null
        }
        val host = uri.host?.trim()?.lowercase(Locale.ROOT)
        if (host.isNullOrEmpty()) return null

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val port = uri.port
        return formatSiteKey(host, port, scheme)
    }

    private fun parseFallback(trimmed: String, hasScheme: Boolean): String? {
        val scheme: String
        val withoutScheme: String
        if (hasScheme) {
            val idx = trimmed.indexOf("://")
            scheme = trimmed.substring(0, idx).lowercase(Locale.ROOT)
            withoutScheme = trimmed.substring(idx + 3)
        } else {
            scheme = "https"
            withoutScheme = trimmed
        }

        val authorityEnd = withoutScheme.indexOfAny(charArrayOf('/', '?', '#'))
        val rawAuthority = if (authorityEnd >= 0) {
            withoutScheme.substring(0, authorityEnd)
        } else {
            withoutScheme
        }
        val authority = rawAuthority.substringAfterLast('@').trim()
        if (authority.isEmpty()) return null

        val host: String
        val port: Int
        if (authority.startsWith("[")) {
            val closeBracket = authority.indexOf(']')
            if (closeBracket <= 1) return null
            host = authority.substring(0, closeBracket + 1).lowercase(Locale.ROOT)
            val rest = authority.substring(closeBracket + 1)
            port = when {
                rest.isEmpty() -> -1
                rest.startsWith(":") -> rest.substring(1).toIntOrNull()?.takeIf { it > 0 } ?: return null
                else -> return null
            }
        } else {
            val colonIdx = authority.indexOf(':')
            if (colonIdx < 0) {
                host = authority.lowercase(Locale.ROOT)
                port = -1
            } else {
                if (authority.indexOf(':', colonIdx + 1) >= 0) return null
                host = authority.substring(0, colonIdx).lowercase(Locale.ROOT)
                val portStr = authority.substring(colonIdx + 1)
                port = if (portStr.isEmpty()) {
                    -1
                } else {
                    portStr.toIntOrNull()?.takeIf { it > 0 } ?: return null
                }
            }
        }

        if (host.isBlank() || host.any { it.isWhitespace() }) return null
        return formatSiteKey(host, port, scheme)
    }

    private fun formatSiteKey(host: String, port: Int, scheme: String?): String {
        val isDefaultPort = (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
        return if (port > 0 && !isDefaultPort) "$host:$port" else host
    }
}

class PassthroughSiteStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    fun getSites(): List<String> = readMutableSet().sorted()

    fun isPassthroughSite(url: String?): Boolean =
        PassthroughSiteMatcher.matches(url, readMutableSet())

    fun addSite(rawUrlOrHost: String): Boolean {
        val key = PassthroughSiteMatcher.normalizeSiteKey(rawUrlOrHost) ?: return false
        val sites = readMutableSet()
        val added = sites.add(key)
        if (added) {
            writeSet(sites)
        }
        return added
    }

    fun removeSite(siteKey: String): Boolean {
        val normalized = PassthroughSiteMatcher.normalizeSiteKey(siteKey)
        val sites = readMutableSet()
        val removed = sites.remove(siteKey) || (normalized != null && sites.remove(normalized))
        if (removed) {
            writeSet(sites)
        }
        return removed
    }

    fun toggleSite(url: String): Boolean {
        val siteKey = PassthroughSiteMatcher.normalizeSiteKey(url) ?: return false
        val hostOnly = PassthroughSiteMatcher.extractHostOnly(siteKey)
        val sites = readMutableSet()
        return if (siteKey in sites || hostOnly in sites) {
            sites.remove(siteKey)
            sites.remove(hostOnly)
            writeSet(sites)
            false
        } else {
            sites.add(siteKey)
            writeSet(sites)
            true
        }
    }

    private fun readMutableSet(): MutableSet<String> =
        HashSet(prefs.getStringSet(KEY_SITES, emptySet()).orEmpty())

    private fun writeSet(sites: Set<String>) {
        prefs.edit().putStringSet(KEY_SITES, HashSet(sites)).apply()
    }

    companion object {
        const val PREFS_NAME = "einkbro_passthrough_sites"
        const val KEY_SITES = "passthrough_sites"
    }
}
