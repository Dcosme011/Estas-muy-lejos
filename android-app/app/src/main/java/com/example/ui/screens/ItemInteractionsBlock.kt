package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ItemReply
import com.example.data.VaultStateUtils
import com.example.ui.theme.LocalRomanticPalette
import com.example.ui.theme.RoseError

private val ITEM_QUICK_EMOJIS = listOf("❤️", "😂", "😍", "🥺", "🔥", "🌹")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemInteractionsAndRepliesBlock(
    kind: String,
    itemId: String,
    reactions: Map<String, List<String>>,
    replies: List<ItemReply>,
    currentAuthor: String,
    onToggleReaction: (emoji: String) -> Unit,
    onAddReply: (text: String) -> Unit,
    onDeleteReply: (replyId: String) -> Unit
) {
    val palette = LocalRomanticPalette.current
    var showEmojiPicker by rememberSaveable(itemId) { mutableStateOf(false) }
    var showReplyComposer by rememberSaveable(itemId) { mutableStateOf(false) }
    var customEmoji by rememberSaveable(itemId) { mutableStateOf("") }
    var replyDraft by rememberSaveable(itemId) { mutableStateOf("") }
    var pendingDeleteReplyId by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(color = palette.borderSoft.copy(alpha = 0.7f))

        // Reaction pills + add emoji button + reply toggle button
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            reactions.entries
                .filter { it.value.isNotEmpty() }
                .forEach { (emoji, authors) ->
                    val reactedByMe = currentAuthor.isNotBlank() &&
                        authors.any { it.equals(currentAuthor.trim(), ignoreCase = true) }
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onToggleReaction(emoji) }
                            .testTag("item_reaction_${itemId}_$emoji"),
                        shape = RoundedCornerShape(999.dp),
                        color = if (reactedByMe) palette.roseLight else palette.surfaceSoft,
                        border = BorderStroke(
                            1.dp,
                            if (reactedByMe) palette.rosePrimary else palette.borderSoft
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(text = emoji, fontSize = 14.sp)
                            Text(
                                text = authors.size.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (reactedByMe) palette.roseDeep else palette.textSecondary
                            )
                        }
                    }
                }

            // Toggle inline emoji picker
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { showEmojiPicker = !showEmojiPicker }
                    .testTag("toggle_emoji_picker_${kind}_$itemId"),
                shape = RoundedCornerShape(999.dp),
                color = if (showEmojiPicker) palette.roseLight else palette.surfaceSoft,
                border = BorderStroke(
                    1.dp,
                    if (showEmojiPicker) palette.rosePrimary else palette.borderSoft
                )
            ) {
                Text(
                    text = "😊+",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (showEmojiPicker) palette.roseDeep else palette.textSecondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            // Toggle reply box
            val replyLabel = if (replies.isEmpty()) "💬 Responder" else "💬 ${replies.size}"
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { showReplyComposer = !showReplyComposer }
                    .testTag("toggle_reply_${kind}_$itemId"),
                shape = RoundedCornerShape(999.dp),
                color = if (showReplyComposer) palette.roseLight else palette.surfaceSoft,
                border = BorderStroke(
                    1.dp,
                    if (showReplyComposer) palette.rosePrimary else palette.borderSoft
                )
            ) {
                Text(
                    text = replyLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (showReplyComposer) palette.roseDeep else palette.textSecondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // Inline emoji picker popover
        AnimatedVisibility(
            visible = showEmojiPicker,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.surfaceSoft,
                border = BorderStroke(1.dp, palette.borderRose)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ITEM_QUICK_EMOJIS.forEach { emoji ->
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        onToggleReaction(emoji)
                                        showEmojiPicker = false
                                    }
                                    .testTag("quick_emoji_${itemId}_$emoji"),
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surfaceSolid,
                                border = BorderStroke(1.dp, palette.borderSoft)
                            ) {
                                Text(
                                    text = emoji,
                                    fontSize = 19.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customEmoji,
                            onValueChange = { if (it.length <= 8) customEmoji = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("custom_item_emoji_${itemId}"),
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = "Otro emoji...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textMuted
                                )
                            },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                textAlign = TextAlign.Start,
                                color = palette.textMain
                            ),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.rosePrimary,
                                unfocusedBorderColor = palette.borderSoft,
                                focusedContainerColor = palette.surfaceSolid,
                                unfocusedContainerColor = palette.surfaceSolid,
                                focusedTextColor = palette.textMain,
                                unfocusedTextColor = palette.textMain
                            )
                        )
                        RosePillButton(
                            text = "✓",
                            onClick = {
                                val clean = customEmoji.trim()
                                if (clean.isNotEmpty()) {
                                    onToggleReaction(clean)
                                    customEmoji = ""
                                    showEmojiPicker = false
                                }
                            },
                            modifier = Modifier.testTag("apply_custom_emoji_${itemId}")
                        )
                    }
                }
            }
        }

        // Threaded replies list
        if (replies.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                replies.forEach { reply ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = palette.surfaceSoft.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, palette.borderSoft)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(palette.rosePrimary.copy(alpha = 0.55f))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "🌷 ${reply.author}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = palette.roseDeep
                                    )
                                    Text(
                                        text = VaultStateUtils.formatRelativeOrDate(reply.createdAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textMuted
                                    )
                                }
                                Text(
                                    text = reply.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textMain
                                )
                            }
                            IconButton(
                                onClick = { pendingDeleteReplyId = reply.id },
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("delete_reply_${reply.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Eliminar respuesta",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Inline reply composer
        AnimatedVisibility(
            visible = showReplyComposer,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = replyDraft,
                    onValueChange = { if (it.length <= 400) replyDraft = it },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reply_input_${kind}_$itemId"),
                    maxLines = 3,
                    placeholder = {
                        Text(
                            text = "Escribe una respuesta...",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.rosePrimary,
                        unfocusedBorderColor = palette.borderSoft,
                        focusedContainerColor = palette.surfaceSolid,
                        unfocusedContainerColor = palette.surfaceSolid,
                        focusedTextColor = palette.textMain,
                        unfocusedTextColor = palette.textMain
                    )
                )
                RosePillButton(
                    text = "Enviar",
                    onClick = {
                        val clean = replyDraft.trim()
                        if (clean.isNotEmpty()) {
                            onAddReply(clean)
                            replyDraft = ""
                            showReplyComposer = false
                        }
                    },
                    modifier = Modifier.testTag("send_reply_${kind}_$itemId")
                )
            }
        }
    }

    pendingDeleteReplyId?.let { replyId ->
        AlertDialog(
            onDismissRequest = { pendingDeleteReplyId = null },
            containerColor = palette.surfaceSolid,
            title = {
                Text(
                    text = "¿Eliminar respuesta?",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textMain
                )
            },
            text = {
                Text(
                    text = "Esta respuesta se quitará de ambos dispositivos.",
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteReply(replyId)
                    pendingDeleteReplyId = null
                }) {
                    Text(stringResource(R.string.delete), color = RoseError)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteReplyId = null }) {
                    Text(stringResource(R.string.cancel), color = palette.textSecondary)
                }
            }
        )
    }
}
