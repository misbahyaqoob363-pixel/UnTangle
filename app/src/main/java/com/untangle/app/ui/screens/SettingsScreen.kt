package com.untangle.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.untangle.app.domain.model.UserAccount
import com.untangle.app.ui.components.BrutalButton
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalInput
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    user: UserAccount,
    isDarkMode: Boolean,
    apiBaseUrl: String,
    serverStatus: String?,
    isCheckingServer: Boolean,
    onSetDarkMode: (Boolean) -> Unit,
    onSaveApiUrl: (String) -> Unit,
    onTestConnection: () -> Unit,
    onClearLocalHistory: () -> Unit,
    onClearServerUploads: () -> Unit,
    onSignOut: () -> Unit
) {
    val colors = TangleTheme.colors
    var urlDraft by remember(apiBaseUrl) { mutableStateOf(apiBaseUrl) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            BrutalCard(backgroundColor = colors.pastelPurple) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ThemeMascot(role = MascotRole.HAPPY, size = 72.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = user.name, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                        Text(text = user.email, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                    }
                }
            }
        }

        // Theme Switcher
        item {
            BrutalCard(backgroundColor = colors.surface) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isDarkMode) "Dark Mode (Red Devil)" else "Light Mode (Star & Heart)",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Switches Neo-Brutalist palette & 3D mascots",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                    Switch(
                        checked = isDarkMode,
                        onCheckedChange = onSetDarkMode
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrutalButton(
                        text = "Light Cream",
                        leadingIcon = Icons.Rounded.LightMode,
                        onClick = { onSetDarkMode(false) },
                        modifier = Modifier.weight(1f),
                        containerColor = colors.pastelYellow,
                        contentColor = Color(0xFF0F0E17)
                    )
                    BrutalButton(
                        text = "Warm Dark",
                        leadingIcon = Icons.Rounded.DarkMode,
                        onClick = { onSetDarkMode(true) },
                        modifier = Modifier.weight(1f),
                        containerColor = Color(0xFF211B2B),
                        contentColor = Color.White
                    )
                }
            }
        }

        // Backend Server Config
        item {
            BrutalCard(backgroundColor = colors.surface) {
                Text(
                    text = "Tangle Backend API URL",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Default for Android Emulator: http://10.0.2.2:8000/",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                BrutalInput(
                    value = urlDraft,
                    onValueChange = { urlDraft = it },
                    placeholder = "http://10.0.2.2:8000/"
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BrutalPill(
                        text = "Emulator (10.0.2.2)",
                        backgroundColor = colors.pastelYellow,
                        onClick = { urlDraft = "http://10.0.2.2:8000/" }
                    )
                    BrutalPill(
                        text = "Localhost (adb reverse)",
                        backgroundColor = colors.pastelCyan,
                        onClick = { urlDraft = "http://127.0.0.1:8000/" }
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BrutalButton(
                        text = "Save URL",
                        onClick = { onSaveApiUrl(urlDraft) },
                        modifier = Modifier.weight(1f),
                        containerColor = colors.purple,
                        contentColor = Color.White
                    )
                    BrutalButton(
                        text = if (isCheckingServer) "Checking..." else "Test Server",
                        leadingIcon = Icons.Rounded.CheckCircle,
                        onClick = {
                            onSaveApiUrl(urlDraft)
                            onTestConnection()
                        },
                        modifier = Modifier.weight(1f),
                        containerColor = colors.mint,
                        contentColor = Color(0xFF0F0E17)
                    )
                }
                if (!serverStatus.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = serverStatus,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (serverStatus.startsWith("Connected")) colors.mint else colors.danger
                    )
                }
            }
        }

        // Data Management
        item {
            BrutalCard(backgroundColor = colors.pastelPink) {
                Text(
                    text = "Storage & Privacy Controls",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))
                BrutalButton(
                    text = "Clear Local History & Advisor Threads",
                    leadingIcon = Icons.Rounded.DeleteForever,
                    onClick = onClearLocalHistory,
                    containerColor = colors.surface,
                    contentColor = colors.danger
                )
                Spacer(modifier = Modifier.height(8.dp))
                BrutalButton(
                    text = "Clear Server Uploads & Reports",
                    onClick = onClearServerUploads,
                    containerColor = colors.coral,
                    contentColor = Color.White
                )
                Spacer(modifier = Modifier.height(8.dp))
                BrutalButton(
                    text = "Sign Out",
                    leadingIcon = Icons.AutoMirrored.Rounded.Logout,
                    onClick = onSignOut,
                    containerColor = colors.yellow,
                    contentColor = Color(0xFF0F0E17)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
