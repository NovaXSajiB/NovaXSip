package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.LocalUiSoundPlayer
import com.example.audio.PlaybackState
import com.example.data.local.CallRecordingEntity
import com.example.data.model.CallDirection
import com.example.data.model.CallMode
import com.example.data.model.UnifiedCallLogItem
import com.example.ui.CallLogFilter
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HangupRed
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.OceanBorder
import com.example.ui.theme.OceanCard
import com.example.ui.theme.OceanSurface
import com.example.ui.theme.OceanSurfaceVariant
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CallLogsScreen(
    logs: List<UnifiedCallLogItem>,
    recordings: List<CallRecordingEntity>,
    selectedFilter: CallLogFilter,
    playbackState: PlaybackState,
    hasCallLogPermission: Boolean,
    recordingsFolder: String,
    onSelectFilter: (CallLogFilter) -> Unit,
    onRequestCallLogPermission: () -> Unit,
    onCallBack: (String, CallMode, String?) -> Unit,
    onTogglePlayRecording: (CallRecordingEntity) -> Unit,
    onShareRecording: (CallRecordingEntity) -> Unit,
    onDeleteRecording: (CallRecordingEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiSound = LocalUiSoundPlayer.current
    val filteredLogs = remember(logs, selectedFilter) {
        when (selectedFilter) {
            CallLogFilter.ALL -> logs
            CallLogFilter.SIP_ONLY -> logs.filter { it.callMode == CallMode.SIP }
            CallLogFilter.REGULAR_ONLY -> logs.filter { it.callMode == CallMode.REGULAR }
            CallLogFilter.MISSED -> logs.filter { it.direction == CallDirection.MISSED }
            CallLogFilter.RECORDINGS -> emptyList()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // Filter Chips cleanly separating All / SIP / Regular / Missed / Recordings
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            val filters = listOf(
                CallLogFilter.ALL to "All (${logs.size})",
                CallLogFilter.SIP_ONLY to "SIP Calls (${logs.count { it.callMode == CallMode.SIP }})",
                CallLogFilter.REGULAR_ONLY to "Regular (${logs.count { it.callMode == CallMode.REGULAR }})",
                CallLogFilter.MISSED to "Missed",
                CallLogFilter.RECORDINGS to "Recordings (${recordings.size})"
            )
            items(filters) { (filter, title) ->
                val isSelected = selectedFilter == filter
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        uiSound.playClick()
                        onSelectFilter(filter)
                    },
                    label = { Text(title, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = if (filter == CallLogFilter.REGULAR_ONLY) NeonEmerald.copy(alpha = 0.2f) else ElectricCyan.copy(alpha = 0.2f),
                        selectedLabelColor = if (filter == CallLogFilter.REGULAR_ONLY) NeonEmerald else ElectricCyan,
                        containerColor = OceanSurface,
                        labelColor = TextSecondary
                    ),
                    modifier = Modifier.testTag("log_filter_${filter.name.lowercase()}")
                )
            }
        }

        if (!hasCallLogPermission && selectedFilter != CallLogFilter.RECORDINGS && selectedFilter != CallLogFilter.SIP_ONLY) {
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = OceanCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Allow Call Log access to show your SIM call history separately",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRequestCallLogPermission) {
                        Text("Allow", color = NeonEmerald, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (selectedFilter == CallLogFilter.RECORDINGS) {
            RecordingsListSection(
                recordings = recordings,
                playbackState = playbackState,
                recordingsFolder = recordingsFolder,
                onTogglePlay = onTogglePlayRecording,
                onShare = onShareRecording,
                onDelete = onDeleteRecording
            )
        } else if (filteredLogs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = when (selectedFilter) {
                            CallLogFilter.SIP_ONLY -> "No SIP calls yet"
                            CallLogFilter.REGULAR_ONLY -> "No Regular calls logged yet"
                            CallLogFilter.MISSED -> "No missed calls"
                            else -> "No call history yet"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(filteredLogs, key = { it.id }) { item ->
                    CallLogRowCard(
                        item = item,
                        onCallSip = { onCallBack(item.phoneNumber, CallMode.SIP, item.displayName) },
                        onCallRegular = { onCallBack(item.phoneNumber, CallMode.REGULAR, item.displayName) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CallLogRowCard(
    item: UnifiedCallLogItem,
    onCallSip: () -> Unit,
    onCallRegular: () -> Unit
) {
    val isSip = item.callMode == CallMode.SIP
    val modeColor = if (isSip) ElectricCyan else NeonEmerald
    val dirIcon = when (item.direction) {
        CallDirection.OUTGOING -> Icons.AutoMirrored.Rounded.CallMade
        CallDirection.INCOMING -> Icons.AutoMirrored.Rounded.CallReceived
        CallDirection.MISSED -> Icons.AutoMirrored.Rounded.CallMissed
    }
    val dirTint = when (item.direction) {
        CallDirection.MISSED -> HangupRed
        CallDirection.INCOMING -> NeonEmerald
        CallDirection.OUTGOING -> ElectricCyan
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OceanSurfaceVariant.copy(alpha = 0.85f),
        border = androidx.compose.foundation.BorderStroke(1.dp, OceanBorder.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(dirTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = dirIcon,
                    contentDescription = item.direction.name,
                    tint = dirTint,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.displayName ?: item.phoneNumber,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(modeColor.copy(alpha = 0.18f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (isSip) "SIP" else "SIM",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = modeColor
                        )
                    }
                    if (item.hasRecording) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Recorded",
                            tint = SignalAmber,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                if (item.displayName != null) {
                    Text(
                        text = item.phoneNumber,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Text(
                    text = "${formatTimestamp(item.timestampMillis)} • ${formatDuration(item.durationSeconds)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    color = TextMuted
                )
            }

            IconButton(
                onClick = if (isSip) onCallSip else onCallRegular,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = "Call back",
                    tint = modeColor
                )
            }

            IconButton(
                onClick = if (isSip) onCallRegular else onCallSip,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (isSip) Icons.Rounded.SimCard else Icons.Rounded.Public,
                    contentDescription = if (isSip) "Call via SIM" else "Call via SIP",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun RecordingsListSection(
    recordings: List<CallRecordingEntity>,
    playbackState: PlaybackState,
    recordingsFolder: String,
    onTogglePlay: (CallRecordingEntity) -> Unit,
    onShare: (CallRecordingEntity) -> Unit,
    onDelete: (CallRecordingEntity) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = OceanSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, OceanBorder.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(
                    text = "Saved Locally (Safe App Storage)",
                    style = MaterialTheme.typography.labelLarge,
                    color = NeonEmerald
                )
                Text(
                    text = recordingsFolder,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (recordings.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "No call recordings yet",
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary
                    )
                    Text(
                        text = "Tap Record during any call to save audio safely.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(recordings, key = { it.id }) { rec ->
                    val isCurrent = playbackState.playingRecordingId == rec.id
                    val isPlaying = isCurrent && playbackState.isPlaying
                    val progress = if (isCurrent && playbackState.durationMs > 0) {
                        (playbackState.currentPositionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OceanCard.copy(alpha = 0.85f),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isCurrent) ElectricCyan.copy(alpha = 0.7f) else OceanBorder.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onTogglePlay(rec) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(ElectricCyan.copy(alpha = 0.16f))
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = ElectricCyan
                                    )
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rec.contactName ?: rec.phoneNumber,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${rec.callMode} • ${formatDuration(rec.durationSeconds)} • ${formatBytes(rec.fileSizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NeonEmerald
                                    )
                                    Text(
                                        text = rec.fileName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontSize = 11.sp,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = { onShare(rec) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = "Share recording",
                                        tint = TextSecondary
                                    )
                                }

                                IconButton(
                                    onClick = { onDelete(rec) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "Delete recording",
                                        tint = HangupRed
                                    )
                                }
                            }

                            if (isCurrent) {
                                Spacer(modifier = Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { progress },
                                    color = ElectricCyan,
                                    trackColor = OceanSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTimestamp(millis: Long): String {
    val sdf = SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault())
    return sdf.format(Date(millis))
}

private fun formatDuration(seconds: Int): String {
    if (seconds <= 0) return "00:00"
    val m = seconds / 60
    val s = seconds % 60
    return "%02d:%02d".format(m, s)
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    return "%.1f MB".format(kb / 1024.0)
}
