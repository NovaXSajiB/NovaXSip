package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.LocalUiSoundPlayer
import com.example.audio.RecordingState
import com.example.data.model.CallMode
import com.example.ui.ActiveCallUiState
import com.example.ui.theme.DeepMidnight
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HangupRed
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.OceanBorder
import com.example.ui.theme.OceanCard
import com.example.ui.theme.OceanSurface
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ActiveCallScreen(
    activeCall: ActiveCallUiState,
    recordingState: RecordingState,
    onSwitchCallMode: () -> Unit,
    onAnswerIncoming: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleHold: () -> Unit,
    onToggleKeypad: () -> Unit,
    onSendDtmf: (Char) -> Unit,
    onToggleRecord: () -> Unit,
    onHangup: () -> Unit
) {
    BackHandler {
        onHangup()
    }

    val isSip = activeCall.callMode == CallMode.SIP
    val accent = if (isSip) ElectricCyan else NeonEmerald
    val uiSound = LocalUiSoundPlayer.current

    val pulseTransition = rememberInfiniteTransition(label = "rec_pulse")
    val recAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "rec_alpha"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(DeepMidnight, Color(0xFF061B2E), DeepMidnight)
                )
            )
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp)
            .testTag("active_call_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Badges: Active Transport + SIM Label + Recording Status
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accent.copy(alpha = 0.16f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isSip) Icons.Rounded.Public else Icons.Rounded.SimCard,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        val badgeText = if (isSip) {
                            "NOVAX SIP CALL"
                        } else {
                            activeCall.simLabel?.let { "REGULAR • $it" } ?: "REGULAR CARRIER CALL"
                        }
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (recordingState.isRecording) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = HangupRed.copy(alpha = 0.2f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, HangupRed)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FiberManualRecord,
                                contentDescription = null,
                                tint = HangupRed,
                                modifier = Modifier
                                    .size(12.dp)
                                    .alpha(recAlpha)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "REC %02d:%02d".format(
                                    recordingState.elapsedSeconds / 60,
                                    recordingState.elapsedSeconds % 60
                                ),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }

        // Caller Avatar, Name, Number, Timer & Seamless Switch Button
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .clip(CircleShape)
                    .background(OceanCard)
                    .border(2.dp, accent.copy(alpha = 0.7f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(56.dp)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = activeCall.contactName ?: activeCall.targetNumber,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                color = TextPrimary
            )
            if (activeCall.contactName != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = activeCall.targetNumber,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 15.sp,
                    color = TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (activeCall.elapsedSeconds > 0) {
                    "%s • %02d:%02d".format(
                        activeCall.statusLabel,
                        activeCall.elapsedSeconds / 60,
                        activeCall.elapsedSeconds % 60
                    )
                } else {
                    activeCall.statusLabel
                },
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 15.sp,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Seamless Switch Button right on Caller Screen
            if (!activeCall.isIncomingRinging) {
                Button(
                    onClick = {
                        uiSound.playClick()
                        onSwitchCallMode()
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OceanCard,
                        contentColor = if (isSip) NeonEmerald else ElectricCyan
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (isSip) NeonEmerald.copy(alpha = 0.75f) else ElectricCyan.copy(alpha = 0.75f)
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("caller_switch_mode_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isSip) stringResource(R.string.switch_to_regular) else stringResource(R.string.switch_to_sip),
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Optional In-Call DTMF Keypad
        AnimatedVisibility(visible = activeCall.showKeypad) {
            val keys = listOf(
                listOf('1', '2', '3'),
                listOf('4', '5', '6'),
                listOf('7', '8', '9'),
                listOf('*', '0', '#')
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                keys.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { ch ->
                            Surface(
                                onClick = { onSendDtmf(ch) },
                                shape = RoundedCornerShape(12.dp),
                                color = OceanSurface,
                                border = androidx.compose.foundation.BorderStroke(1.dp, OceanBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = ch.toString(),
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 20.sp,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Controls
        if (activeCall.isIncomingRinging) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Button(
                    onClick = onHangup,
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HangupRed,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp)
                ) {
                    Icon(Icons.Rounded.CallEnd, contentDescription = "Decline")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Decline", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }

                Button(
                    onClick = onAnswerIncoming,
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonEmerald,
                        contentColor = DeepMidnight
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp)
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = "Answer")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Answer", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    CallerControlTile(
                        icon = if (activeCall.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        label = if (activeCall.isMuted) "Unmute" else "Mute",
                        active = activeCall.isMuted,
                        activeColor = ElectricCyan,
                        onClick = onToggleMute,
                        tag = "caller_mute_button"
                    )
                    CallerControlTile(
                        icon = Icons.Rounded.Dialpad,
                        label = "Keypad",
                        active = activeCall.showKeypad,
                        activeColor = ElectricCyan,
                        onClick = onToggleKeypad,
                        tag = "caller_keypad_button"
                    )
                    CallerControlTile(
                        icon = Icons.Rounded.VolumeUp,
                        label = "Speaker",
                        active = activeCall.isSpeakerOn,
                        activeColor = NeonEmerald,
                        onClick = onToggleSpeaker,
                        tag = "caller_speaker_button"
                    )
                    if (!isSip && activeCall.hasManagedTelecomCall) {
                        CallerControlTile(
                            icon = if (activeCall.isOnHold) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            label = if (activeCall.isOnHold) "Resume" else "Hold",
                            active = activeCall.isOnHold,
                            activeColor = SignalAmber,
                            onClick = onToggleHold,
                            tag = "caller_hold_button"
                        )
                    }
                    CallerControlTile(
                        icon = if (recordingState.isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                        label = if (recordingState.isRecording) stringResource(R.string.stop_recording) else stringResource(R.string.record_call),
                        active = recordingState.isRecording,
                        activeColor = HangupRed,
                        onClick = onToggleRecord,
                        tag = "caller_record_button"
                    )
                }

                Spacer(modifier = Modifier.height(26.dp))

                Button(
                    onClick = onHangup,
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HangupRed,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(60.dp)
                        .testTag("caller_hangup_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CallEnd,
                        contentDescription = "End Call",
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "End Call",
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun CallerControlTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    tag: String
) {
    val uiSound = LocalUiSoundPlayer.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable {
                uiSound.playClick()
                onClick()
            }
            .padding(4.dp)
            .testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(if (active) activeColor.copy(alpha = 0.22f) else OceanCard)
                .border(
                    width = 1.dp,
                    color = if (active) activeColor else OceanBorder,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeColor else TextPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 11.sp,
            color = if (active) activeColor else TextSecondary,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
        )
    }
}
