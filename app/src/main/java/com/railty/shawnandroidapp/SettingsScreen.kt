package com.railty.shawnandroidapp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.railty.shawnandroidapp.ui.theme.Test1Theme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    playbackGainSettings: PlaybackGainSettings,
    onPlaybackGainSettingsChange: (PlaybackGainSettings) -> Unit,
    driveStatus: DriveSyncStatus,
    onDriveConnect: () -> Unit,
    onDriveSyncNow: () -> Unit,
    onDriveDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
    updateStatus: AppUpdateStatus = AppUpdateStatus(),
    onCheckForUpdates: () -> Unit = {},
    onOpenUpdate: (AppReleaseInfo) -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SettingsSection(
            title = "Audio Playback",
            content = {
                PlaybackGainSettingsCard(
                    settings = playbackGainSettings,
                    onSettingsChange = onPlaybackGainSettingsChange,
                )
            },
        )

        SettingsSection(
            title = "Cloud Backup & Sync",
            content = {
                GoogleDriveSyncCard(
                    status = driveStatus,
                    onConnect = onDriveConnect,
                    onSyncNow = onDriveSyncNow,
                    onDisconnect = onDriveDisconnect,
                )
            },
        )

        SettingsSection(
            title = "App Updates",
            content = {
                AppUpdateCard(
                    status = updateStatus,
                    onCheckForUpdates = onCheckForUpdates,
                    onOpenUpdate = onOpenUpdate,
                )
            },
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        content()
    }
}

@Composable
private fun PlaybackGainSettingsCard(
    settings: PlaybackGainSettings,
    onSettingsChange: (PlaybackGainSettings) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_volume_up),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-boost quiet recordings",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Automatically raises soft mic clips without exceeding your limit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.autoBoostEnabled,
                    onCheckedChange = { enabled ->
                        onSettingsChange(settings.copy(autoBoostEnabled = enabled))
                    },
                )
            }

            HorizontalDivider()

            val isAuto = settings.autoBoostEnabled
            val currentValue = if (isAuto) settings.maxAutoBoost else settings.manualGain
            val label = if (isAuto) "Max auto-boost gain" else "Manual playback gain"
            val valueRange = if (isAuto) {
                PlaybackGainSettings.MIN_AUTO_BOOST..PlaybackGainSettings.MAX_AUTO_BOOST
            } else {
                PlaybackGainSettings.MIN_MANUAL_GAIN..PlaybackGainSettings.MAX_MANUAL_GAIN
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = PlaybackSettingsStore.formatGain(currentValue),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                Slider(
                    value = currentValue,
                    onValueChange = { raw ->
                        if (isAuto) {
                            val snapped = raw.roundToInt().toFloat()
                                .coerceIn(
                                    PlaybackGainSettings.MIN_AUTO_BOOST,
                                    PlaybackGainSettings.MAX_AUTO_BOOST,
                                )
                            onSettingsChange(settings.copy(maxAutoBoost = snapped))
                        } else {
                            val snapped = ((raw * 2f).roundToInt() / 2f)
                                .coerceIn(
                                    PlaybackGainSettings.MIN_MANUAL_GAIN,
                                    PlaybackGainSettings.MAX_MANUAL_GAIN,
                                )
                            onSettingsChange(settings.copy(manualGain = snapped))
                        }
                    },
                    valueRange = valueRange,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = PlaybackSettingsStore.formatGain(valueRange.start),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = PlaybackSettingsStore.formatGain(valueRange.endInclusive),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = if (isAuto) {
                        "Used during recording playback. Loud clips stay at 1x while quiet clips boost up to ${PlaybackSettingsStore.formatGain(settings.maxAutoBoost)}."
                    } else {
                        "Applies a fixed ${PlaybackSettingsStore.formatGain(settings.manualGain)} multiplier during recording playback. High values may clip loud audio."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (!settings.isDefault) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = { onSettingsChange(PlaybackGainSettings()) }) {
                        Text("Reset to default")
                    }
                }
            }
        }
    }
}

