package com.example.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.random.Random

data class VaultRepoConfig(
    val owner: String,
    val repo: String,
    val branch: String,
    val token: String
) {
    fun toJsonString(): String {
        val obj = JSONObject()
        obj.put("owner", owner)
        obj.put("repo", repo)
        obj.put("branch", branch)
        obj.put("token", token)
        return obj.toString()
    }

    companion object {
        fun fromJsonString(json: String): VaultRepoConfig {
            val obj = JSONObject(json)
            val owner = obj.optString("owner", "").trim()
            val repo = obj.optString("repo", "").trim()
            val branch = obj.optString("branch", "main").trim()
            val token = obj.optString("token", "").trim()
            if (owner.isEmpty() || repo.isEmpty() || token.isEmpty()) {
                throw IllegalArgumentException("Configuración de bóveda incompleta.")
            }
            return VaultRepoConfig(owner = owner, repo = repo, branch = branch, token = token)
        }
    }
}

data class ItemReply(
    val id: String,
    val author: String,
    val text: String,
    val createdAt: String
)

data class ReactionItem(
    val id: String,
    val emoji: String,
    val note: String = "",
    val author: String,
    val createdAt: String,
    val hearts: Int = 0
)

data class MessageItem(
    val id: String,
    val text: String,
    val mood: String = "💌 Carta",
    val author: String,
    val hearts: Int = 0,
    val createdAt: String,
    val reactions: Map<String, List<String>> = emptyMap(),
    val replies: List<ItemReply> = emptyList(),
    val lastInteractionAt: String = ""
)

data class PhotoItem(
    val id: String,
    val filePath: String,
    val caption: String = "",
    val author: String,
    val hearts: Int = 0,
    val createdAt: String,
    val reactions: Map<String, List<String>> = emptyMap(),
    val replies: List<ItemReply> = emptyList(),
    val lastInteractionAt: String = ""
)

