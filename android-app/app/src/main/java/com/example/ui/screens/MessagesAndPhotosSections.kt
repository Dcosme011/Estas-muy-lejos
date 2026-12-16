package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.data.MessageItem
import com.example.data.PhotoItem
import com.example.data.VaultStateUtils
import com.example.ui.PendingPhotoDraft
import com.example.ui.theme.LocalRomanticPalette
import com.example.ui.theme.RoseError
import java.io.File

private val MESSAGE_MOODS = listOf(
    "💌 Carta",
    "🌹 Te extraño",
    "💭 Pensamiento",
    "🤍 Para ti"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessagesSectionContent(
    messages: List<MessageItem>,
    currentAuthor: String,
    isSending: Boolean,
    onSendMessage: (text: String, mood: String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onToggleReaction: (itemId: String, emoji: String) -> Unit,
    onAddReply: (itemId: String, text: String) -> Unit,
    onDeleteReply: (itemId: String, replyId: String) -> Unit
) {
    val palette = LocalRomanticPalette.current
    var draftText by rememberSaveable { mutableStateOf("") }
    var selectedMood by rememberSaveable { mutableStateOf(MESSAGE_MOODS.first()) }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = palette.surfaceCard,
        border = BorderStroke(1.dp, palette.borderSoft),
        shadowElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionHeaderRow(
                title = "💌 ${stringResource(R.string.section_messages_title)} ♥",
                badge = "${messages.size} ${if (messages.size == 1) "mensaje" else "mensajes"}"
            )

            // Composer box
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = palette.surfaceSoft,
                border = BorderStroke(1.dp, palette.borderSoft)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { if (it.length <= 2000) draftText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp)
                            .testTag("message_input"),
                        placeholder = {
                            Text(
                                text = "Déjale un mensaje bonito para cuando entre a leerte...",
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

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MESSAGE_MOODS.forEach { mood ->
                            val isActive = selectedMood == mood
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { selectedMood = mood }
                                    .testTag("mood_pill_$mood"),
                                shape = RoundedCornerShape(999.dp),
                                color = if (isActive) palette.roseLight else palette.surfaceSolid,
                                border = BorderStroke(
                                    1.dp,
                                    if (isActive) palette.rosePrimary else palette.borderSoft
                                )
                            ) {
                                Text(
                                    text = mood,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isActive) palette.roseDeep else palette.textSecondary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    RoseGradientFullButton(
                        text = "${stringResource(R.string.send_message_button)} 💌",
                        loading = isSending,
                        enabled = draftText.isNotBlank(),
                        onClick = {
                            onSendMessage(draftText, selectedMood)
                            draftText = ""
                        },
                        modifier = Modifier.testTag("send_message_button")
                    )
                }
            }

            if (messages.isEmpty()) {
                Text(
                    text = "Aún no hay mensajes escritos. Sé la primera persona en dejar una notita aquí 💌",
                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                    color = palette.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 22.dp, horizontal = 8.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    messages.forEach { msg ->
                        LetterCard(
                            message = msg,
                            currentAuthor = currentAuthor,
                            onRequestDelete = { pendingDeleteId = msg.id },
                            onToggleReaction = { emoji -> onToggleReaction(msg.id, emoji) },
                            onAddReply = { text -> onAddReply(msg.id, text) },
                            onDeleteReply = { replyId -> onDeleteReply(msg.id, replyId) }
                        )
                    }
                }
            }
        }
    }

    pendingDeleteId?.let { idToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            containerColor = palette.surfaceSolid,
            title = { Text("¿Eliminar mensaje?", style = MaterialTheme.typography.titleLarge, color = palette.textMain) },
            text = { Text("Este mensajito se quitará de ambos dispositivos.", color = palette.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteMessage(idToDelete)
                    pendingDeleteId = null
                }) {
                    Text(stringResource(R.string.delete), color = RoseError)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(stringResource(R.string.cancel), color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun LetterCard(
    message: MessageItem,
    currentAuthor: String,
    onRequestDelete: () -> Unit,
    onToggleReaction: (String) -> Unit,
    onAddReply: (String) -> Unit,
    onDeleteReply: (String) -> Unit
) {
    val palette = LocalRomanticPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.surfaceSolid,
        border = BorderStroke(1.dp, palette.borderSoft),
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(palette.surfaceSolid, palette.surfaceCard))
                )
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(palette.rosePrimary)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 15.dp, vertical = 13.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "🌷 ${message.author}",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.roseDeep
                        )
                        if (message.mood.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = palette.surfacePetal
                            ) {
                                Text(
                                    text = message.mood,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = VaultStateUtils.formatRelativeOrDate(message.createdAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.textMain
                )

                ItemInteractionsAndRepliesBlock(
                    kind = "message",
                    itemId = message.id,
                    reactions = message.reactions,
                    replies = message.replies,
                    currentAuthor = currentAuthor,
                    onToggleReaction = onToggleReaction,
                    onAddReply = onAddReply,
                    onDeleteReply = onDeleteReply
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onRequestDelete,
                        modifier = Modifier.testTag("delete_message_${message.id}")
                    ) {
                        Text(
                            text = stringResource(R.string.delete),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PhotosSectionContent(
    photos: List<PhotoItem>,
    currentAuthor: String,
    photoFiles: Map<String, File>,
    loadingPhotoIds: Set<String>,
    pendingDraft: PendingPhotoDraft?,
    isUploading: Boolean,
    onPickFromGallery: () -> Unit,
    onTakeCameraPhoto: () -> Unit,
    onUpdateDraftCaption: (String) -> Unit,
    onPublishDraft: () -> Unit,
    onCancelDraft: () -> Unit,
    onEnsurePhotoLoaded: (PhotoItem) -> Unit,
    onOpenLightbox: (PhotoItem) -> Unit,
    onDeletePhoto: (PhotoItem) -> Unit,
    onToggleReaction: (itemId: String, emoji: String) -> Unit,
    onAddReply: (itemId: String, text: String) -> Unit,
    onDeleteReply: (itemId: String, replyId: String) -> Unit
) {
    val palette = LocalRomanticPalette.current
    var pendingDeletePhoto by remember { mutableStateOf<PhotoItem?>(null) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = palette.surfaceCard,
        border = BorderStroke(1.dp, palette.borderSoft),
        shadowElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SectionHeaderRow(
                title = "📸 ${stringResource(R.string.section_photos_title)}",
                badge = "${photos.size} ${if (photos.size == 1) "foto" else "fotos"}"
            )

            // Uploader card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = palette.surfaceSoft,
                border = BorderStroke(1.2.dp, palette.borderRose)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                    ) {
                        OutlinedButton(
                            onClick = onPickFromGallery,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, palette.borderRose),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("pick_photo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhotoLibrary,
                                contentDescription = stringResource(R.string.choose_photo_button),
                                tint = palette.roseDeep,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.choose_photo_button),
                                color = palette.roseDeep,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        OutlinedButton(
                            onClick = onTakeCameraPhoto,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, palette.borderRose),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("take_photo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CameraAlt,
                                contentDescription = stringResource(R.string.take_photo_button),
                                tint = palette.roseDeep,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.take_photo_button),
                                color = palette.roseDeep,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    Text(
                        text = "Las fotos se comprimen suavemente y se guardan cifradas con nuestra clave para que solo nosotros las veamos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted,
                        textAlign = TextAlign.Center
                    )

                    if (pendingDraft != null) {
                        val previewBitmap = remember(pendingDraft.previewBytes) {
                            BitmapFactory.decodeByteArray(
                                pendingDraft.previewBytes,
                                0,
                                pendingDraft.previewBytes.size
                            )?.asImageBitmap()
                        }
                        if (previewBitmap != null) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(4.dp, Color.White),
                                shadowElevation = 4.dp
                            ) {
                                Image(
                                    bitmap = previewBitmap,
                                    contentDescription = stringResource(R.string.cd_photo_preview),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = pendingDraft.caption,
                            onValueChange = onUpdateDraftCaption,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("photo_caption_input"),
                            singleLine = true,
                            placeholder = {
                                Text("Escribe un pie de foto o recuerdo...", color = palette.textMuted)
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                RoseGradientFullButton(
                                    text = "${stringResource(R.string.publish_photo_button)} 📸",
                                    loading = isUploading,
                                    onClick = onPublishDraft,
                                    modifier = Modifier.testTag("publish_photo_button")
                                )
                            }
                            SoftPillButton(
                                text = stringResource(R.string.cancel),
                                onClick = onCancelDraft,
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .testTag("cancel_photo_button")
                            )
                        }
                    }
                }
            }

            if (photos.isEmpty()) {
                Text(
                    text = "Nuestro álbum está listo para guardar nuestras primeras fotos juntos o de nuestro día a día 📸",
                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                    color = palette.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 22.dp, horizontal = 8.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    photos.forEach { photo ->
                        LaunchedEffect(photo.id) {
                            onEnsurePhotoLoaded(photo)
                        }
                        PolaroidPhotoCard(
                            photo = photo,
                            currentAuthor = currentAuthor,
                            localFile = photoFiles[photo.id],
                            isLoading = loadingPhotoIds.contains(photo.id),
                            onOpen = { onOpenLightbox(photo) },
                            onRequestDelete = { pendingDeletePhoto = photo },
                            onToggleReaction = { emoji -> onToggleReaction(photo.id, emoji) },
                            onAddReply = { text -> onAddReply(photo.id, text) },
                            onDeleteReply = { replyId -> onDeleteReply(photo.id, replyId) }
                        )
                    }
                }
            }
        }
    }

    pendingDeletePhoto?.let { toDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeletePhoto = null },
            containerColor = palette.surfaceSolid,
            title = { Text("¿Eliminar foto del álbum?", style = MaterialTheme.typography.titleLarge, color = palette.textMain) },
            text = { Text("Se borrará también el archivo cifrado sincronizado.", color = palette.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    onDeletePhoto(toDelete)
                    pendingDeletePhoto = null
                }) {
                    Text(stringResource(R.string.delete), color = RoseError)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePhoto = null }) {
                    Text(stringResource(R.string.cancel), color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun PolaroidPhotoCard(
    photo: PhotoItem,
    currentAuthor: String,
    localFile: File?,
    isLoading: Boolean,
    onOpen: () -> Unit,
    onRequestDelete: () -> Unit,
    onToggleReaction: (String) -> Unit,
    onAddReply: (String) -> Unit,
    onDeleteReply: (String) -> Unit
) {
    val palette = LocalRomanticPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.surfaceSolid,
        border = BorderStroke(1.dp, palette.borderSoft),
        shadowElevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceSoft)
                    .clickable(enabled = localFile != null, onClick = onOpen)
                    .testTag("photo_card_${photo.id}"),
                contentAlignment = Alignment.Center
            ) {
                if (localFile != null) {
                    AsyncImage(
                        model = localFile,
                        contentDescription = photo.caption.ifBlank { "Foto del álbum" },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (isLoading) {
                    CircularProgressIndicator(
                        color = palette.rosePrimary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(28.dp)
                    )
                } else {
                    Text(
                        text = "Descifrando recuerdo…",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted
                    )
                }
            }

            if (photo.caption.isNotBlank()) {
                Text(
                    text = "“${photo.caption}”",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 19.sp,
                        fontStyle = FontStyle.Italic
                    ),
                    color = palette.textMain
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${photo.author} • ${VaultStateUtils.formatRelativeOrDate(photo.createdAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted
                )
                IconButton(
                    onClick = onRequestDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("delete_photo_${photo.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete_photo),
                        tint = palette.textMuted
                    )
                }
            }

            ItemInteractionsAndRepliesBlock(
                kind = "photo",
                itemId = photo.id,
                reactions = photo.reactions,
                replies = photo.replies,
                currentAuthor = currentAuthor,
                onToggleReaction = onToggleReaction,
                onAddReply = onAddReply,
                onDeleteReply = onDeleteReply
            )
        }
    }
}

@Composable
fun PhotoLightboxDialog(
    photo: PhotoItem,
    localFile: File?,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xD93A1E27))
                .clickable(onClick = onDismiss)
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.clickable(enabled = false) {}
            ) {
                if (localFile != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(5.dp, Color.White),
                        shadowElevation = 16.dp
                    ) {
                        AsyncImage(
                            model = localFile,
                            contentDescription = photo.caption.ifBlank { "Foto ampliada" },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 520.dp)
                        )
                    }
                }
                if (photo.caption.isNotBlank()) {
                    Text(
                        text = "“${photo.caption}”",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontStyle = FontStyle.Italic,
                            fontWeight = FontWeight.Medium
                        ),
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                }
                SoftPillButton(
                    text = "${stringResource(R.string.close)} ✕",
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_lightbox_button")
                )
            }
        }
    }
}
