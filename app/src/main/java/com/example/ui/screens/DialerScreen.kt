package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.LocalUiSoundPlayer
import com.example.data.model.CallMode
import com.example.data.model.DeviceContact
import com.example.data.model.SimSlotInfo
import com.example.ui.theme.DeepMidnight
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.OceanBorder
import com.example.ui.theme.OceanCard
import com.example.ui.theme.OceanSurface
import com.example.ui.theme.OceanSurfaceVariant
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private data class DialKey(val digit: String, val letters: String)

private val DIAL_KEYS = listOf(
    DialKey("1", "∞"),
    DialKey("2", "ABC"),
    DialKey("3", "DEF"),
    DialKey("4", "GHI"),
    DialKey("5", "JKL"),
    DialKey("6", "MNO"),
    DialKey("7", "PQRS"),
    DialKey("8", "TUV"),
    DialKey("9", "WXYZ"),
    DialKey("*", ""),
    DialKey("0", "+"),
    DialKey("#", "")
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialerScreen(
    dialInput: String,
    selectedCallMode: CallMode,
    contacts: List<DeviceContact>,
    availableSims: List<SimSlotInfo>,
    selectedSimHandleId: String?,
    isDefaultDialer: Boolean,
    hasPhoneStatePermission: Boolean,
    onInputChanged: (String) -> Unit,
    onAppendDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearAll: () -> Unit,
    onModeSelected: (CallMode) -> Unit,
    onSelectSim: (String?) -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onRequestPhonePermissions: () -> Unit,
    onCallClick: (CallMode) -> Unit,
    onSelectContact: (DeviceContact) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val uiSound = LocalUiSoundPlayer.current
    val filteredMatches = remember(dialInput, contacts) {
        if (dialInput.isBlank()) {
            contacts.take(8)
        } else {
            val q = dialInput.lowercase()
            contacts.filter {
                it.name.lowercase().contains(q) ||
                    it.phoneNumber.replace(" ", "").contains(q)
            }.take(8)
        }
    }

    val activeSimLabel = remember(availableSims, selectedSimHandleId) {
        val chosen = availableSims.firstOrNull { it.handleId == selectedSimHandleId }
        when {
            chosen != null -> chosen.slotLabel
            availableSims.size > 1 -> "SIM 1/2"
            availableSims.size == 1 -> availableSims.first().slotLabel
            else -> "SIM"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 560.dp)
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Call mode selector + Default Dialer / SIM1-SIM2 Strip + quick contacts
        Column(modifier = Modifier.fillMaxWidth()) {
            CallModeSwitcherBar(
                selectedMode = selectedCallMode,
                onModeSelected = onModeSelected
            )

            // Default Dialer prompt or SIM 1 / SIM 2 strip
            if (!isDefaultDialer) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OceanCard.copy(alpha = 0.8f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhoneAndroid,
                            contentDescription = null,
                            tint = NeonEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Set NovaX SIP as Default Phone App to keep regular calls in-app",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 11.sp,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f),
                            maxLines = 2
                        )
                        TextButton(
                            onClick = onRequestDefaultDialer,
                            modifier = Modifier.testTag("dialer_set_default_phone_button")
                        ) {
                            Text("Set Default", color = NeonEmerald, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }

            if (!hasPhoneStatePermission) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    onClick = onRequestPhonePermissions,
                    shape = RoundedCornerShape(12.dp),
                    color = OceanSurface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.SimCard, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Tap to allow SIM 1 & SIM 2 detection permission",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp,
                            color = ElectricCyan
                        )
                    }
                }
            } else if (availableSims.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    if (availableSims.size > 1) {
                        item {
                            val isAsk = selectedSimHandleId == null
                            SimChip(
                                label = "Ask SIM 1/2",
                                selected = isAsk,
                                color = ElectricCyan,
                                onClick = {
                                    uiSound.playClick()
                                    onSelectSim(null)
                                }
                            )
                        }
                    }
                    items(availableSims, key = { it.handleId }) { sim ->
                        SimChip(
                            label = "${sim.slotLabel}: ${sim.displayName}",
                            selected = selectedSimHandleId == sim.handleId,
                            color = NeonEmerald,
                            onClick = {
                                uiSound.playClick()
                                onSelectSim(sim.handleId)
                            }
                        )
                    }
                }
            }

            if (filteredMatches.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(filteredMatches, key = { it.id }) { contact ->
                        Surface(
                            onClick = {
                                uiSound.playClick()
                                onSelectContact(contact)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = OceanCard.copy(alpha = 0.72f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, OceanBorder.copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(min = 90.dp, max = 140.dp)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = contact.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = contact.phoneNumber,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Number / SIP URI input bar
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            shape = RoundedCornerShape(18.dp),
            color = OceanSurfaceVariant,
            border = androidx.compose.foundation.BorderStroke(1.dp, OceanBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (dialInput.isEmpty()) {
                        Text(
                            text = stringResource(R.string.dialer_hint),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 19.sp,
                            color = TextMuted
                        )
                    }
                    BasicTextField(
                        value = dialInput,
                        onValueChange = onInputChanged,
                        singleLine = true,
                        cursorBrush = SolidColor(ElectricCyan),
                        textStyle = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 23.sp,
                            color = TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dial_number_input")
                    )
                }

                if (dialInput.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = {
                                    uiSound.playClick()
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onBackspace()
                                },
                                onLongClick = {
                                    uiSound.playClick()
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onClearAll()
                                }
                            )
                            .testTag("dial_backspace_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Backspace,
                            contentDescription = "Backspace",
                            tint = TextSecondary
                        )
                    }
                }
            }
        }

        // 3x4 Keypad Grid
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            DIAL_KEYS.chunked(3).forEach { rowKeys ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowKeys.forEach { key ->
                        DialKeyButton(
                            key = key,
                            onTap = {
                                uiSound.playClick()
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAppendDigit(key.digit)
                            },
                            onLongPress = if (key.digit == "0") {
                                {
                                    uiSound.playClick()
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onAppendDigit("+")
                                }
                            } else null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Dual Call Action Row (Primary Call + Instant Alt-Route Switch Button)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isSip = selectedCallMode == CallMode.SIP
            val primaryColor = if (isSip) ElectricCyan else NeonEmerald
            val altMode = if (isSip) CallMode.REGULAR else CallMode.SIP

            Button(
                onClick = {
                    uiSound.playClick()
                    onCallClick(selectedCallMode)
                },
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = primaryColor,
                    contentColor = DeepMidnight
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp)
                    .testTag("dial_primary_call_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isSip) "Call via SIP" else "Call ($activeSimLabel)",
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }

            Surface(
                onClick = {
                    uiSound.playClick()
                    onCallClick(altMode)
                },
                shape = RoundedCornerShape(18.dp),
                color = OceanCard,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (isSip) NeonEmerald.copy(alpha = 0.6f) else ElectricCyan.copy(alpha = 0.6f)
                ),
                modifier = Modifier
                    .height(56.dp)
                    .testTag("dial_alt_call_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isSip) Icons.Rounded.SimCard else Icons.Rounded.Public,
                        contentDescription = if (isSip) "Call via Regular" else "Call via SIP",
                        tint = if (isSip) NeonEmerald else ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isSip) activeSimLabel else "SIP",
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = if (isSip) NeonEmerald else ElectricCyan
                    )
                }
            }
        }
    }
}

