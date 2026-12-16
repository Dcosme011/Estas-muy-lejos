package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DevicePrefs
import com.example.data.OtaBundleInfo
import com.example.ui.theme.LocalRomanticPalette
import com.example.ui.theme.RoseError
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeOtaControlSheet(
    otaInfo: OtaBundleInfo,
    isCheckingOta: Boolean,
    lastOtaMessage: String?,
    devicePrefs: DevicePrefs,
    hasNotificationPermission: Boolean,
    isBatteryUnrestricted: Boolean,
    onCheckOtaNow: () -> Unit,
    onResetOtaBundle: () -> Unit,
    onToggleAutoCheckOta: (Boolean) -> Unit,
    onToggleUseWebOtaMode: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onUpdateNotificationSettings: (enabled: Boolean, reactions: Boolean, messages: Boolean, photos: Boolean) -> Unit,
    onToggleFastNotifications: (Boolean) -> Unit,
    onRequestIgnoreBatteryOptimizations: () -> Unit,
    onTestNotification: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalRomanticPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showResetConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceSolid
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "🌹 Actualizaciones OTA y Notificaciones",
                style = MaterialTheme.typography.headlineSmall,
                color = palette.textMain
            )

            // OTA Status Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = palette.surfaceSoft,
                border = BorderStroke(1.dp, palette.borderRose)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = "OTA GitHub",
                            tint = palette.roseDeep,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = if (otaInfo.hasDownloadedBundle) {
                                "Versión sincronizada desde GitHub (${otaInfo.shortSha})"
                            } else {
                                "Usando versión web incluida en la app"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = palette.textMain
                        )
                    }

                    if (otaInfo.commitMessage.isNotBlank()) {
                        Text(
                            text = "Último cambio: ${otaInfo.commitMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }

                    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
                    val metaLine = buildString {
                        append("Rama: ${otaInfo.branch}")
                        if (otaInfo.fileCount > 0) append(" • ${otaInfo.fileCount} archivos")
                        if (otaInfo.lastCheckedAtMs > 0L) {
                            append(" • Revisado ${fmt.format(Date(otaInfo.lastCheckedAtMs))}")
                        }
                    }
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted
                    )

                    if (!lastOtaMessage.isNullOrBlank()) {
                        Text(
                            text = lastOtaMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.roseDeep
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    RoseGradientFullButton(
                        text = if (isCheckingOta) "Descargando de GitHub..." else "Buscar actualización en GitHub ahora",
                        loading = isCheckingOta,
                        enabled = devicePrefs.rememberedPin.isNotBlank() && !isCheckingOta,
                        onClick = onCheckOtaNow,
                        modifier = Modifier.testTag("sheet_check_ota_button")
                    )

                    if (devicePrefs.rememberedPin.isBlank()) {
                        Text(
                            text = "Desbloquea con tu clave (marcando \"Recordar en mi dispositivo\") para activar OTA y avisos en segundo plano.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted
                        )
                    }

                    if (otaInfo.hasDownloadedBundle) {
                        OutlinedButton(
                            onClick = { showResetConfirm = true },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, palette.borderSoft),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .testTag("sheet_reset_ota_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Restore,
                                contentDescription = "Restaurar versión de respaldo",
                                tint = palette.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restaurar versión de respaldo", color = palette.textSecondary)
                        }
                    }
                }
            }

            NativeControlToggleRow(
                title = "Actualizar OTA automáticamente al abrir",
                subtitle = "Descarga tus cambios de GitHub sin reinstalar el APK",
                checked = devicePrefs.autoCheckOta,
                onCheckedChange = onToggleAutoCheckOta
            )

            NativeControlToggleRow(
                title = "Modo Web OTA (recomendado)",
                subtitle = "Desactívalo si prefieres usar la interfaz 100% nativa",
                checked = devicePrefs.useWebOtaMode,
                onCheckedChange = onToggleUseWebOtaMode
            )

            HorizontalDivider(color = palette.borderSoft)

            Text(
                text = "🔔 Notificaciones nativas de Android",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.textMain
            )

            if (!hasNotificationPermission) {
                RoseGradientFullButton(
                    text = "Permitir notificaciones en Android",
                    loading = false,
                    onClick = onRequestNotificationPermission,
                    modifier = Modifier.testTag("sheet_request_notif_btn")
                )
            }

            NativeControlToggleRow(
                title = "Avisos en segundo plano",
                subtitle = if (devicePrefs.rememberedPin.isBlank()) {
                    "Requiere desbloquear marcando \"Recordar\""
                } else {
                    val modeLabel = if (devicePrefs.fastNotificationsEnabled) "cada ~2–3 min" else "cada 15 min"
                    if (devicePrefs.lastBackgroundSyncMs > 0L) {
                        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
                        "Modo $modeLabel • Última revisión: ${timeFmt.format(Date(devicePrefs.lastBackgroundSyncMs))}"
                    } else {
                        "Revisa automáticamente $modeLabel aunque la app esté cerrada"
                    }
                },
                checked = devicePrefs.notificationsEnabled,
                onCheckedChange = { enabled ->
                    onUpdateNotificationSettings(
                        enabled,
                        devicePrefs.notifyReactions,
                        devicePrefs.notifyMessages,
                        devicePrefs.notifyPhotos
                    )
                }
            )

            if (devicePrefs.notificationsEnabled) {
                NativeControlToggleRow(
                    title = "Revisión rápida (~2 min)",
                    subtitle = "Usa alarma resistente a reposo y 0 datos cuando no hay cambios",
                    checked = devicePrefs.fastNotificationsEnabled,
                    onCheckedChange = onToggleFastNotifications
                )

                if (!isBatteryUnrestricted) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = palette.roseLight.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, palette.borderRose)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Evita que Android congele los avisos 30–60 min cuando bloqueas la pantalla.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                            OutlinedButton(
                                onClick = onRequestIgnoreBatteryOptimizations,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, palette.rosePrimary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .testTag("sheet_battery_unrestricted_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.BatteryChargingFull,
                                    contentDescription = "Batería sin restricciones",
                                    tint = palette.roseDeep,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("⚡ Permitir batería sin restricciones", color = palette.roseDeep)
                            }
                        }
                    }
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surfaceSoft,
                        border = BorderStroke(1.dp, palette.borderSoft)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = palette.roseDeep,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "✓ Batería sin restricciones (avisos puntuales activos)",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textMain
                            )
                        }
                    }
                }

                NativeControlToggleRow(
                    title = "Cariños y reacciones con emojis 🌹",
                    subtitle = null,
                    checked = devicePrefs.notifyReactions,
                    onCheckedChange = { reactions ->
                        onUpdateNotificationSettings(
                            devicePrefs.notificationsEnabled,
                            reactions,
                            devicePrefs.notifyMessages,
                            devicePrefs.notifyPhotos
                        )
                    }
                )
                NativeControlToggleRow(
                    title = "Mensajitos y respuestas 💬",
                    subtitle = null,
                    checked = devicePrefs.notifyMessages,
                    onCheckedChange = { messages ->
                        onUpdateNotificationSettings(
                            devicePrefs.notificationsEnabled,
                            devicePrefs.notifyReactions,
                            messages,
                            devicePrefs.notifyPhotos
                        )
                    }
                )
                NativeControlToggleRow(
                    title = "Foticos nuevas 📸",
                    subtitle = null,
                    checked = devicePrefs.notifyPhotos,
                    onCheckedChange = { photos ->
                        onUpdateNotificationSettings(
                            devicePrefs.notificationsEnabled,
                            devicePrefs.notifyReactions,
                            devicePrefs.notifyMessages,
                            photos
                        )
                    }
                )

                OutlinedButton(
                    onClick = onTestNotification,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, palette.borderRose),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("sheet_test_notif_btn")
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
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = palette.surfaceSolid,
            title = {
                Text(
                    text = "¿Restaurar versión de respaldo?",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textMain
                )
            },
            text = {
                Text(
                    text = "Se eliminarán los archivos descargados por OTA y volverás a la versión web incluida en el APK. Tus mensajes y fotos en GitHub no se borran.",
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showResetConfirm = false
                    onResetOtaBundle()
                }) {
                    Text("Restaurar", color = RoseError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.cancel), color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun NativeControlToggleRow(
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
        Spacer(modifier = Modifier.width(8.dp))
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