@Composable
private fun GoogleDriveSyncCard(
    status: DriveSyncStatus,
    onConnect: () -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_cloud),
                    contentDescription = null,
                    tint = when {
                        status.needsReauth -> MaterialTheme.colorScheme.error
                        status.isConnected -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Google Drive Sync",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = when {
                            !status.isConnected -> "Not connected"
                            status.needsReauth -> "Reauthorization needed"
                            status.isSyncing -> "Syncing..."
                            else -> "Connected"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            status.needsReauth -> MaterialTheme.colorScheme.error
                            status.isConnected -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            val subtitle = when {
                !status.isConnected -> "Sign in with Google to auto-upload audio, video, and photo captures to \"${DriveSyncManager.DRIVE_FOLDER_NAME}\" and sync renames or deletes from Drive."
                status.lastSyncEpochMs > 0L -> {
                    val timeLabel = formatSyncTime(status.lastSyncEpochMs)
                    val detail = status.lastMessage?.let { " • $it" }.orEmpty()
                    "Folder: ${DriveSyncManager.DRIVE_FOLDER_NAME}\nLast synced $timeLabel$detail"
                }
                else -> "Folder: ${DriveSyncManager.DRIVE_FOLDER_NAME}"
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (status.lastError != null) {
                Text(
                    text = status.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (!status.isConnected && status.lastMessage != null) {
                Text(
                    text = status.lastMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!status.isConnected) {
                    Button(onClick = onConnect) {
                        Text("Connect Google Drive")
                    }
                } else if (status.needsReauth) {
                    Button(onClick = onConnect) {
                        Text("Reconnect")
                    }
                    OutlinedButton(onClick = onDisconnect) {
                        Text("Disconnect")
                    }
                } else {
                    Button(
                        onClick = onSyncNow,
                        enabled = !status.isSyncing,
                    ) {
                        Text(if (status.isSyncing) "Syncing..." else "Sync Now")
                    }
                    OutlinedButton(
                        onClick = onDisconnect,
                        enabled = !status.isSyncing,
                    ) {
                        Text("Disconnect")
                    }
                }
            }
        }
    }
}

@Composable
private fun AppUpdateCard(
    status: AppUpdateStatus,
    onCheckForUpdates: () -> Unit,
    onOpenUpdate: (AppReleaseInfo) -> Unit,
) {
    val available = status.availableRelease

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_download),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "GitHub Releases",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Installed version: v${status.currentVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (available != null) {
                Text(
                    text = "Version v${available.version} is available to download and install.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else if (status.lastError != null) {
                Text(
                    text = status.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (status.lastMessage != null) {
                val timeSuffix = if (status.lastCheckedEpochMs > 0L) {
                    " • Checked ${formatSyncTime(status.lastCheckedEpochMs)}"
                } else {
                    ""
                }
                Text(
                    text = "${status.lastMessage}$timeSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (available != null) {
                    Button(onClick = { onOpenUpdate(available) }) {
                        Text("Download Update")
                    }
                    OutlinedButton(
                        onClick = onCheckForUpdates,
                        enabled = !status.isChecking,
                    ) {
                        Text(if (status.isChecking) "Checking..." else "Check Again")
                    }
                } else {
                    Button(
                        onClick = onCheckForUpdates,
                        enabled = !status.isChecking,
                    ) {
                        Text(if (status.isChecking) "Checking..." else "Check for Updates")
                    }
                }
            }
        }
    }
}

private fun formatSyncTime(epochMs: Long): String =
    SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date(epochMs))

@Preview(showBackground = true)
@Composable
private fun SettingsScreenDisconnectedPreview() {
    Test1Theme {
        SettingsScreen(
            playbackGainSettings = PlaybackGainSettings(),
            onPlaybackGainSettingsChange = {},
            driveStatus = DriveSyncStatus(),
            onDriveConnect = {},
            onDriveSyncNow = {},
            onDriveDisconnect = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenConnectedManualGainPreview() {
    Test1Theme {
        SettingsScreen(
            playbackGainSettings = PlaybackGainSettings(
                autoBoostEnabled = false,
                manualGain = 4.5f,
            ),
            onPlaybackGainSettingsChange = {},
            driveStatus = DriveSyncStatus(
                isConnected = true,
                lastSyncEpochMs = 1797728000000L,
                lastMessage = "2 uploaded",
            ),
            onDriveConnect = {},
            onDriveSyncNow = {},
            onDriveDisconnect = {},
        )
    }
}
