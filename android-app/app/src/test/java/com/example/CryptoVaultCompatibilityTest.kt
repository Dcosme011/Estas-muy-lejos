package com.example

import com.example.data.Base64Codec
import com.example.data.CryptoVault
import com.example.data.EncryptedEnvelope
import com.example.data.ItemReply
import com.example.data.MessageItem
import com.example.data.PhotoItem
import com.example.data.ReactionItem
import com.example.data.SharedVaultState
import com.example.data.VaultStateUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CryptoVaultCompatibilityTest {

    @Test
    fun base64RoundTripHandlesBinaryAndUtf8() {
        val raw = ByteArray(256) { it.toByte() }
        val encoded = Base64Codec.encode(raw)
        val decoded = Base64Codec.decode(encoded)
        assertTrue(raw.contentEquals(decoded))
    }

    @Test
    fun encryptDecryptRoundTripPreservesSpanishAndEmojis() {
        val keys = CryptoVault.deriveKeys("123456")
        val state = SharedVaultState(
            title = "Estás muy lejos :(",
            whisper = "Contando cada día",
            startDate = "2026-12-11",
            profiles = listOf("Daniel", "Preciosa"),
            reactions = listOf(
                ReactionItem(
                    id = "r_1",
                    emoji = "🌹",
                    note = "Te extraño mucho",
                    author = "Daniel",
                    createdAt = "2026-12-11T18:22:53.000Z"
                )
            ),
            messages = listOf(
                MessageItem(
                    id = "m_1",
                    text = "Pensando en ti todo el día 💌",
                    mood = "💌 Carta",
                    author = "Preciosa",
                    hearts = 2,
                    createdAt = "2026-12-11T19:00:00.000Z",
                    reactions = mapOf("❤️" to listOf("Daniel"), "🌹" to listOf("Preciosa", "Daniel")),
                    replies = listOf(
                        ItemReply("rep_1", "Daniel", "Yo también te pienso mucho", "2026-12-11T19:10:00.000Z")
                    ),
                    lastInteractionAt = "2026-12-11T19:10:00.000Z"
                )
            )
        )

        val envelope = CryptoVault.encryptJsonString(state.toJsonString(), keys)
        val parsedEnvelope = EncryptedEnvelope.fromJsonString(envelope.toJsonString())
        val decryptedJson = CryptoVault.decryptJsonString(parsedEnvelope, keys)
        val restored = SharedVaultState.fromJsonString(decryptedJson)

        assertEquals(state.title, restored.title)
        assertEquals(state.profiles, restored.profiles)
        assertEquals(state.reactions.first().emoji, restored.reactions.first().emoji)
        assertEquals(state.reactions.first().note, restored.reactions.first().note)
        assertEquals(state.messages.first().text, restored.messages.first().text)
        assertEquals(listOf("Daniel"), restored.messages.first().reactions["❤️"])
        assertEquals(2, restored.messages.first().reactions["🌹"]?.size)
        assertEquals(1, restored.messages.first().replies.size)
        assertEquals("Yo también te pienso mucho", restored.messages.first().replies.first().text)
        assertEquals("2026-12-11T19:10:00.000Z", restored.messages.first().lastInteractionAt)
    }

    @Test(expected = SecurityException::class)
    fun wrongPinFailsMacVerification() {
        val correctKeys = CryptoVault.deriveKeys("2026")
        val wrongKeys = CryptoVault.deriveKeys("9999")
        val envelope = CryptoVault.encryptJsonString("""{"hello":"world"}""", correctKeys)
        CryptoVault.decryptJsonString(envelope, wrongKeys)
    }

    @Test
    fun mergeStatesRespectsTombstonesAndDedupesProfilesCaseInsensitively() {
        val local = SharedVaultState(
            profiles = listOf("Ana", "Luis"),
            reactions = listOf(
                ReactionItem("r1", "🌹", "Hola", "Ana", "2026-12-11T10:00:00.000Z"),
                ReactionItem("r2", "🫂", "Abrazo", "Luis", "2026-12-11T12:00:00.000Z")
            ),
            deletedIds = listOf("r1")
        )
        val remote = SharedVaultState(
            profiles = listOf("ana", "Carlos"),
            deletedProfiles = listOf("carlos"),
            reactions = listOf(
                ReactionItem("r1", "🌹", "Hola", "Ana", "2026-12-11T10:00:00.000Z"),
                ReactionItem("r3", "💋", "Besito", "Ana", "2026-12-11T13:00:00.000Z")
            )
        )

        val merged = VaultStateUtils.mergeStates(local, remote)
        assertEquals(listOf("ana", "Luis"), merged.profiles)
        assertEquals(listOf("r3", "r2"), merged.reactions.map { it.id })
        assertFalse(merged.reactions.any { it.id == "r1" })
    }

    @Test
    fun toggleAndMergeItemReactionsAndRepliesWithTombstones() {
        val (addedMap, added) = VaultStateUtils.toggleReactionInMap(emptyMap(), "❤️", "Ana")
        assertTrue(added)
        assertEquals(listOf("Ana"), addedMap["❤️"])

        val (removedMap, addedAgain) = VaultStateUtils.toggleReactionInMap(addedMap, "❤️", "ana")
        assertFalse(addedAgain)
        assertTrue(removedMap.isEmpty())

        val local = SharedVaultState(
            photos = listOf(
                PhotoItem(
                    id = "p_1",
                    filePath = "vault/photos/p_1.json",
                    caption = "Atardecer",
                    author = "Ana",
                    createdAt = "2026-12-11T10:00:00.000Z",
                    reactions = mapOf("😍" to listOf("Ana")),
                    replies = listOf(
                        ItemReply("rep_a", "Ana", "Qué bonito", "2026-12-11T11:00:00.000Z"),
                        ItemReply("rep_deleted", "Ana", "Borrar esto", "2026-12-11T11:05:00.000Z")
                    ),
                    lastInteractionAt = "2026-12-11T11:05:00.000Z"
                )
            ),
            deletedIds = listOf("rep_deleted")
        )
        val remote = SharedVaultState(
            photos = listOf(
                PhotoItem(
                    id = "p_1",
                    filePath = "vault/photos/p_1.json",
                    caption = "Atardecer",
                    author = "Ana",
                    createdAt = "2026-12-11T10:00:00.000Z",
                    reactions = mapOf("😍" to listOf("Ana", "Luis"), "🔥" to listOf("Luis")),
                    replies = listOf(
                        ItemReply("rep_deleted", "Ana", "Borrar esto", "2026-12-11T11:05:00.000Z"),
                        ItemReply("rep_b", "Luis", "Me encanta", "2026-12-12T09:00:00.000Z")
                    ),
                    lastInteractionAt = "2026-12-12T09:00:00.000Z"
                )
            )
        )

        val merged = VaultStateUtils.mergeStates(local, remote)
        val mergedPhoto = merged.photos.single()
        assertEquals(listOf("rep_a", "rep_b"), mergedPhoto.replies.map { it.id })
        assertEquals(listOf("Ana", "Luis"), mergedPhoto.reactions["😍"])
        assertEquals(listOf("Luis"), mergedPhoto.reactions["🔥"])

        val baseNow = VaultStateUtils.parseIsoMillis("2026-12-12T10:00:00.000Z")
        assertEquals(0, VaultStateUtils.computeNeglectLevel(merged, baseNow))
    }

    @Test
    fun neglectLevelProgressesFromDay2ToLevel4AndResetsOnActivity() {
        val dayMs = 86_400_000L
        val baseNow = VaultStateUtils.parseIsoMillis("2026-12-20T12:00:00.000Z")

        fun stateInactiveForDays(days: Long) = SharedVaultState(
            startDate = "2026-12-11",
            lastActivityAt = VaultStateUtils.formatIsoUtc(baseNow - days * dayMs)
        )

        assertEquals(0, VaultStateUtils.computeNeglectLevel(stateInactiveForDays(0), baseNow))
        assertEquals(0, VaultStateUtils.computeNeglectLevel(stateInactiveForDays(1), baseNow))
        assertEquals(1, VaultStateUtils.computeNeglectLevel(stateInactiveForDays(2), baseNow))
        assertEquals(2, VaultStateUtils.computeNeglectLevel(stateInactiveForDays(3), baseNow))
        assertEquals(3, VaultStateUtils.computeNeglectLevel(stateInactiveForDays(4), baseNow))
        assertEquals(4, VaultStateUtils.computeNeglectLevel(stateInactiveForDays(5), baseNow))
        assertEquals(4, VaultStateUtils.computeNeglectLevel(stateInactiveForDays(12), baseNow))

        // New reaction immediately restores neglect level to 0
        val revived = stateInactiveForDays(6).copy(
            reactions = listOf(
                ReactionItem("r_new", "🌹", "Volví", "Ana", VaultStateUtils.formatIsoUtc(baseNow))
            )
        )
        assertEquals(0, VaultStateUtils.computeNeglectLevel(revived, baseNow))

        // Serialization preserves lastActivityAt
        val roundTrip = SharedVaultState.fromJsonString(stateInactiveForDays(4).toJsonString())
        assertEquals(3, VaultStateUtils.computeNeglectLevel(roundTrip, baseNow))
    }
}
