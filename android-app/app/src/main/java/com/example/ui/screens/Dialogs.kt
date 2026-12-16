package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.DevicePrefs
import com.example.data.SharedVaultState
import com.example.data.VaultStateUtils
import com.example.ui.theme.LocalRomanticPalette
import com.example.ui.theme.RoseError
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IdentityPickerDialog(
    profiles: List<String>,
    currentAuthor: String,
    onSelectProfile: (name: String, isBrandNew: Boolean) -> Unit,
    onDeleteProfile: (name: String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalRomanticPalette.current
    var newName by rememberSaveable { mutableStateOf("") }
    var confirmDeleteName by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = palette.surfaceSolid,
            border = BorderStroke(1.dp, palette.borderRose),
            shadowElevation = 14.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "🌷 ¿Apodos?",
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textMain
                )
                Text(
                    text = "¿Cómo quieres que te diga, preciosa?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )

                if (profiles.isNotEmpty()) {
                    Text(
                        text = "Perfiles creados (toca el tuyo):",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        profiles.forEach { profileName ->
                            val isCurrent = currentAuthor.equals(profileName, ignoreCase = true)
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { onSelectProfile(profileName, false) }
                                    .testTag("profile_chip_$profileName"),
                                shape = RoundedCornerShape(999.dp),
                                color = if (isCurrent) palette.roseLight else palette.surfaceSoft,
                                border = BorderStroke(
                                    1.4.dp,
                                    if (isCurrent) palette.rosePrimary else palette.borderRose
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 13.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "🌷 $profileName",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = palette.roseDeep
                                    )
                                    Surface(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .clickable { confirmDeleteName = profileName },
                                        shape = CircleShape,
                                        color = palette.roseDeep.copy(alpha = 0.14f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = "Quitar perfil $profileName",
                                            tint = palette.roseDeep,
                                            modifier = Modifier.padding(4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "Crear nuevo nombre o apodo",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary
                )
                OutlinedTextField(
                    value = newName,
                    onValueChange = { if (it.length <= 32) newName = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("author_name_input"),
                    singleLine = true,
                    placeholder = { Text("Tu nombre o apodo...", color = palette.textMuted) },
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
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel), color = palette.textSecondary)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    RosePillButton(
                        text = "Crear y usar",
                        onClick = {
                            if (newName.isNotBlank()) onSelectProfile(newName, true)
                        },
                        modifier = Modifier.testTag("save_author_button")
                    )
                }
            }
        }
    }

    confirmDeleteName?.let { nameToDel ->
        AlertDialog(
            onDismissRequest = { confirmDeleteName = null },
            containerColor = palette.surfaceSolid,
            title = { Text("¿Quitar perfil?", style = MaterialTheme.typography.titleLarge, color = palette.textMain) },
            text = { Text("Se quitará \"$nameToDel\" de la lista sincronizada.", color = palette.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteProfile(nameToDel)
                    confirmDeleteName = null
                }) {
                    Text(stringResource(R.string.delete), color = RoseError)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteName = null }) {
                    Text(stringResource(R.string.cancel), color = palette.textSecondary)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    shared: SharedVaultState,
    devicePrefs: DevicePrefs,
    previewNeglectLevel: Int?,
    hasNotificationPermission: Boolean,
    isSaving: Boolean,
    onSelectPreviewNeglectLevel: (Int?) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onTestNotification: () -> Unit,
    onClearTestData: () -> Unit,
    onSwitchToWebOtaMode: () -> Unit = {},
    onSave: (
        title: String,
        whisper: String,
        startDate: String,
        showPetals: Boolean,
        notificationsEnabled: Boolean,
        notifyReactions: Boolean,
        notifyMessages: Boolean,
        notifyPhotos: Boolean,
        newGithubToken: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalRomanticPalette.current
    var title by rememberSaveable(shared.title) { mutableStateOf(shared.title) }
    var whisper by rememberSaveable(shared.whisper) { mutableStateOf(shared.whisper) }
    var startDate by rememberSaveable(shared.startDate) { mutableStateOf(shared.startDate) }
    var showPetals by rememberSaveable(devicePrefs.showPetals) { mutableStateOf(devicePrefs.showPetals) }
    var notificationsEnabled by rememberSaveable(devicePrefs.notificationsEnabled) {
        mutableStateOf(devicePrefs.notificationsEnabled)
    }
    var notifyReactions by rememberSaveable(devicePrefs.notifyReactions) {
        mutableStateOf(devicePrefs.notifyReactions)
    }
    var notifyMessages by rememberSaveable(devicePrefs.notifyMessages) {
        mutableStateOf(devicePrefs.notifyMessages)
    }
    var notifyPhotos by rememberSaveable(devicePrefs.notifyPhotos) {
        mutableStateOf(devicePrefs.notifyPhotos)
    }
    var showAdvancedToken by rememberSaveable { mutableStateOf(false) }
    var newGithubToken by rememberSaveable { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = palette.surfaceSolid,
            border = BorderStroke(1.dp, palette.borderRose),
            shadowElevation = 14.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "⚙️ Personalizar nuestro rincón",
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textMain
                )

                LabeledTextField(
                    label = "Título principal",
                    value = title,
                    onValueChange = { if (it.length <= 60) title = it },
                    testTag = "settings_title_input"
                )

                LabeledTextField(
                    label = "Frase pequeña arriba del título",
                    value = whisper,
                    onValueChange = { if (it.length <= 70) whisper = it },
                    testTag = "settings_whisper_input"
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Fecha del Día 1",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.borderSoft),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_date_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CalendarMonth,
                            contentDescription = "Elegir fecha",
                            tint = palette.roseDeep,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${VaultStateUtils.formatFullDateSpanish(startDate)} ($startDate)",
                            color = palette.textMain
                        )
                    }
                }

                SettingsToggleRow(
                    title = "Pétalos suaves en el fondo",
                    subtitle = "Animación flotante romántica",
                    checked = showPetals,
                    onCheckedChange = { showPetals = it }
                )

                HorizontalDivider(color = palette.borderSoft)

                Text(
                    text = "🕸️ Tema sombrío (inactividad 2+ días)",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textMain
                )
                Text(
                    text = "Se activa automáticamente si pasan 2 o más días sin cariños, mensajes ni fotos. Puedes probar cómo se ve cada nivel:",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val options: List<Pair<String, Int?>> = listOf(
                        "Automático" to null,
                        "Día 2 (N1)" to 1,
                        "Día 3 (N2)" to 2,
                        "Día 4 (N3)" to 3,
                        "Día 5+ (N4)" to 4
                    )
                    options.forEach { (label, levelVal) ->
                        val selected = previewNeglectLevel == levelVal
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onSelectPreviewNeglectLevel(levelVal) }
                                .testTag("neglect_preview_${levelVal ?: "auto"}"),
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) palette.roseLight else palette.surfaceSoft,
                            border = BorderStroke(
                                1.dp,
                                if (selected) palette.rosePrimary else palette.borderSoft
                            )
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) palette.roseDeep else palette.textSecondary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = palette.borderSoft)

                Text(
                    text = "🔔 Notificaciones",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textMain
                )

                if (!hasNotificationPermission) {
                    SoftPillButton(
                        text = "Permitir notificaciones en Android",
                        onClick = onRequestNotificationPermission,
                        modifier = Modifier.testTag("settings_request_notif_btn")
                    )
                }

                SettingsToggleRow(
                    title = "Avisos en segundo plano",
                    subtitle = if (devicePrefs.rememberedPin.isBlank()) {
                        "Requiere recordar clave al entrar"
                    } else if (devicePrefs.lastBackgroundSyncMs > 0L) {
                        "Última revisión: ${
                            SimpleDateFormat("HH:mm", Locale.getDefault())
                                .format(Date(devicePrefs.lastBackgroundSyncMs))
                        }"
                    } else {
                        "Revisa automáticamente cada 15 min"
                    },
                    checked = notificationsEnabled,
                    onCheckedChange = { notificationsEnabled = it }
                )

                if (notificationsEnabled) {
                    SettingsToggleRow(
                        title = "Cariños y rosas 🌹",
                        subtitle = null,
                        checked = notifyReactions,
                        onCheckedChange = { notifyReactions = it }
                    )
                    SettingsToggleRow(
                        title = "Mensajitos y cartas 💌",
                        subtitle = null,
                        checked = notifyMessages,
                        onCheckedChange = { notifyMessages = it }
                    )
                    SettingsToggleRow(
                        title = "Foticos nuevas 📸",
                        subtitle = null,
                        checked = notifyPhotos,
                        onCheckedChange = { notifyPhotos = it }
                    )
                    OutlinedButton(
                        onClick = onTestNotification,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, palette.borderRose),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .testTag("test_notification_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = "Probar notificación",
                            tint = palette.roseDeep,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Enviar notificación de prueba", color = palette.roseDeep)
                    }
                }

                HorizontalDivider(color = palette.borderSoft)

                SoftPillButton(
                    text = "☁️ Cambiar a modo Web OTA (actualización automática)",
                    onClick = onSwitchToWebOtaMode,
                    modifier = Modifier.testTag("switch_to_web_ota_button")
                )

                HorizontalDivider(color = palette.borderSoft)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showAdvancedToken = !showAdvancedToken }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "🔑 Avanzado: Renovar token GitHub",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    Icon(
                        imageVector = if (showAdvancedToken) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = palette.textSecondary
                    )
                }

                if (showAdvancedToken) {
                    Text(
                        text = "Si vence el token de GitHub, pega uno nuevo con permiso Contents: Read & write y quedará cifrado automáticamente en main para la web y Android.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted
                    )
                    OutlinedTextField(
                        value = newGithubToken,
                        onValueChange = { newGithubToken = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        placeholder = { Text("Pegar nuevo token aquí...", color = palette.textMuted) },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.rosePrimary,
                            unfocusedBorderColor = palette.borderSoft,
                            focusedTextColor = palette.textMain,
                            unfocusedTextColor = palette.textMain
                        )
                    )
                }

                SoftPillButton(
                    text = "Limpiar perfiles y reacciones de prueba",
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.testTag("clear_test_data_button")
                )

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.close), color = palette.textSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    RosePillButton(
                        text = if (isSaving) "Guardando..." else stringResource(R.string.save_changes),
                        onClick = {
                            if (!isSaving) {
                                onSave(
                                    title,
                                    whisper,
                                    startDate,
                                    showPetals,
                                    notificationsEnabled,
                                    notifyReactions,
                                    notifyMessages,
                                    notifyPhotos,
                                    newGithubToken
                                )
                            }
                        },
                        modifier = Modifier.testTag("save_settings_button")
                    )
                }
            }
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val selectedMs = datePickerState.selectedDateMillis
                    if (selectedMs != null) {
                        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                            timeZone = TimeZone.getTimeZone("UTC")
                        }
                        startDate = sdf.format(Date(selectedMs))
                    }
                    showDatePicker = false
                }) {
                    Text("Aceptar", color = palette.roseDeep)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.cancel), color = palette.textSecondary)
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = palette.surfaceSolid,
            title = { Text("¿Limpiar datos de prueba?", style = MaterialTheme.typography.titleLarge, color = palette.textMain) },
            text = {
                Text(
                    "Se borrarán todos los perfiles guardados y las reacciones enviadas en todos los dispositivos. Los mensajes y fotos se conservarán.",
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClearTestData()
                }) {
                    Text("Limpiar", color = RoseError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.cancel), color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun LabeledTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    testTag: String
) {
    val palette = LocalRomanticPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
            singleLine = true,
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
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalRomanticPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = palette.textMain)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.rosePrimary
            )
        )
    }
}
