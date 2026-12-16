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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ReactionItem
import com.example.data.SharedVaultState
import com.example.data.VaultStateUtils
import com.example.ui.components.BotanicalRoseCorner
import com.example.ui.components.MiniRoseEmblem
import com.example.ui.theme.LocalRomanticPalette

data class QuickEmojiPreset(
    val emoji: String,
    val label: String,
    val noteHint: String
)

val QUICK_EMOJI_PRESETS = listOf(
    QuickEmojiPreset("🌹", "Una rosa", "Una rosa para ti"),
    QuickEmojiPreset("🥺", "Me haces falta", "Me haces falta"),
    QuickEmojiPreset("🫂", "Un abrazo", "Un abrazo fuerte"),
    QuickEmojiPreset("💋", "Un besito", "Un besito"),
    QuickEmojiPreset("✨", "Pensándote", "Pensando en ti"),
    QuickEmojiPreset("☀️", "Buenos días", "Buenos días"),
    QuickEmojiPreset("🌙", "Buenas noches", "Buenas noches")
)

@Composable
fun NeglectNoticeBanner(
    neglectLevel: Int,
    inactiveDays: Int,
    isPreview: Boolean,
    onExitPreview: (() -> Unit)? = null
) {
    val palette = LocalRomanticPalette.current
    AnimatedVisibility(
        visible = neglectLevel > 0,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("neglect_notice_banner"),
            shape = RoundedCornerShape(18.dp),
            color = palette.surfaceCard,
            border = BorderStroke(1.dp, palette.borderRose),
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(text = "💔", fontSize = 24.sp)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Sitio en decadencia :(.",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.textMain
                        )
                        if (inactiveDays >= 2) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = palette.surfacePetal,
                                border = BorderStroke(1.dp, palette.borderSoft)
                            ) {
                                Text(
                                    text = "$inactiveDays días",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.roseDeep,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "Se extrañan nuestras visitas… deja un cariñito, mensaje o foto para volver a la normalidad.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
                if (isPreview && onExitPreview != null) {
                    SoftPillButton(
                        text = "Auto",
                        onClick = onExitPreview,
                        modifier = Modifier.testTag("exit_neglect_preview_btn")
                    )
                }
            }
        }
    }
}

@Composable
fun HeroDayCounterCard(
    shared: SharedVaultState,
    dayNumber: Int,
    liveClock: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalRomanticPalette.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = palette.surfaceCard,
        border = BorderStroke(1.dp, palette.borderSoft),
        shadowElevation = 6.dp
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            BotanicalRoseCorner(modifier = Modifier.align(Alignment.TopEnd))
            BotanicalRoseCorner(
                modifier = Modifier.align(Alignment.BottomStart),
                rotated180 = true
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = shared.whisper.ifBlank { SharedVaultState.DEFAULT_WHISPER }.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 2.sp,
                        fontSize = 11.5.sp
                    ),
                    color = palette.textMuted,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = shared.title.ifBlank { SharedVaultState.DEFAULT_TITLE },
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontSize = 38.sp,
                        fontStyle = FontStyle.Italic
                    ),
                    color = palette.textMain,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(46.dp)
                            .height(1.dp)
                            .background(
                                Brush.horizontalGradient(listOf(Color.Transparent, palette.borderRose))
                            )
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    MiniRoseEmblem(
                        modifier = Modifier.size(width = 18.dp, height = 24.dp),
                        tint = palette.rosePrimary.copy(alpha = 0.72f)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .width(46.dp)
                            .height(1.dp)
                            .background(
                                Brush.horizontalGradient(listOf(palette.borderRose, Color.Transparent))
                            )
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Surface(
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, palette.borderRose),
                    color = Color.Transparent,
                    shadowElevation = 2.dp
                ) {
                    Column(
                        modifier = Modifier
                            .background(
                                Brush.verticalGradient(
                                    listOf(palette.surfaceSolid, palette.surfaceSoft)
                                )
                            )
                            .widthIn(min = 215.dp)
                            .padding(horizontal = 28.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.day_label),
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 2.4.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = palette.rosePrimary
                        )

                        Text(
                            text = dayNumber.toString(),
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontSize = 74.sp,
                                lineHeight = 76.sp
                            ),
                            color = palette.roseDeep,
                            modifier = Modifier.testTag("day_counter_number")
                        )

                        Text(
                            text = "Desde el ${VaultStateUtils.formatFullDateSpanish(shared.startDate)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                val daysLabel = if (dayNumber == 1) "Primer día contando" else "$dayNumber días contando"
                Text(
                    text = "$daysLabel • $liveClock",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted
                )
            }
        }
    }
}

