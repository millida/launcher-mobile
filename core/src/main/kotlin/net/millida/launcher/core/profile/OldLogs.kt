package net.millida.launcher.core.profile

import java.io.File

/**
 * Logs and crash reports older than two weeks in every build (desktop
 * diskusage.rs): on a phone they add up, and nothing reads them after the
 * crash they describe. Only plain files inside logs/ and crash-reports/ of a
 * build are counted or removed; a link out of the build is not followed.
 */
object OldLogs {
    const val DAYS = 14
    private val DIRS = listOf("logs", "crash-reports")
    private const val DAY_MS = 24 * 3600 * 1000L

    fun files(profilesRoot: File, now: Long = System.currentTimeMillis()): List<File> {
        val cutoff = now - DAYS * DAY_MS
        val builds = profilesRoot.listFiles { file -> file.isDirectory }.orEmpty()
        return builds.flatMap { build ->
            DIRS.flatMap { name ->
                val dir = File(build, name)
                if (!dir.isDirectory || !dir.canonicalPath.startsWith(build.canonicalPath)) {
                    emptyList()
                } else {
                    dir.walkTopDown().onEnter { it.canonicalPath.startsWith(dir.canonicalPath) }
                        .filter { it.isFile && it.lastModified() in 1 until cutoff }
                        .toList()
                }
            }
        }
    }

    fun size(profilesRoot: File, now: Long = System.currentTimeMillis()): Long = files(profilesRoot, now).sumOf { it.length() }

    /** The bytes freed. A file that cannot be removed stays and is not counted. */
    fun clean(profilesRoot: File, now: Long = System.currentTimeMillis()): Long =
        files(profilesRoot, now).sumOf { file -> val bytes = file.length(); if (file.delete()) bytes else 0L }
}
