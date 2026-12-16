package com.example.data

import android.content.Context
import android.webkit.WebResourceResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Locale

data class OtaBundleInfo(
    val hasDownloadedBundle: Boolean = false,
    val commitSha: String = "",
    val commitMessage: String = "",
    val updatedAtMs: Long = 0L,
    val lastCheckedAtMs: Long = 0L,
    val fileCount: Int = 0,
    val branch: String = "main"
) {
    val shortSha: String
        get() = if (commitSha.length >= 7) commitSha.take(7) else commitSha
}

sealed class OtaCheckResult {
    data class Updated(val info: OtaBundleInfo, val downloadedFilesCount: Int) : OtaCheckResult()
    data class UpToDate(val info: OtaBundleInfo) : OtaCheckResult()
    data class Failed(val reason: String, val info: OtaBundleInfo) : OtaCheckResult()
}

/**
 * Over-The-Air (OTA) web bundle manager that downloads static web assets (HTML, CSS, JS, images, fonts)
 * directly from the user's GitHub repository (`main` branch by default), diffs by Git blob SHA so only
 * changed files are fetched, atomically swaps bundles, and serves them locally over a virtual HTTPS origin
 * with automatic fallback to `assets/web_bundle/`.
 */
class WebOtaManager(
    private val context: Context,
    private val github: GitHubVaultClient = GitHubVaultClient()
) {
    companion object {
        const val VIRTUAL_HOST = "appassets.androidplatform.net"
        const val ENTRY_URL = "https://$VIRTUAL_HOST/index.html"
        private const val BUNDLED_ASSET_PREFIX = "web_bundle"
        private const val MAX_FILE_SIZE_BYTES = 2_500_000L

        private val ALLOWED_EXTENSIONS = setOf(
            "html", "htm", "css", "js", "mjs", "json",
            "svg", "png", "jpg", "jpeg", "webp", "gif", "ico",
            "woff", "woff2", "ttf", "otf", "mp3", "ogg", "wav"
        )

        private val EXCLUDED_PREFIXES = listOf(
            "vault/",
            ".git",
            ".github/",
            "node_modules/",
            "app/",
            "gradle/",
            "android-app/",
            "estás-muy-lejos apk/",
            "estas-muy-lejos apk/",
            ".aistudio/",
            "public/"
        )

        fun isAllowedWebAssetPath(path: String): Boolean {
            val clean = path.trim()
            if (clean.isEmpty() || clean.startsWith("/") || clean.contains("..")) return false
            val low = clean.lowercase(Locale.ROOT)
            if (EXCLUDED_PREFIXES.any { low.startsWith(it) }) return false
            if (low.startsWith("panel") || low.contains("/panel")) return false
            if (low == "readme.md" || low.startsWith("license")) return false
            val ext = low.substringAfterLast('.', missingDelimiterValue = "")
            return ext in ALLOWED_EXTENSIONS
        }

        fun guessMimeType(path: String): String {
            return when (path.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                "html", "htm" -> "text/html"
                "css" -> "text/css"
                "js", "mjs" -> "application/javascript"
                "json" -> "application/json"
                "svg" -> "image/svg+xml"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "ico" -> "image/x-icon"
                "woff" -> "font/woff"
                "woff2" -> "font/woff2"
                "ttf" -> "font/ttf"
                "otf" -> "font/otf"
                "mp3" -> "audio/mpeg"
                "ogg" -> "audio/ogg"
                "wav" -> "audio/wav"
                else -> "application/octet-stream"
            }
        }
    }

    private val rootDir = File(context.filesDir, "web_ota")
    private val currentDir = File(rootDir, "current")
    private val stagingDir = File(rootDir, "staging")
    private val backupDir = File(rootDir, "backup")
    private val metaFile = File(rootDir, "meta.json")
    private val updateMutex = Mutex()

    fun getCurrentInfo(): OtaBundleInfo {
        val meta = readMetaJson()
        val indexExists = File(currentDir, "index.html").isFile
        return OtaBundleInfo(
            hasDownloadedBundle = indexExists && meta.optString("commitSha", "").isNotBlank(),
            commitSha = if (indexExists) meta.optString("commitSha", "") else "",
            commitMessage = if (indexExists) meta.optString("commitMessage", "") else "",
            updatedAtMs = if (indexExists) meta.optLong("updatedAtMs", 0L) else 0L,
            lastCheckedAtMs = meta.optLong("lastCheckedAtMs", 0L),
            fileCount = if (indexExists) meta.optInt("fileCount", 0) else 0,
            branch = meta.optString("branch", "main").ifBlank { "main" }
        )
    }

    suspend fun checkForUpdates(
        cfg: VaultRepoConfig,
        branch: String = "main",
        forceRedownload: Boolean = false
    ): OtaCheckResult = withContext(Dispatchers.IO) {
        updateMutex.withLock {
            val targetBranch = branch.trim().ifBlank { "main" }
            val existingMeta = readMetaJson()
            val prevSha = existingMeta.optString("commitSha", "")
            val prevBranch = existingMeta.optString("branch", "main")
            val prevFileShas = parseFileShas(existingMeta.optJSONObject("fileShas"))
            val hasCurrentIndex = File(currentDir, "index.html").isFile

            try {
                val latestCommit = github.getLatestCommit(cfg, targetBranch)
                val nowMs = System.currentTimeMillis()

                if (!forceRedownload &&
                    hasCurrentIndex &&
                    latestCommit.sha.isNotEmpty() &&
                    latestCommit.sha == prevSha &&
                    targetBranch == prevBranch
                ) {
                    existingMeta.put("lastCheckedAtMs", nowMs)
                    writeMetaJson(existingMeta)
                    return@withLock OtaCheckResult.UpToDate(getCurrentInfo())
                }

                val treeEntries = github.getRecursiveTree(cfg, latestCommit.sha)
                    .filter { isAllowedWebAssetPath(it.path) && it.size <= MAX_FILE_SIZE_BYTES }

                if (treeEntries.none { it.path.equals("index.html", ignoreCase = true) }) {
                    return@withLock OtaCheckResult.Failed(
                        reason = "No se encontró index.html en la rama $targetBranch.",
                        info = getCurrentInfo()
                    )
                }

                if (stagingDir.exists()) stagingDir.deleteRecursively()
                stagingDir.mkdirs()

                val nextFileShas = LinkedHashMap<String, String>()
                var downloadedCount = 0

                for (entry in treeEntries) {
                    val stagedFile = safeChildFile(stagingDir, entry.path) ?: continue
                    stagedFile.parentFile?.mkdirs()

                    val prevBlobSha = prevFileShas[entry.path]
                    val prevLocalFile = safeChildFile(currentDir, entry.path)

                    if (!forceRedownload &&
                        prevBlobSha == entry.sha &&
                        prevLocalFile != null &&
                        prevLocalFile.isFile
                    ) {
                        prevLocalFile.copyTo(stagedFile, overwrite = true)
                    } else {
                        val bytes = github.getBlobBytes(cfg, entry.sha)
                        stagedFile.writeBytes(bytes)
                        downloadedCount++
                    }
                    nextFileShas[entry.path] = entry.sha
                }

                val stagedIndex = File(stagingDir, "index.html")
                if (!stagedIndex.isFile || stagedIndex.length() < 50L) {
                    stagingDir.deleteRecursively()
                    return@withLock OtaCheckResult.Failed(
                        reason = "El archivo index.html descargado está incompleto.",
                        info = getCurrentInfo()
                    )
                }

                // Atomic directory swap with rollback safety
                if (backupDir.exists()) backupDir.deleteRecursively()
                if (currentDir.exists() && !currentDir.renameTo(backupDir)) {
                    currentDir.deleteRecursively()
                }
                if (!stagingDir.renameTo(currentDir)) {
                    // Fallback copy if rename across dirs fails
                    currentDir.mkdirs()
                    stagingDir.copyRecursively(currentDir, overwrite = true)
                    stagingDir.deleteRecursively()
                }
                if (backupDir.exists()) backupDir.deleteRecursively()

                val nextMeta = JSONObject().apply {
                    put("commitSha", latestCommit.sha)
                    put("commitMessage", latestCommit.message.take(120))
                    put("updatedAtMs", nowMs)
                    put("lastCheckedAtMs", nowMs)
                    put("fileCount", nextFileShas.size)
                    put("branch", targetBranch)
                    put("fileShas", JSONObject(nextFileShas as Map<*, *>))
                }
                writeMetaJson(nextMeta)

                OtaCheckResult.Updated(
                    info = getCurrentInfo(),
                    downloadedFilesCount = downloadedCount
                )
            } catch (e: Exception) {
                OtaCheckResult.Failed(
                    reason = e.message ?: "Error al buscar actualizaciones OTA.",
                    info = getCurrentInfo()
                )
            }
        }
    }

    suspend fun resetToBundledSnapshot(): OtaBundleInfo = withContext(Dispatchers.IO) {
        updateMutex.withLock {
            if (currentDir.exists()) currentDir.deleteRecursively()
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            if (backupDir.exists()) backupDir.deleteRecursively()
            if (metaFile.exists()) metaFile.delete()
            getCurrentInfo()
        }
    }

    /**
     * Reads `vault-config.js` from the downloaded OTA bundle (if present) and extracts
     * the JSON object assigned to `window.ENCRYPTED_VAULT_CONFIG`.
     */
    fun readOtaEncryptedConfigJson(): String? {
        val cfgFile = File(currentDir, "vault-config.js")
        if (!cfgFile.isFile) return null
        return try {
            val text = cfgFile.readText(Charsets.UTF_8)
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start in 0 until end) text.substring(start, end + 1) else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Resolves a virtual-host request path against the downloaded OTA bundle first,
     * falling back to the APK's bundled `assets/web_bundle/` snapshot.
     * When serving `index.html` and [htmlHeadInjection] is provided, injects the bridge script
     * cleanly in memory right before `</head>` without mutating the cached file on disk.
     */
    fun openAssetResponse(
        rawPath: String,
        htmlHeadInjection: String? = null
    ): WebResourceResponse? {
        val cleanPath = rawPath
            .substringBefore('?')
            .substringBefore('#')
            .trimStart('/')
            .ifEmpty { "index.html" }

        if (cleanPath.contains("..")) return null

        val mimeType = guessMimeType(cleanPath)
        val encoding = if (mimeType.startsWith("text/") ||
            mimeType == "application/javascript" ||
            mimeType == "application/json" ||
            mimeType == "image/svg+xml"
        ) "UTF-8" else null

        val headers = mapOf(
            "Cache-Control" to "no-store, no-cache, must-revalidate",
            "Pragma" to "no-cache"
        )

        val isHtmlEntry = cleanPath.equals("index.html", ignoreCase = true) &&
            !htmlHeadInjection.isNullOrBlank()

        fun buildHtmlStream(rawBytes: ByteArray): ByteArrayInputStream {
            val html = String(rawBytes, Charsets.UTF_8)
            val injected = if (html.contains("</head>", ignoreCase = true)) {
                html.replaceFirst(
                    Regex("</head>", RegexOption.IGNORE_CASE),
                    Regex.escapeReplacement("$htmlHeadInjection\n</head>")
                )
            } else {
                "$htmlHeadInjection\n$html"
            }
            return ByteArrayInputStream(injected.toByteArray(Charsets.UTF_8))
        }

        // 1. Prefer OTA-downloaded file from GitHub
        val otaFile = safeChildFile(currentDir, cleanPath)
        if (otaFile != null && otaFile.isFile) {
            val stream = if (isHtmlEntry) {
                buildHtmlStream(otaFile.readBytes())
            } else {
                FileInputStream(otaFile)
            }
            return WebResourceResponse(
                mimeType,
                encoding,
                200,
                "OK",
                headers,
                stream
            )
        }

        // 2. Fallback to bundled snapshot inside APK assets
        return try {
            val assetStream = context.assets.open("$BUNDLED_ASSET_PREFIX/$cleanPath")
            val stream = if (isHtmlEntry) {
                val bytes = assetStream.use { it.readBytes() }
                buildHtmlStream(bytes)
            } else {
                assetStream
            }
            WebResourceResponse(mimeType, encoding, 200, "OK", headers, stream)
        } catch (_: Exception) {
            WebResourceResponse(
                "text/plain",
                "UTF-8",
                404,
                "Not Found",
                headers,
                ByteArrayInputStream(ByteArray(0))
            )
        }
    }

    private fun safeChildFile(parent: File, relativePath: String): File? {
        if (relativePath.contains("..") || relativePath.startsWith("/")) return null
        val target = File(parent, relativePath)
        val parentCanon = parent.canonicalPath
        val targetCanon = target.canonicalPath
        return if (targetCanon == parentCanon || targetCanon.startsWith("$parentCanon${File.separator}")) {
            target
        } else {
            null
        }
    }

    private fun readMetaJson(): JSONObject {
        if (!metaFile.isFile) return JSONObject()
        return try {
            JSONObject(metaFile.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun writeMetaJson(obj: JSONObject) {
        rootDir.mkdirs()
        metaFile.writeText(obj.toString(), Charsets.UTF_8)
    }

    private fun parseFileShas(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val iter = obj.keys()
        while (iter.hasNext()) {
            val key = iter.next()
            val v = obj.optString(key, "")
            if (v.isNotEmpty()) out[key] = v
        }
        return out
    }
}