data class SharedVaultState(
    val title: String = DEFAULT_TITLE,
    val whisper: String = DEFAULT_WHISPER,
    val startDate: String = DEFAULT_START_DATE,
    val lastActivityAt: String = "",
    val reopenedAt: String = "",
    val controlsJson: String = "",
    val profiles: List<String> = emptyList(),
    val deletedProfiles: List<String> = emptyList(),
    val reactions: List<ReactionItem> = emptyList(),
    val messages: List<MessageItem> = emptyList(),
    val photos: List<PhotoItem> = emptyList(),
    val deletedIds: List<String> = emptyList()
) {
    fun toJsonString(): String {
        val obj = JSONObject()
        obj.put("title", title)
        obj.put("whisper", whisper)
        obj.put("startDate", startDate)
        obj.put("lastActivityAt", lastActivityAt)
        if (reopenedAt.isNotBlank()) obj.put("reopenedAt", reopenedAt)
        if (controlsJson.isNotBlank()) {
            try {
                obj.put("controls", JSONObject(controlsJson))
            } catch (_: Exception) {
            }
        }
        obj.put("profiles", JSONArray(profiles))
        obj.put("deletedProfiles", JSONArray(deletedProfiles))

        val rArr = JSONArray()
        for (r in reactions) {
            val ro = JSONObject()
            ro.put("id", r.id)
            ro.put("emoji", r.emoji)
            ro.put("note", r.note)
            ro.put("author", r.author)
            ro.put("createdAt", r.createdAt)
            if (r.hearts > 0) ro.put("hearts", r.hearts)
            rArr.put(ro)
        }
        obj.put("reactions", rArr)

        val mArr = JSONArray()
        for (m in messages) {
            val mo = JSONObject()
            mo.put("id", m.id)
            mo.put("text", m.text)
            mo.put("mood", m.mood)
            mo.put("author", m.author)
            mo.put("hearts", m.hearts)
            mo.put("createdAt", m.createdAt)
            val normRx = VaultStateUtils.normalizeReactionsMap(m.reactions)
            if (normRx.isNotEmpty()) mo.put("reactions", reactionsMapToJson(normRx))
            if (m.replies.isNotEmpty()) mo.put("replies", repliesListToJson(m.replies))
            if (m.lastInteractionAt.isNotBlank()) mo.put("lastInteractionAt", m.lastInteractionAt)
            mArr.put(mo)
        }
        obj.put("messages", mArr)

        val pArr = JSONArray()
        for (p in photos) {
            val po = JSONObject()
            po.put("id", p.id)
            po.put("filePath", p.filePath)
            po.put("caption", p.caption)
            po.put("author", p.author)
            po.put("hearts", p.hearts)
            po.put("createdAt", p.createdAt)
            val normRx = VaultStateUtils.normalizeReactionsMap(p.reactions)
            if (normRx.isNotEmpty()) po.put("reactions", reactionsMapToJson(normRx))
            if (p.replies.isNotEmpty()) po.put("replies", repliesListToJson(p.replies))
            if (p.lastInteractionAt.isNotBlank()) po.put("lastInteractionAt", p.lastInteractionAt)
            pArr.put(po)
        }
        obj.put("photos", pArr)
        obj.put("deletedIds", JSONArray(deletedIds))
        return obj.toString()
    }

    companion object {
        const val DEFAULT_TITLE = "Estás muy lejos"
        const val DEFAULT_WHISPER = "Contando cada día"
        const val DEFAULT_START_DATE = "2026-12-11"

        private fun reactionsMapToJson(map: Map<String, List<String>>): JSONObject {
            val obj = JSONObject()
            for ((emoji, authors) in map) {
                if (emoji.isNotBlank() && authors.isNotEmpty()) {
                    obj.put(emoji, JSONArray(authors))
                }
            }
            return obj
        }

        private fun repliesListToJson(replies: List<ItemReply>): JSONArray {
            val arr = JSONArray()
            for (rep in replies) {
                val ro = JSONObject()
                ro.put("id", rep.id)
                ro.put("author", rep.author)
                ro.put("text", rep.text)
                ro.put("createdAt", rep.createdAt)
                arr.put(ro)
            }
            return arr
        }

        private fun parseReactionsMap(obj: JSONObject?): Map<String, List<String>> {
            if (obj == null) return emptyMap()
            val raw = LinkedHashMap<String, List<String>>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val emoji = keys.next()
                val arr = obj.optJSONArray(emoji) ?: continue
                raw[emoji] = arr.toStringList()
            }
            return VaultStateUtils.normalizeReactionsMap(raw)
        }

        private fun parseRepliesList(arr: JSONArray?): List<ItemReply> {
            if (arr == null) return emptyList()
            val list = ArrayList<ItemReply>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optString("id", "")
                if (id.isEmpty()) continue
                list.add(
                    ItemReply(
                        id = id,
                        author = item.optString("author", ""),
                        text = item.optString("text", ""),
                        createdAt = item.optString("createdAt", "")
                    )
                )
            }
            return list
        }

        fun fromJsonString(json: String): SharedVaultState {
            val obj = JSONObject(json)
            val profiles = obj.optJSONArray("profiles").toStringList()
            val deletedProfiles = obj.optJSONArray("deletedProfiles").toStringList()
            val deletedIds = obj.optJSONArray("deletedIds").toStringList()

            val reactions = mutableListOf<ReactionItem>()
            obj.optJSONArray("reactions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val id = item.optString("id", "")
                    if (id.isEmpty()) continue
                    reactions.add(
                        ReactionItem(
                            id = id,
                            emoji = item.optString("emoji", "🌹"),
                            note = item.optString("note", ""),
                            author = item.optString("author", ""),
                            createdAt = item.optString("createdAt", ""),
                            hearts = item.optInt("hearts", 0)
                        )
                    )
                }
            }

            val messages = mutableListOf<MessageItem>()
            obj.optJSONArray("messages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val id = item.optString("id", "")
                    if (id.isEmpty()) continue
                    messages.add(
                        MessageItem(
                            id = id,
                            text = item.optString("text", ""),
                            mood = item.optString("mood", ""),
                            author = item.optString("author", ""),
                            hearts = item.optInt("hearts", 0),
                            createdAt = item.optString("createdAt", ""),
                            reactions = parseReactionsMap(item.optJSONObject("reactions")),
                            replies = parseRepliesList(item.optJSONArray("replies")),
                            lastInteractionAt = item.optString("lastInteractionAt", "")
                        )
                    )
                }
            }

            val photos = mutableListOf<PhotoItem>()
            obj.optJSONArray("photos")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val id = item.optString("id", "")
                    if (id.isEmpty()) continue
                    photos.add(
                        PhotoItem(
                            id = id,
                            filePath = item.optString("filePath", ""),
                            caption = item.optString("caption", ""),
                            author = item.optString("author", ""),
                            hearts = item.optInt("hearts", 0),
                            createdAt = item.optString("createdAt", ""),
                            reactions = parseReactionsMap(item.optJSONObject("reactions")),
                            replies = parseRepliesList(item.optJSONArray("replies")),
                            lastInteractionAt = item.optString("lastInteractionAt", "")
                        )
                    )
                }
            }

            return SharedVaultState(
                title = obj.optString("title", DEFAULT_TITLE).ifBlank { DEFAULT_TITLE },
                whisper = if (obj.has("whisper")) obj.optString("whisper", DEFAULT_WHISPER) else DEFAULT_WHISPER,
                startDate = obj.optString("startDate", DEFAULT_START_DATE).ifBlank { DEFAULT_START_DATE },
                lastActivityAt = obj.optString("lastActivityAt", ""),
                reopenedAt = obj.optString("reopenedAt", ""),
                controlsJson = obj.optJSONObject("controls")?.toString() ?: "",
                profiles = profiles,
                deletedProfiles = deletedProfiles,
                reactions = reactions,
                messages = messages,
                photos = photos,
                deletedIds = deletedIds
            )
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            val list = ArrayList<String>(length())
            for (i in 0 until length()) {
                val value = optString(i, "").trim()
                if (value.isNotEmpty()) list.add(value)
            }
            return list
        }
    }
}

