package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.AmbientPetalsOverlay
import com.example.ui.components.BotanicalRoseCorner
import com.example.ui.components.MiniRoseEmblem
import com.example.ui.components.watercolorRoseBackground
import com.example.ui.theme.BorderRose
import com.example.ui.theme.BorderSoft
import com.example.ui.theme.LocalRomanticPalette
import com.example.ui.theme.RoseError
import com.example.ui.theme.RoseGradientEnd
import com.example.ui.theme.RoseGradientStart
import com.example.ui.theme.RosePrimary
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfacePetal
import com.example.ui.theme.SurfaceSolid
import com.example.ui.theme.TextMain
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun LockScreen(
    isUnlocking: Boolean,
    errorMessage: String?,
    showPetals: Boolean,
    onUnlock: (pin: String, remember: Boolean) -> Unit
) {
    val palette = LocalRomanticPalette.current
    var pin by rememberSaveable { mutableStateOf("") }
    var rememberDevice by rememberSaveable { mutableStateOf(true) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .watercolorRoseBackground(palette)
            .safeDrawingPadding()
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        AmbientPetalsOverlay(enabled = showPetals)

        Surface(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, BorderSoft),
            shadowElevation = 14.dp
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                BotanicalRoseCorner(
                    modifier = Modifier.align(Alignment.TopEnd)
                )
                BotanicalRoseCorner(
                    modifier = Modifier.align(Alignment.BottomStart),
                    rotated180 = true
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 26.dp, vertical = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        modifier = Modifier.size(60.dp),
                        shape = CircleShape,
                        color = SurfacePetal,
                        border = BorderStroke(1.dp, BorderRose)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            MiniRoseEmblem(tint = RosePrimary)
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = stringResource(R.string.lock_title),
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = 34.sp,
                            fontStyle = FontStyle.Italic
                        ),
                        color = TextMain,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = stringResource(R.string.lock_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 20) pin = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pin_input"),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.pin_placeholder),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                                color = TextMuted
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        textStyle = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 20.sp,
                            letterSpacing = 6.sp,
                            textAlign = TextAlign.Center,
                            color = TextMain
                        ),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!isUnlocking && pin.isNotBlank()) {
                                    onUnlock(pin, rememberDevice)
                                }
                            }
                        ),
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = RosePrimary,
                            unfocusedBorderColor = BorderRose,
                            focusedContainerColor = SurfaceSolid,
                            unfocusedContainerColor = SurfaceSolid.copy(alpha = 0.92f)
                        )
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { rememberDevice = !rememberDevice }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Checkbox(
                            checked = rememberDevice,
                            onCheckedChange = { rememberDevice = it },
                            colors = CheckboxDefaults.colors(checkedColor = RosePrimary),
                            modifier = Modifier.testTag("remember_pin_checkbox")
                        )
                        Text(
                            text = stringResource(R.string.remember_device),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = { onUnlock(pin, rememberDevice) },
                        enabled = !isUnlocking && pin.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("unlock_button"),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.Transparent,
                            disabledContainerColor = RosePrimary.copy(alpha = 0.45f)
                        )
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(RoseGradientStart, RoseGradientEnd)
                                    ),
                                    shape = RoundedCornerShape(999.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isUnlocking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = Color.White,
                                    strokeWidth = 2.4.dp
                                )
                            } else {
                                Text(
                                    text = "${stringResource(R.string.unlock_button)} 🌹",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = Color.White
                                )
                            }
                        }
                    }

                    if (!errorMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = RoseError,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("lock_error_text")
                        )
                    }
                }
            }
        }
    }
}
