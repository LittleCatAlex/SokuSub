package com.sokusub.app.update

/**
 * Lightweight semantic version comparator (major.minor.patch).
 * Strips leading "v"/"V" and ignores "-prerelease" / "+build" suffixes.
 */
object SemVerComparator {

    private val VERSION_REGEX = Regex("""^[vV]?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:[-+].*)?$""")

    fun parse(version: String): Triple<Int, Int, Int>? {
        val trimmed = version.trim()
        val match = VERSION_REGEX.matchEntire(trimmed) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
        val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
        return Triple(major, minor, patch)
    }

    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remote = parse(remoteVersion) ?: return false
        val current = parse(currentVersion) ?: return false
        if (remote.first != current.first) return remote.first > current.first
        if (remote.second != current.second) return remote.second > current.second
        return remote.third > current.third
    }
}