@Composable
private fun SimChip(
    label: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) color.copy(alpha = 0.18f) else OceanSurface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) color else OceanBorder
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.SimCard,
                contentDescription = null,
                tint = if (selected) color else TextSecondary,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) color else TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CallModeSwitcherBar(
    selectedMode: CallMode,
    onModeSelected: (CallMode) -> Unit
) {
    val uiSound = LocalUiSoundPlayer.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(OceanSurface)
            .border(1.dp, OceanBorder, RoundedCornerShape(14.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ModePill(
            label = "SIP VoIP",
            icon = Icons.Rounded.Public,
            selected = selectedMode == CallMode.SIP,
            activeColor = ElectricCyan,
            onClick = {
                uiSound.playClick()
                onModeSelected(CallMode.SIP)
            },
            modifier = Modifier
                .weight(1f)
                .testTag("mode_sip_pill")
        )
        IconButton(
            onClick = {
                uiSound.playClick()
                onModeSelected(if (selectedMode == CallMode.SIP) CallMode.REGULAR else CallMode.SIP)
            },
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SwapHoriz,
                contentDescription = "Toggle call mode",
                tint = TextSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
        ModePill(
            label = "Regular SIM",
            icon = Icons.Rounded.SimCard,
            selected = selectedMode == CallMode.REGULAR,
            activeColor = NeonEmerald,
            onClick = {
                uiSound.playClick()
                onModeSelected(CallMode.REGULAR)
            },
            modifier = Modifier
                .weight(1f)
                .testTag("mode_regular_pill")
        )
    }
}

@Composable
private fun ModePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) activeColor.copy(alpha = 0.18f) else Color.Transparent
            )
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) activeColor.copy(alpha = 0.65f) else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) activeColor else TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) activeColor else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialKeyButton(
    key: DialKey,
    onTap: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(OceanCard.copy(alpha = 0.85f), OceanSurfaceVariant.copy(alpha = 0.9f))
                )
            )
            .border(1.dp, OceanBorder.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .testTag("dial_key_${key.digit}"),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = key.digit,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 23.sp,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
            if (key.letters.isNotEmpty()) {
                Text(
                    text = key.letters,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = ElectricCyan.copy(alpha = 0.78f),
                    letterSpacing = 1.sp
                )
            }
        }
    }
}
