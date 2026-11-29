package net.millida.launcher.core.runtime

import java.io.File

/**
 * The game looks up `_minecraft._tcp` SRV records through JNDI DNS, which reads
 * nameservers from resolv.conf. Android has no /etc/resolv.conf, so without a file
 * every server reachable only by an SRV record fails to connect. The Android builds
 * of the runtime read the path from [PROPERTY].
 */
object ResolvConf {
    const val PROPERTY = "ext.net.resolvPath"
    const val FILE_NAME = "resolv.conf"

    val FALLBACK_SERVERS = listOf("1.1.1.1", "8.8.8.8")

    fun render(systemServers: List<String>): String =
        (systemServers.mapNotNull(::usable) + FALLBACK_SERVERS)
            .distinct()
            .joinToString(separator = "") { "nameserver $it\n" }

    fun write(directory: File, systemServers: List<String>): File {
        directory.mkdirs()
        val target = File(directory, FILE_NAME)
        val staging = File(directory, "$FILE_NAME.tmp")
        staging.writeText(render(systemServers))
        if (!staging.renameTo(target)) {
            target.delete()
            if (!staging.renameTo(target)) throw java.io.IOException("resolv.conf was not written to ${directory.absolutePath}")
        }
        return target
    }

    fun argument(file: File): String = "-D$PROPERTY=${file.absolutePath}"

    private fun usable(raw: String): String? {
        val address = raw.trim().removePrefix("/")
        if (address.isEmpty() || address.contains('%')) return null
        if (address.startsWith("fe80:", ignoreCase = true)) return null
        if (!address.all { it.isLetterOrDigit() || it == '.' || it == ':' }) return null
        return address
    }
}
