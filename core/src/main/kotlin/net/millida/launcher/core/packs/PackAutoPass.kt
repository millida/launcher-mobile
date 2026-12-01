package net.millida.launcher.core.packs

/**
 * Whether the background pass brings a catalogue build to its published
 * version now (desktop packAutoUpdate.ts). A pack is gigabytes, so only builds
 * the player actually plays, never over a mobile network on the phone, never
 * while a download is under way, and a version that already failed here waits
 * for «Играть», which says why, instead of being downloaded every half hour.
 */
object PackAutoPass {
    const val FIRST_MS = 2 * 60 * 1000L
    const val EVERY_MS = 30 * 60 * 1000L
    const val PLAYED_WITHIN_MS = 14 * 24 * 60 * 60 * 1000L

    enum class Skip { OFF, CURRENT, NOT_PLAYED, METERED, BUSY, FAILED }

    fun skip(allowed: Boolean, due: Boolean, lastPlayedAt: Long, now: Long, metered: Boolean, busy: Boolean, failed: Boolean): Skip? = when {
        !allowed -> Skip.OFF
        !due -> Skip.CURRENT
        lastPlayedAt <= 0 || now - lastPlayedAt > PLAYED_WITHIN_MS -> Skip.NOT_PLAYED
        metered -> Skip.METERED
        busy -> Skip.BUSY
        failed -> Skip.FAILED
        else -> null
    }

    fun attempt(profileId: String, versionId: String): String = "$profileId@$versionId"
}
