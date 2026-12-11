package com.mine.instant

import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Finds the newest Minecraft release that Mojang has published.
 *
 * The version manifest is downloaded on every start. The last good copy is kept
 * in [cacheFile], so a start without network still knows the newest release it has seen.
 * Call from a background thread.
 */
object MineVersionResolver {

    private val MANIFEST_URLS = listOf(
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json",
        "https://launchermeta.mojang.com/mc/game/version_manifest_v2.json"
    )

    /** Version id of the newest release, for example "26.4". Throws [IOException] if unknown. */
    @JvmStatic
    @Throws(IOException::class)
    fun latestRelease(cacheFile: File?): String {
        var json: String? = null
        for (address in MANIFEST_URLS) {
            try {
                json = download(address)
                break
            } catch (ignored: IOException) {
                // try the next address
            }
        }
        if (json != null) {
            cacheFile?.let { runCatching { it.writeText(json) } }
        } else if (cacheFile != null && cacheFile.isFile) {
            json = cacheFile.readText()
        }
        if (json == null) throw IOException("Cannot get the Minecraft version list")
        return parseLatestRelease(json)
    }

    /** Pure parsing, no network. */
    @JvmStatic
    @Throws(IOException::class)
    fun parseLatestRelease(json: String): String {
        try {
            val root = JsonParser.parseString(json).asJsonObject
            val latest = root.getAsJsonObject("latest")?.get("release")?.asString
            if (!latest.isNullOrEmpty()) return latest
            // No "latest" block: take the first release in the list (the list is newest first)
            for (element in root.getAsJsonArray("versions")) {
                val version = element.asJsonObject
                if (version.get("type").asString == "release") {
                    return version.get("id").asString
                }
            }
        } catch (e: RuntimeException) {
            throw IOException("Bad version list", e)
        }
        throw IOException("No release in the version list")
    }

    private fun download(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 15000
        try {
            if (connection.responseCode != 200) {
                throw IOException("HTTP " + connection.responseCode)
            }
            return connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            connection.disconnect()
        }
    }
}