@Composable
fun NotificationStatusCard(
    hasPermission: Boolean,
    hasRememberedPin: Boolean,
    notificationsEnabled: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    if (hasPermission && hasRememberedPin && notificationsEnabled) return
    val palette = LocalRomanticPalette.current

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.surfacePetal.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, palette.borderRose)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (hasPermission) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsOff,
                contentDescription = stringResource(R.string.cd_notifications),
                tint = palette.roseDeep,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (!hasPermission) {
                        "Activa las notificaciones"
                    } else if (!hasRememberedPin) {
                        "Recuerda tu clave para avisos en segundo plano"
                    } else {
                        "Notificaciones pausadas"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textMain
                )
                Text(
                    text = if (!hasPermission) {
                        "Recibe un aviso apenas te envíen un cariño, mensajito o foto."
                    } else if (!hasRememberedPin) {
                        "Al entrar marca \"Recordar en mi dispositivo\" para sincronizar con la app cerrada."
                    } else {
                        "Actívalas en ajustes para enterarte al instante."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
            if (!hasPermission) {
                RosePillButton(
                    text = "Activar",
                    onClick = onRequestPermission,
                    modifier = Modifier.testTag("enable_notifications_button")
                )
            } else {
                SoftPillButton(
                    text = "Ajustes",
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("notif_settings_shortcut_button")
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReactionsSectionCard(
    reactions: List<ReactionItem>,
    isSending: Boolean,
    onSendReaction: (emoji: String, note: String) -> Unit,
    onReplayLatest: () -> Unit,
    showFullHistory: Boolean = true
) {
    val palette = LocalRomanticPalette.current
    var selectedEmoji by rememberSaveable { mutableStateOf("🌹") }
    var noteHint by rememberSaveable { mutableStateOf("Una rosa para ti") }
    var noteText by rememberSaveable { mutableStateOf("") }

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
                title = "🌹 ${stringResource(R.string.section_reactions_title)}",
                badge = "${reactions.size} ${if (reactions.size == 1) "cariño" else "cariños"}"
            )

            val latest = reactions.firstOrNull()
            if (latest != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, palette.borderRose),
                    color = Color.Transparent
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(palette.surfaceSoft, palette.surfacePetal)
                                )
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(text = latest.emoji, fontSize = 30.sp)
                        Column(modifier = Modifier.weight(1f)) {
                            val notePart = if (latest.note.isNotBlank()) " — «${latest.note}»" else ""
                            Text(
                                text = "${latest.author} envió un cariño$notePart",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = palette.textMain
                            )
                            Text(
                                text = VaultStateUtils.formatRelativeOrDate(latest.createdAt),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textMuted
                            )
                        }
                        SoftPillButton(
                            text = "✨ Ver",
                            onClick = onReplayLatest,
                            modifier = Modifier.testTag("replay_reaction_button")
                        )
                    }
                }
            }

            // Quick emoji grid (3 per row)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QUICK_EMOJI_PRESETS.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { preset ->
                            val isSelected = selectedEmoji == preset.emoji
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        selectedEmoji = preset.emoji
                                        noteHint = preset.noteHint
                                    }
                                    .testTag("emoji_preset_${preset.label}"),
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSelected) palette.roseLight else palette.surfaceSolid,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) palette.rosePrimary else palette.borderSoft
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(text = preset.emoji, fontSize = 23.sp)
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) palette.roseDeep else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = selectedEmoji,
                    onValueChange = { if (it.length <= 8) selectedEmoji = it },
                    modifier = Modifier
                        .width(68.dp)
                        .testTag("custom_emoji_input"),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 20.sp,
                        textAlign = TextAlign.Center,
                        color = palette.textMain
                    ),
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

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { if (it.length <= 80) noteText = it },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reaction_note_input"),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Opcional: \"$noteHint\"...",
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
            }

            RoseGradientFullButton(
                text = stringResource(R.string.send_reaction_button),
                loading = isSending,
                onClick = {
                    onSendReaction(selectedEmoji, noteText)
                    noteText = ""
                },
                modifier = Modifier.testTag("send_reaction_button")
            )

            if (showFullHistory && reactions.size > 1) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    reactions.drop(1).take(17).forEach { r ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = palette.surfaceCard,
                            border = BorderStroke(1.dp, palette.borderSoft)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(text = r.emoji, fontSize = 14.sp)
                                Text(
                                    text = r.author,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.roseDeep
                                )
                                if (r.note.isNotBlank()) {
                                    Text(
                                        text = "• ${r.note}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "(${VaultStateUtils.formatRelativeOrDate(r.createdAt)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SectionHeaderRow(
    title: String,
    badge: String
) {
    val palette = LocalRomanticPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = palette.textMain
        )
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = palette.surfacePetal,
            border = BorderStroke(1.dp, palette.borderSoft)
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = palette.roseDeep,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun RoseGradientFullButton(
    text: String,
    loading: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRomanticPalette.current
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = RoundedCornerShape(999.dp),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            disabledContainerColor = palette.rosePrimary.copy(alpha = 0.45f)
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(listOf(palette.btnGradStart, palette.btnGradEnd)),
                    shape = RoundedCornerShape(999.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Color.White,
                    strokeWidth = 2.2.dp
                )
            } else {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
fun RosePillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRomanticPalette.current
    Button(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.btnGradStart,
            contentColor = Color.White
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun SoftPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRomanticPalette.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = palette.surfaceSolid,
        border = BorderStroke(1.dp, palette.borderSoft)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = palette.textSecondary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}
