package com.example.data

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GitHubFileResult(
    val sha: String,
    val text: String,
    val etag: String = ""
)

sealed class GitHubConditionalResult {
    data object NotModified : GitHubConditionalResult()
    data object NotFound : GitHubConditionalResult()
    data class Modified(val file: GitHubFileResult) : GitHubConditionalResult()
}

class GitHubConflictException(message: String) : IOException(message)

class GitHubApiException(val code: Int, message: String) : IOException(message)

class GitHubVaultClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    companion object {
        fun configuredSecretToken(): String? {
            return BuildConfig.GITHUB_TOKEN.trim()
                .takeIf { it.isNotEmpty() && it != "MY_GITHUB_TOKEN" }
        }
    }

    private fun Request.Builder.addGitHubHeaders(token: String): Request.Builder {
        return this
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
    }

    private fun <T> executeWithTokenFallback(
        primaryToken: String,
        buildRequest: (token: String) -> Request,
        handleResponse: (Response, usedToken: String) -> T
    ): T {
        val secretToken = configuredSecretToken()
        val firstToken = primaryToken.trim().ifEmpty { secretToken.orEmpty() }
        val firstRes = httpClient.newCall(buildRequest(firstToken)).execute()
        if (firstRes.code == 401 && secretToken != null && secretToken != firstToken) {
            firstRes.close()
            httpClient.newCall(buildRequest(secretToken)).execute().use { retryRes ->
                return handleResponse(retryRes, secretToken)
            }
        }
        firstRes.use { res ->
            return handleResponse(res, firstToken)
        }
    }

    suspend fun getFile(
        cfg: VaultRepoConfig,
        path: String,
        branchOverride: String? = null
    ): GitHubFileResult? = withContext(Dispatchers.IO) {
        val branch = branchOverride ?: cfg.branch
        val encodedBranch = URLEncoder.encode(branch, "UTF-8")
        val url = "https://api.github.com/repos/${cfg.owner}/${cfg.repo}/contents/$path" +
            "?ref=$encodedBranch&_t=${System.currentTimeMillis()}"

        executeWithTokenFallback(
            primaryToken = cfg.token,
            buildRequest = { token ->
                Request.Builder()
                    .url(url)
                    .addGitHubHeaders(token)
                    .get()
                    .build()
            }
        ) { res, usedToken ->
            if (res.code == 404) return@executeWithTokenFallback null
            val bodyStr = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw GitHubApiException(res.code, "Error al sincronizar (${res.code})")
            }
            val json = JSONObject(bodyStr)
            val etag = res.header("ETag").orEmpty()
            val sha = json.optString("sha", "")
            val rawContent = json.optString("content", "")
            val text = if (rawContent.isNotEmpty()) {
                String(Base64Codec.decode(rawContent), Charsets.UTF_8)
            } else {
                val gitUrl = json.optString("git_url", "")
                if (gitUrl.isNotEmpty()) {
                    fetchBlobText(usedToken, gitUrl)
                } else {
                    ""
                }
            }
            GitHubFileResult(sha = sha, text = text, etag = etag)
        }
    }

    suspend fun getFileIfModified(
        cfg: VaultRepoConfig,
        path: String,
        ifNoneMatchEtag: String?,
        branchOverride: String? = null
    ): GitHubConditionalResult = withContext(Dispatchers.IO) {
        val branch = branchOverride ?: cfg.branch
        val encodedBranch = URLEncoder.encode(branch, "UTF-8")
        val url = "https://api.github.com/repos/${cfg.owner}/${cfg.repo}/contents/$path" +
            "?ref=$encodedBranch"

        executeWithTokenFallback(
            primaryToken = cfg.token,
            buildRequest = { token ->
                val builder = Request.Builder()
                    .url(url)
                    .addGitHubHeaders(token)
                    .header("Cache-Control", "no-cache")
                if (!ifNoneMatchEtag.isNullOrBlank()) {
                    builder.header("If-None-Match", ifNoneMatchEtag)
                }
                builder.get().build()
            }
        ) { res, usedToken ->
            if (res.code == 304) return@executeWithTokenFallback GitHubConditionalResult.NotModified
            if (res.code == 404) return@executeWithTokenFallback GitHubConditionalResult.NotFound
            val bodyStr = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw GitHubApiException(res.code, "Error al sincronizar (${res.code})")
            }
            val json = JSONObject(bodyStr)
            val etag = res.header("ETag").orEmpty()
            val sha = json.optString("sha", "")
            val rawContent = json.optString("content", "")
            val text = if (rawContent.isNotEmpty()) {
                String(Base64Codec.decode(rawContent), Charsets.UTF_8)
            } else {
                val gitUrl = json.optString("git_url", "")
                if (gitUrl.isNotEmpty()) {
                    fetchBlobText(usedToken, gitUrl)
                } else {
                    ""
                }
            }
            GitHubConditionalResult.Modified(GitHubFileResult(sha = sha, text = text, etag = etag))
        }
    }

    private fun fetchBlobText(token: String, gitUrl: String): String {
        val req = Request.Builder()
            .url(gitUrl)
            .addGitHubHeaders(token)
            .get()
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return ""
            val body = res.body?.string().orEmpty()
            val blobJson = JSONObject(body)
            val content = blobJson.optString("content", "")
            return if (content.isNotEmpty()) {
                String(Base64Codec.decode(content), Charsets.UTF_8)
            } else {
                ""
            }
        }
    }

    suspend fun putFile(
        cfg: VaultRepoConfig,
        path: String,
        contentString: String,
        commitMessage: String,
        sha: String? = null,
        branchOverride: String? = null
    ): String? = withContext(Dispatchers.IO) {
        val branch = branchOverride ?: cfg.branch
        val url = "https://api.github.com/repos/${cfg.owner}/${cfg.repo}/contents/$path"

        val payloadStr = JSONObject().apply {
            put("message", commitMessage)
            put("content", Base64Codec.encode(contentString.toByteArray(Charsets.UTF_8)))
            put("branch", branch)
            if (!sha.isNullOrEmpty()) put("sha", sha)
        }.toString()

        executeWithTokenFallback(
            primaryToken = cfg.token,
            buildRequest = { token ->
                Request.Builder()
                    .url(url)
                    .addGitHubHeaders(token)
                    .put(payloadStr.toRequestBody(jsonMediaType))
                    .build()
            }
        ) { res, _ ->
            val bodyStr = res.body?.string().orEmpty()
            if (res.code == 409) {
                throw GitHubConflictException("Conflicto de sincronización (409)")
            }
            if (!res.isSuccessful) {
                throw GitHubApiException(res.code, "Error guardando en GitHub (${res.code})")
            }
            val json = JSONObject(bodyStr)
            json.optJSONObject("content")?.optString("sha", "")?.ifEmpty { null }
        }
    }

    suspend fun deleteFile(
        cfg: VaultRepoConfig,
        path: String,
        sha: String,
        commitMessage: String = "Eliminar archivo"
    ) = withContext(Dispatchers.IO) {
        if (sha.isEmpty()) return@withContext
        val url = "https://api.github.com/repos/${cfg.owner}/${cfg.repo}/contents/$path"
        val payloadStr = JSONObject().apply {
            put("message", commitMessage)
            put("sha", sha)
            put("branch", cfg.branch)
        }.toString()

        executeWithTokenFallback(
            primaryToken = cfg.token,
            buildRequest = { token ->
                Request.Builder()
                    .url(url)
                    .addGitHubHeaders(token)
                    .delete(payloadStr.toRequestBody(jsonMediaType))
                    .build()
            }
        ) { res, _ ->
            if (res.code == 404) return@executeWithTokenFallback
            if (!res.isSuccessful) {
                throw GitHubApiException(res.code, "Error eliminando archivo (${res.code})")
            }
        }
    }

    suspend fun getLatestCommit(
        cfg: VaultRepoConfig,
        branch: String = "main"
    ): GitHubCommitInfo = withContext(Dispatchers.IO) {
        val encodedBranch = URLEncoder.encode(branch.ifBlank { "main" }, "UTF-8")
        val url = "https://api.github.com/repos/${cfg.owner}/${cfg.repo}/commits/$encodedBranch?_t=${System.currentTimeMillis()}"

        executeWithTokenFallback(
            primaryToken = cfg.token,
            buildRequest = { token ->
                Request.Builder()
                    .url(url)
                    .addGitHubHeaders(token)
                    .get()
                    .build()
            }
        ) { res, _ ->
            val bodyStr = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw GitHubApiException(res.code, "No se pudo consultar commits en GitHub (${res.code})")
            }
            val json = JSONObject(bodyStr)
            val sha = json.optString("sha", "")
            val commitObj = json.optJSONObject("commit")
            val message = commitObj?.optString("message", "")?.lineSequence()?.firstOrNull().orEmpty()
            val dateIso = commitObj?.optJSONObject("committer")?.optString("date", "")
                ?: commitObj?.optJSONObject("author")?.optString("date", "")
                ?: ""
            GitHubCommitInfo(sha = sha, message = message, dateIso = dateIso)
        }
    }

    suspend fun getRecursiveTree(
        cfg: VaultRepoConfig,
        commitSha: String
    ): List<GitHubTreeEntry> = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/${cfg.owner}/${cfg.repo}/git/trees/$commitSha?recursive=1"

        executeWithTokenFallback(
            primaryToken = cfg.token,
            buildRequest = { token ->
                Request.Builder()
                    .url(url)
                    .addGitHubHeaders(token)
                    .get()
                    .build()
            }
        ) { res, _ ->
            val bodyStr = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw GitHubApiException(res.code, "No se pudo leer el árbol de archivos (${res.code})")
            }
            val json = JSONObject(bodyStr)
            val treeArr = json.optJSONArray("tree") ?: return@executeWithTokenFallback emptyList()
            val entries = ArrayList<GitHubTreeEntry>(treeArr.length())
            for (i in 0 until treeArr.length()) {
                val obj = treeArr.optJSONObject(i) ?: continue
                if (obj.optString("type", "") != "blob") continue
                val path = obj.optString("path", "")
                val sha = obj.optString("sha", "")
                val size = obj.optLong("size", 0L)
                if (path.isNotEmpty() && sha.isNotEmpty()) {
                    entries.add(GitHubTreeEntry(path = path, sha = sha, size = size))
                }
            }
            entries
        }
    }

    suspend fun getBlobBytes(
        cfg: VaultRepoConfig,
        blobSha: String
    ): ByteArray = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/${cfg.owner}/${cfg.repo}/git/blobs/$blobSha"

        executeWithTokenFallback(
            primaryToken = cfg.token,
            buildRequest = { token ->
                Request.Builder()
                    .url(url)
                    .addGitHubHeaders(token)
                    .get()
                    .build()
            }
        ) { res, _ ->
            val bodyStr = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw GitHubApiException(res.code, "No se pudo descargar archivo OTA (${res.code})")
            }
            val json = JSONObject(bodyStr)
            val content = json.optString("content", "")
            Base64Codec.decode(content)
        }
    }
}

data class GitHubCommitInfo(
    val sha: String,
    val message: String,
    val dateIso: String
)

data class GitHubTreeEntry(
    val path: String,
    val sha: String,
    val size: Long
)
