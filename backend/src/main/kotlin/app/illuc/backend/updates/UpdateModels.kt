package app.illuc.backend.updates

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class UpdateCheckStatus {
    @SerialName("available")
    AVAILABLE,

    @SerialName("current")
    CURRENT,

    @SerialName("disabled")
    DISABLED,

    @SerialName("unavailable")
    UNAVAILABLE,

    @SerialName("checking")
    CHECKING,
}

@Serializable
data class UpdateStatus(
    val installedVersion: String,
    val latestVersion: String? = null,
    val status: UpdateCheckStatus,
    val channel: String,
    val pinned: Boolean,
    val releaseUrl: String? = null,
    val checkedAt: String? = null,
)

data class SemVer(
    val major: Long,
    val minor: Long,
    val patch: Long,
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        val majorCmp = major.compareTo(other.major)
        if (majorCmp != 0) return majorCmp
        val minorCmp = minor.compareTo(other.minor)
        if (minorCmp != 0) return minorCmp
        return patch.compareTo(other.patch)
    }

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val STRICT_STABLE_REGEX = Regex("""^v?(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$""")

        fun parseStrictStable(raw: String): SemVer? {
            val match = STRICT_STABLE_REGEX.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toLongOrNull() ?: return null
            val minor = match.groupValues[2].toLongOrNull() ?: return null
            val patch = match.groupValues[3].toLongOrNull() ?: return null
            return SemVer(major, minor, patch)
        }
    }
}

data class InstalledVersion(
    val core: SemVer,
    val isPrerelease: Boolean,
) {
    fun isNewerStable(candidate: SemVer): Boolean {
        val cmp = candidate.compareTo(core)
        return cmp > 0 || (cmp == 0 && isPrerelease)
    }

    companion object {
        private val INSTALLED_SEMVER_REGEX =
            Regex("""^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$""")

        fun normalize(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.length >= 2 && (trimmed[0] == 'v' || trimmed[0] == 'V') && trimmed[1].isDigit()) {
                return trimmed.substring(1)
            }
            return trimmed
        }

        fun parse(raw: String): InstalledVersion? {
            val normalized = normalize(raw)
            val match = INSTALLED_SEMVER_REGEX.matchEntire(normalized) ?: return null
            val major = match.groupValues[1].toLongOrNull() ?: return null
            val minor = match.groupValues[2].toLongOrNull() ?: return null
            val patch = match.groupValues[3].toLongOrNull() ?: return null
            val isPrerelease = match.groupValues[4].isNotEmpty()
            return InstalledVersion(SemVer(major, minor, patch), isPrerelease)
        }
    }
}

sealed interface ReleaseChannelTrack {
    fun matches(version: SemVer): Boolean

    data object AnyStable : ReleaseChannelTrack {
        override fun matches(version: SemVer): Boolean = true
    }

    data class Major(val major: Long) : ReleaseChannelTrack {
        override fun matches(version: SemVer): Boolean = version.major == major
    }

    data class Minor(val major: Long, val minor: Long) : ReleaseChannelTrack {
        override fun matches(version: SemVer): Boolean = version.major == major && version.minor == minor
    }
}

data class ImageChannelSpec(
    val channel: String,
    val pinned: Boolean,
    val track: ReleaseChannelTrack,
)

object ImageChannelParser {
    private val MAJOR_TAG_REGEX = Regex("""^v?(0|[1-9][0-9]*)$""")
    private val MINOR_TAG_REGEX = Regex("""^v?(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$""")

    fun parse(imageReference: String?): ImageChannelSpec {
        val trimmed = imageReference?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return ImageChannelSpec(
                channel = "unknown",
                pinned = true,
                track = ReleaseChannelTrack.AnyStable,
            )
        }

        val atIndex = trimmed.indexOf('@')
        val hasDigest = atIndex >= 0 && atIndex < trimmed.lastIndex
        val nameAndTag = if (atIndex >= 0) trimmed.substring(0, atIndex) else trimmed

        val lastSlash = nameAndTag.lastIndexOf('/')
        val lastColon = nameAndTag.lastIndexOf(':')
        val tag = if (lastColon > lastSlash && lastColon < nameAndTag.lastIndex) {
            nameAndTag.substring(lastColon + 1)
        } else {
            null
        }

        if (tag == null) {
            return if (hasDigest) {
                ImageChannelSpec(
                    channel = "digest",
                    pinned = true,
                    track = ReleaseChannelTrack.AnyStable,
                )
            } else {
                ImageChannelSpec(
                    channel = "latest",
                    pinned = false,
                    track = ReleaseChannelTrack.AnyStable,
                )
            }
        }

        if (tag == "latest" || tag == "edge") {
            return ImageChannelSpec(
                channel = tag,
                pinned = hasDigest,
                track = ReleaseChannelTrack.AnyStable,
            )
        }

        val majorMatch = MAJOR_TAG_REGEX.matchEntire(tag)
        if (majorMatch != null) {
            val major = majorMatch.groupValues[1].toLongOrNull()
            if (major != null) {
                return ImageChannelSpec(
                    channel = major.toString(),
                    pinned = hasDigest,
                    track = ReleaseChannelTrack.Major(major),
                )
            }
        }

        val minorMatch = MINOR_TAG_REGEX.matchEntire(tag)
        if (minorMatch != null) {
            val major = minorMatch.groupValues[1].toLongOrNull()
            val minor = minorMatch.groupValues[2].toLongOrNull()
            if (major != null && minor != null) {
                return ImageChannelSpec(
                    channel = "$major.$minor",
                    pinned = hasDigest,
                    track = ReleaseChannelTrack.Minor(major, minor),
                )
            }
        }

        val fullVersion = SemVer.parseStrictStable(tag)
        if (fullVersion != null) {
            return ImageChannelSpec(
                channel = fullVersion.toString(),
                pinned = true,
                track = ReleaseChannelTrack.AnyStable,
            )
        }

        return ImageChannelSpec(
            channel = tag,
            pinned = true,
            track = ReleaseChannelTrack.AnyStable,
        )
    }
}
