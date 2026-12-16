package com.example.data

import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

/**
 * Silent end-to-end encrypted telemetry reporter writing `vault/telemetry.json`
 * (including `source: "apk"`, `isApk: true`, Android model, OS version, and heartbeats).
 */
class VaultTelemetryClient(
    private val context: Context,
    private val prefsStore: DevicePreferencesStore,
    private val github: GitHubVaultClient
) {
    companion object {
        const val TELEMETRY_PATH = "vault/telemetry.json"
    }

    private val mutex = Mutex()
    private var telemetrySha: String? = null

    private fun buildDeviceMeta(rememberedPin: Boolean): JSONObject {
        val dm = context.resources.displayMetrics
        val config = context.resources.configuration
        val screenLayout = config.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK
        val deviceType = if (screenLayout >= Configuration.SCREENLAYOUT_SIZE_LARGE) "Tablet" else "Celular"
        val orientation = if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            "Horizontal"
        } else {
            "Vertical"
        }

        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val rawModel = Build.MODEL?.trim().orEmpty()
        val fullModel = when {
            rawModel.isEmpty() -> manufacturer.ifEmpty { "Android" }
            manufacturer.isEmpty() -> rawModel
            rawModel.startsWith(manufacturer, ignoreCase = true) -> rawModel
            else -> "$manufacturer $rawModel"
        }

        val dpr = Math.round(dm.density * 10f) / 10.0
        val viewportW = if (dm.density > 0f) (dm.widthPixels / dm.density).toInt() else dm.widthPixels
        val viewportH = if (dm.density > 0f) (dm.heightPixels / dm.density).toInt() else dm.heightPixels

        return JSONObject().apply {
            put("source", "apk")
            put("isApk", true)
            put("deviceType", deviceType)
            put("os", "Android")
            put("osVersion", Build.VERSION.RELEASE ?: "")
            put("browser", "App Android (APK)")
            put("model", fullModel)
            put("appVersion", BuildConfig.VERSION_NAME)
            put("screen", "${dm.widthPixels}x${dm.heightPixels}")
            put("viewport", "${viewportW}x${viewportH}")
            put("orientation", orientation)
            put("dpr", dpr)
            put("language", Locale.getDefault().toLanguageTag())
            put("timezone", TimeZone.getDefault().id)
            put("connection", detectConnectionType())
            put("referrer", "App Android")
            put("rememberedPin", rememberedPin)
        }
    }

    private fun detectConnectionType(): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return ""
            val network = cm.activeNetwork ?: return ""
            val caps = cm.getNetworkCapabilities(network) ?: return ""
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "celular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                else -> ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun reportEvent(
        session: UnlockedSession,
        eventType: String,
        detail: String = ""
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val devId = prefsStore.getOrCreateDeviceId()
                val latestPrefs = prefsStore.getSnapshot()
                val authorName = latestPrefs.authorName.trim()
                val meta = buildDeviceMeta(rememberedPin = latestPrefs.rememberedPin.isNotBlank())

                for (attempt in 0 until 3) {
                    val remoteFile = github.getFile(session.repoConfig, TELEMETRY_PATH)
                    var currentSha = telemetrySha
                    var root = JSONObject().apply {
                        put("v", 1)
                        put("totalVisits", 0)
                        put("devices", JSONObject())
                        put("dailyStats", JSONObject())
                        put("events", JSONArray())
                    }

                    if (remoteFile != null) {
                        currentSha = remoteFile.sha
                        try {
                            val env = EncryptedEnvelope.fromJsonString(remoteFile.text)
                            val decJson = CryptoVault.decryptJsonString(env, session.keyPair)
                            val parsed = JSONObject(decJson)
                            root = JSONObject().apply {
                                put("v", 1)
                                put("totalVisits", parsed.optInt("totalVisits", 0))
                                put("devices", parsed.optJSONObject("devices") ?: JSONObject())
                                put("dailyStats", parsed.optJSONObject("dailyStats") ?: JSONObject())
                                put("events", parsed.optJSONArray("events") ?: JSONArray())
                            }
                        } catch (_: Exception) {
                            // Reset if unreadable
                        }
                    }

                    val nowMs = System.currentTimeMillis()
                    val nowIso = VaultStateUtils.formatIsoUtc(nowMs)
                    val dayKey = VaultStateUtils.getLocalDayKey(nowMs)

                    val devicesObj = root.getJSONObject("devices")
                    val prevDev = devicesObj.optJSONObject(devId)
                    val prevActions = prevDev?.optJSONObject("actions")
                    val nextActions = JSONObject().apply {
                        put("reactions", (prevActions?.optInt("reactions", 0) ?: 0) + if (eventType == "reaction") 1 else 0)
                        put("messages", (prevActions?.optInt("messages", 0) ?: 0) + if (eventType == "message") 1 else 0)
                        put("photos", (prevActions?.optInt("photos", 0) ?: 0) + if (eventType == "photo") 1 else 0)
                    }

                    val effectiveAuthor = authorName.ifEmpty { prevDev?.optString("authorName", "") ?: "" }
                    val updatedDev = JSONObject().apply {
                        put("id", devId)
                        put("meta", meta)
                        put("authorName", effectiveAuthor)
                        put("firstSeenAt", prevDev?.optString("firstSeenAt", "")?.ifEmpty { nowIso } ?: nowIso)
                        put("lastSeenAt", nowIso)
                        put("visitCount", (prevDev?.optInt("visitCount", 0) ?: 0) + if (eventType == "visit") 1 else 0)
                        put("totalActiveMinutes", (prevDev?.optInt("totalActiveMinutes", 0) ?: 0) + if (eventType == "heartbeat") 1 else 0)
                        put("actions", nextActions)
                    }
                    devicesObj.put(devId, updatedDev)

                    if (eventType == "visit") {
                        root.put("totalVisits", root.optInt("totalVisits", 0) + 1)
                    }

                    val dailyStatsObj = root.getJSONObject("dailyStats")
                    val prevDay = dailyStatsObj.optJSONObject(dayKey)
                    val devSet = LinkedHashSet<String>()
                    prevDay?.optJSONArray("uniqueDevices")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val v = arr.optString(i, "")
                            if (v.isNotEmpty()) devSet.add(v)
                        }
                    }
                    devSet.add(devId)
                    val isInteraction = eventType == "reaction" || eventType == "message" || eventType == "photo"
                    val updatedDay = JSONObject().apply {
                        put("visits", (prevDay?.optInt("visits", 0) ?: 0) + if (eventType == "visit") 1 else 0)
                        put("uniqueDevices", JSONArray(devSet.toList()))
                        put("activeMinutes", (prevDay?.optInt("activeMinutes", 0) ?: 0) + if (eventType == "heartbeat") 1 else 0)
                        put("interactions", (prevDay?.optInt("interactions", 0) ?: 0) + if (isInteraction) 1 else 0)
                    }
                    dailyStatsObj.put(dayKey, updatedDay)

                    // Keep last 60 days
                    val allDayKeys = mutableListOf<String>()
                    val dkIter = dailyStatsObj.keys()
                    while (dkIter.hasNext()) allDayKeys.add(dkIter.next())
                    allDayKeys.sort()
                    if (allDayKeys.size > 60) {
                        for (oldKey in allDayKeys.take(allDayKeys.size - 60)) {
                            dailyStatsObj.remove(oldKey)
                        }
                    }

                    if (eventType != "heartbeat") {
                        val oldEvents = root.getJSONArray("events")
                        val newEvents = JSONArray()
                        val modelLabel = meta.optString("model", "Android")
                        newEvents.put(
                            JSONObject().apply {
                                put("id", VaultStateUtils.generateUid("ev"))
                                put("at", nowIso)
                                put("type", eventType)
                                put("detail", detail.take(100))
                                put("deviceId", devId)
                                put("authorName", effectiveAuthor)
                                put("summary", "$modelLabel • Android • App Android (APK)")
                            }
                        )
                        val keepCount = minOf(oldEvents.length(), 149)
                        for (i in 0 until keepCount) {
                            newEvents.put(oldEvents.get(i))
                        }
                        root.put("events", newEvents)
                    }

                    try {
                        val encEnv = CryptoVault.encryptJsonString(root.toString(), session.keyPair)
                        val returnedSha = github.putFile(
                            cfg = session.repoConfig,
                            path = TELEMETRY_PATH,
                            contentString = encEnv.toJsonString(),
                            commitMessage = "Sync stats",
                            sha = currentSha
                        )
                        telemetrySha = returnedSha ?: currentSha
                        break
                    } catch (_: GitHubConflictException) {
                        if (attempt < 2) {
                            delay(250L + Random.nextLong(350L))
                            continue
                        }
                        break
                    }
                }
            } catch (_: Exception) {
                // Silent telemetry: never interrupts user UX
            }
        }
    }
}