object VaultStateUtils {

    private val colombiaLocale = Locale("es", "CO")

    fun generateUid(prefix: String): String {
        val ts = System.currentTimeMillis().toString(36)
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val rand = buildString(5) {
            repeat(5) { append(chars[Random.nextInt(chars.length)]) }
        }
        return "${prefix}_${ts}_${rand}"
    }

    fun nowIsoUtc(): String = formatIsoUtc(System.currentTimeMillis())

    fun formatIsoUtc(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(epochMs))
    }

    fun getLocalDayKey(epochMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMs }
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
    }

    fun parseLocalDateMidnight(yyyyMmDd: String?): Long {
        val parts = (yyyyMmDd ?: SharedVaultState.DEFAULT_START_DATE)
            .split("-")
            .mapNotNull { it.toIntOrNull() }
        if (parts.size != 3) return 0L
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, parts[0])
            set(Calendar.MONTH, (parts[1] - 1).coerceIn(0, 11))
            set(Calendar.DAY_OF_MONTH, parts[2].coerceIn(1, 31))
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun normalizeReactionsMap(raw: Map<String, List<String>>): Map<String, List<String>> {
        if (raw.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, List<String>>()
        for ((rawEmoji, authors) in raw) {
            val em = rawEmoji.trim().take(8)
            if (em.isEmpty()) continue
            val cleanAuthors = mutableListOf<String>()
            val seen = HashSet<String>()
            for (a in authors) {
                val clean = a.trim()
                val low = clean.lowercase(Locale.ROOT)
                if (clean.isNotEmpty() && seen.add(low)) {
                    cleanAuthors.add(clean)
                }
            }
            if (cleanAuthors.isNotEmpty()) out[em] = cleanAuthors
        }
        return out
    }

    fun toggleReactionInMap(
        current: Map<String, List<String>>,
        emoji: String,
        author: String
    ): Pair<Map<String, List<String>>, Boolean> {
        val cleanEmoji = emoji.trim().take(8)
        if (cleanEmoji.isEmpty()) return current to false
        val normalized = LinkedHashMap(normalizeReactionsMap(current))
        val curAuthors = normalized[cleanEmoji].orEmpty()
        val authorLow = author.trim().lowercase(Locale.ROOT)
        val exists = curAuthors.any { it.lowercase(Locale.ROOT) == authorLow }
        val added: Boolean
        if (exists) {
            val filtered = curAuthors.filterNot { it.lowercase(Locale.ROOT) == authorLow }
            if (filtered.isNotEmpty()) normalized[cleanEmoji] = filtered else normalized.remove(cleanEmoji)
            added = false
        } else {
            normalized[cleanEmoji] = curAuthors + author.trim()
            added = true
        }
        return normalized to added
    }

    fun latestActivityTimestamp(state: SharedVaultState): Long {
        var latest = parseIsoMillis(state.lastActivityAt)
        for (r in state.reactions) {
            val ts = parseIsoMillis(r.createdAt)
            if (ts > latest) latest = ts
        }
        for (m in state.messages) {
            val ts = parseIsoMillis(m.createdAt)
            if (ts > latest) latest = ts
            val inter = parseIsoMillis(m.lastInteractionAt)
            if (inter > latest) latest = inter
            for (rep in m.replies) {
                val repTs = parseIsoMillis(rep.createdAt)
                if (repTs > latest) latest = repTs
            }
        }
        for (p in state.photos) {
            val ts = parseIsoMillis(p.createdAt)
            if (ts > latest) latest = ts
            val inter = parseIsoMillis(p.lastInteractionAt)
            if (inter > latest) latest = inter
            for (rep in p.replies) {
                val repTs = parseIsoMillis(rep.createdAt)
                if (repTs > latest) latest = repTs
            }
        }
        return latest
    }

    fun computeInactivityDays(
        state: SharedVaultState,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val byAuthor = LinkedHashMap<String, Long>()
        fun touch(author: String?, ms: Long) {
            val key = author?.trim()?.lowercase(Locale.ROOT).orEmpty()
            if (key.isEmpty() || ms <= 0L) return
            val prev = byAuthor[key] ?: 0L
            if (ms > prev) byAuthor[key] = ms
        }
        for (r in state.reactions) {
            touch(r.author, parseIsoMillis(r.createdAt))
        }
        for (m in state.messages) {
            val createdMs = parseIsoMillis(m.createdAt)
            val interMs = parseIsoMillis(m.lastInteractionAt).takeIf { it > 0L } ?: createdMs
            touch(m.author, createdMs)
            for (rep in m.replies) {
                touch(rep.author, parseIsoMillis(rep.createdAt))
            }
            for ((_, authors) in m.reactions) {
                for (a in authors) touch(a, interMs)
            }
        }
        for (p in state.photos) {
            val createdMs = parseIsoMillis(p.createdAt)
            val interMs = parseIsoMillis(p.lastInteractionAt).takeIf { it > 0L } ?: createdMs
            touch(p.author, createdMs)
            for (rep in p.replies) {
                touch(rep.author, parseIsoMillis(rep.createdAt))
            }
            for ((_, authors) in p.reactions) {
                for (a in authors) touch(a, interMs)
            }
        }
        val sortedTs = byAuthor.values.sortedDescending()
        val baseAnchor = if (sortedTs.size >= 2) sortedTs[1] else parseLocalDateMidnight(state.startDate)
        val anchor = max(baseAnchor, parseIsoMillis(state.reopenedAt))
        if (anchor <= 0L) return 0
        val diffMs = max(0L, nowMs - anchor)
        return (diffMs / 86_400_000L).toInt()
    }

    fun computeNeglectLevel(
        state: SharedVaultState,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val inactiveDays = computeInactivityDays(state, nowMs)
        return if (inactiveDays >= 2) (inactiveDays - 1).coerceAtMost(4) else 0
    }

    fun parseIsoMillis(isoStr: String?): Long {
        if (isoStr.isNullOrBlank()) return 0L
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSX",
            "yyyy-MM-dd'T'HH:mm:ssX"
        )
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val parsed = sdf.parse(isoStr)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return 0L
    }

    fun computeDayNumber(startDateStr: String?): Int {
        val parts = (startDateStr ?: SharedVaultState.DEFAULT_START_DATE)
            .split("-")
            .mapNotNull { it.toIntOrNull() }
        val year = parts.getOrElse(0) { 2026 }
        val month = parts.getOrElse(1) { 12 }
        val day = parts.getOrElse(2) { 11 }

        val startCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
            set(Calendar.DAY_OF_MONTH, day.coerceIn(1, 31))
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffDays = ((todayCal.timeInMillis - startCal.timeInMillis).toDouble() / 86_400_000.0).roundToLong()
        return max(1L, diffDays + 1L).toInt()
    }

    fun formatFullDateSpanish(yyyyMmDd: String?): String {
        val raw = yyyyMmDd ?: SharedVaultState.DEFAULT_START_DATE
        val parts = raw.split("-").mapNotNull { it.toIntOrNull() }
        if (parts.size != 3) return raw
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, parts[0])
            set(Calendar.MONTH, (parts[1] - 1).coerceIn(0, 11))
            set(Calendar.DAY_OF_MONTH, parts[2].coerceIn(1, 31))
        }
        val sdf = SimpleDateFormat("d 'de' MMMM 'de' yyyy", colombiaLocale)
        return sdf.format(cal.time)
    }

    fun formatRelativeOrDate(isoStr: String?): String {
        val ms = parseIsoMillis(isoStr)
        if (ms <= 0L) return ""
        val diffSec = max(0L, (System.currentTimeMillis() - ms) / 1000L)
        return when {
            diffSec < 45 -> "hace unos segundos"
            diffSec < 3600 -> "hace ${diffSec / 60} min"
            diffSec < 86400 -> "hace ${diffSec / 3600} h"
            else -> {
                val sdf = SimpleDateFormat("d MMM, HH:mm", colombiaLocale)
                sdf.format(Date(ms))
            }
        }
    }

    fun formatLiveClock(): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
        return sdf.format(Date())
    }

    private fun mergeReplies(
        prevReplies: List<ItemReply>,
        nextReplies: List<ItemReply>,
        deletedSet: Set<String>
    ): List<ItemReply> {
        val repMap = LinkedHashMap<String, ItemReply>()
        for (rep in prevReplies + nextReplies) {
            if (rep.id.isEmpty() || deletedSet.contains(rep.id)) continue
            repMap[rep.id] = rep
        }
        return repMap.values.sortedBy { parseIsoMillis(it.createdAt) }
    }

    /**
     * Exact conflict-free merge algorithm matching updated app.js `mergeStates(localSt, remoteSt)`,
     * preserving item-level emoji reactions, threaded replies, and lastInteractionAt.
     */
    fun mergeStates(local: SharedVaultState, remote: SharedVaultState): SharedVaultState {
        val deletedSet = LinkedHashSet<String>().apply {
            addAll(local.deletedIds)
            addAll(remote.deletedIds)
        }
        val deletedProfSet = LinkedHashSet<String>().apply {
            addAll(local.deletedProfiles.map { it.lowercase(Locale.ROOT) })
            addAll(remote.deletedProfiles.map { it.lowercase(Locale.ROOT) })
        }

        val profMap = LinkedHashMap<String, String>()
        for (pName in remote.profiles + local.profiles) {
            val clean = pName.trim()
            if (clean.isEmpty()) continue
            val key = clean.lowercase(Locale.ROOT)
            if (deletedProfSet.contains(key)) continue
            if (!profMap.containsKey(key)) profMap[key] = clean
        }

        val reactionsMap = LinkedHashMap<String, ReactionItem>()
        for (item in local.reactions + remote.reactions) {
            if (item.id.isEmpty() || deletedSet.contains(item.id)) continue
            val prev = reactionsMap[item.id]
            reactionsMap[item.id] = if (prev == null) {
                item
            } else {
                item.copy(hearts = max(prev.hearts, item.hearts))
            }
        }
        val mergedReactions = reactionsMap.values
            .sortedByDescending { parseIsoMillis(it.createdAt) }
            .take(60)

        val messagesMap = LinkedHashMap<String, MessageItem>()
        for (item in local.messages + remote.messages) {
            if (item.id.isEmpty() || deletedSet.contains(item.id)) continue
            val prev = messagesMap[item.id]
            messagesMap[item.id] = if (prev == null) {
                item.copy(
                    reactions = normalizeReactionsMap(item.reactions),
                    replies = mergeReplies(emptyList(), item.replies, deletedSet)
                )
            } else {
                val mergedReplies = mergeReplies(prev.replies, item.replies, deletedSet)
                val prevInter = parseIsoMillis(prev.lastInteractionAt)
                val itemInter = parseIsoMillis(item.lastInteractionAt)
                val maxInter = max(prevInter, itemInter)
                val mergedRx = normalizeReactionsMap(item.reactions)
                item.copy(
                    hearts = max(prev.hearts, item.hearts),
                    reactions = mergedRx,
                    replies = mergedReplies,
                    lastInteractionAt = if (maxInter > 0L) formatIsoUtc(maxInter) else ""
                )
            }
        }
        val mergedMessages = messagesMap.values
            .sortedByDescending { parseIsoMillis(it.createdAt) }

        val photosMap = LinkedHashMap<String, PhotoItem>()
        for (item in local.photos + remote.photos) {
            if (item.id.isEmpty() || deletedSet.contains(item.id)) continue
            val prev = photosMap[item.id]
            photosMap[item.id] = if (prev == null) {
                item.copy(
                    reactions = normalizeReactionsMap(item.reactions),
                    replies = mergeReplies(emptyList(), item.replies, deletedSet)
                )
            } else {
                val mergedReplies = mergeReplies(prev.replies, item.replies, deletedSet)
                val prevInter = parseIsoMillis(prev.lastInteractionAt)
                val itemInter = parseIsoMillis(item.lastInteractionAt)
                val maxInter = max(prevInter, itemInter)
                val mergedRx = normalizeReactionsMap(item.reactions)
                item.copy(
                    hearts = max(prev.hearts, item.hearts),
                    reactions = mergedRx,
                    replies = mergedReplies,
                    lastInteractionAt = if (maxInter > 0L) formatIsoUtc(maxInter) else ""
                )
            }
        }
        val mergedPhotos = photosMap.values
            .sortedByDescending { parseIsoMillis(it.createdAt) }

        val startDate = remote.startDate.ifBlank { local.startDate.ifBlank { SharedVaultState.DEFAULT_START_DATE } }
        val activityTs = max(
            latestActivityTimestamp(local),
            latestActivityTimestamp(remote)
        ).takeIf { it > 0L } ?: parseLocalDateMidnight(startDate)

        val reopenedTs = max(
            parseIsoMillis(local.reopenedAt),
            parseIsoMillis(remote.reopenedAt)
        )

        val localCtrlMs = try {
            if (local.controlsJson.isNotBlank()) parseIsoMillis(JSONObject(local.controlsJson).optString("updatedAt", "")) else 0L
        } catch (_: Exception) { 0L }
        val remoteCtrlMs = try {
            if (remote.controlsJson.isNotBlank()) parseIsoMillis(JSONObject(remote.controlsJson).optString("updatedAt", "")) else 0L
        } catch (_: Exception) { 0L }
        val mergedControlsJson = when {
            remote.controlsJson.isBlank() -> local.controlsJson
            local.controlsJson.isBlank() -> remote.controlsJson
            remoteCtrlMs >= localCtrlMs -> remote.controlsJson
            else -> local.controlsJson
        }

        return SharedVaultState(
            title = remote.title.ifBlank { local.title.ifBlank { SharedVaultState.DEFAULT_TITLE } },
            whisper = remote.whisper.ifEmpty { local.whisper },
            startDate = startDate,
            lastActivityAt = if (activityTs > 0L) formatIsoUtc(activityTs) else "",
            reopenedAt = if (reopenedTs > 0L) formatIsoUtc(reopenedTs) else "",
            controlsJson = mergedControlsJson,
            profiles = profMap.values.toList(),
            deletedProfiles = deletedProfSet.toList().takeLast(100),
            reactions = mergedReactions,
            messages = mergedMessages,
            photos = mergedPhotos,
            deletedIds = deletedSet.toList().takeLast(250)
        )
    }
}
