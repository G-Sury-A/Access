package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.cloud.GoogleAuthManager
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState
import com.example.viewmodel.SyncStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CloudSyncSheetContent(
    state: AccessUiState,
    onSignedIn: () -> Unit,
    onSignedOut: () -> Unit,
    onTriggerSync: () -> Unit
) {
    val colors = AccessTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    val fmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }
    val lastSyncLabel = if (state.prefs.lastCloudSyncMs > 0L) {
        fmt.format(Date(state.prefs.lastCloudSyncMs))
    } else {
        "Not synced yet"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column {
            Text(
                text = "Storage & Cloud Sync",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.espresso
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Local on-device Room storage is primary. Optionally sign in with Google to back up your streaks, Time Vault, and schedules to Firestore.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.taupe
            )
        }

        // Primary Local Storage Status Card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(colors.softSurface)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.card),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Storage,
                    contentDescription = "Local Room storage",
                    tint = colors.sage,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = "Local SQLite Primary",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.espresso
                )
                Text(
                    text = "ACTIVE • OFFLINE-FIRST ON THIS DEVICE",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.sage
                )
            }
        }

        // Optional Google Cloud Sync Section
        if (state.cloudUid == null) {
            if (authError != null) {
                Text(
                    text = authError ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.terracotta
                )
            }

            Surface(
                onClick = {
                    isSigningIn = true
                    authError = null
                    GoogleAuthManager.signInWithGoogleInteractive(
                        context = context,
                        scope = scope,
                        onSuccess = {
                            isSigningIn = false
                            onSignedIn()
                        },
                        onCancelled = {
                            isSigningIn = false
                        },
                        onError = { msg ->
                            isSigningIn = false
                            authError = msg
                        }
                    )
                },
                enabled = !isSigningIn,
                shape = RoundedCornerShape(999.dp),
                color = colors.matteBlack,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("google_sign_in_button")
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSigningIn) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = colors.onMatteBlack,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = "Sign in with Google",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onMatteBlack
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.softSurface)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.terracotta.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = "Google Cloud Sync active",
                        tint = colors.terracotta,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.cloudUserName ?: state.cloudUserEmail ?: "Google Account",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso
                    )
                    Text(
                        text = "LAST SYNC • $lastSyncLabel",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
            }

            if (state.syncStatus is SyncStatus.Error) {
                Text(
                    text = state.syncStatus.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.terracotta
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onTriggerSync,
                    enabled = state.syncStatus !is SyncStatus.Syncing,
                    shape = RoundedCornerShape(999.dp),
                    color = colors.terracotta,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sync_now_button")
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 15.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.syncStatus is SyncStatus.Syncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = colors.onTerracotta,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CloudSync,
                                contentDescription = "Sync now",
                                tint = colors.onTerracotta,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = "Sync Now",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.onTerracotta
                            )
                        }
                    }
                }

                Surface(
                    onClick = {
                        GoogleAuthManager.signOut(
                            context = context,
                            scope = scope,
                            onComplete = onSignedOut
                        )
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = colors.softSurface,
                    modifier = Modifier
                        .weight(0.7f)
                        .testTag("sign_out_button")
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 15.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Sign Out",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.espresso
                        )
                    }
                }
            }
        }
    }
}
