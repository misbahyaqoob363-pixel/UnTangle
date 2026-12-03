package com.untangle.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.untangle.app.R
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.domain.model.DefaultLenses
import com.untangle.app.domain.model.UserAccount
import com.untangle.app.ui.components.BrutalButton
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalInput
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.theme.TangleTheme

private enum class SettingsSubTab {
    MENU, MY_ANALYSES, EDIT_PROFILE, PRIVACY, ACCOUNT
}

private data class CharacterOption(val id: String, val name: String, val drawableRes: Int?)

private val CARTOON_CHARACTERS = listOf(
    CharacterOption("none", "Initials", null),
    CharacterOption("sparky", "Heart", R.drawable.mascot_light_happy),
    CharacterOption("nova", "Star", R.drawable.mascot_dark_happy),
    CharacterOption("mochi", "Advisor", R.drawable.mascot_light_advisor),
    CharacterOption("boba", "Detective", R.drawable.mascot_dark_magnifier),
    CharacterOption("sunny", "Duo", R.drawable.mascot_duo),
    CharacterOption("coco", "Thinker", R.drawable.mascot_light_thinking),
    CharacterOption("kiwi", "Sage", R.drawable.mascot_dark_advisor),
    CharacterOption("peach", "Warm", R.drawable.mascot_light_welcome)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    user: UserAccount,
    savedAnalyses: List<SavedAnalysisRecord>,
    isDarkMode: Boolean,
    apiBaseUrl: String,
    serverStatus: String?,
    isCheckingServer: Boolean,
    isSyncingHistory: Boolean,
    onSetDarkMode: (Boolean) -> Unit,
    onSaveApiUrl: (String) -> Unit,
    onTestConnection: () -> Unit,
    onSyncHistory: () -> Unit,
    onOpenAnalysis: (SavedAnalysisRecord) -> Unit,
    onDeleteAnalysis: (String) -> Unit,
    onOpenAiChat: () -> Unit,
    onSaveProfile: (name: String, bio: String, userChar: String, themChar: String) -> Unit,
    onSetPrivacyToggles: (localFirst: Boolean?, autoAnonymize: Boolean?) -> Unit,
    onUpdatePassword: (currentPwd: String, newPwd: String, onDone: (String?) -> Unit) -> Unit,
    onClearLocalHistory: () -> Unit,
    onClearServerUploads: () -> Unit,
    onDeleteAccount: () -> Unit,
    onSignOut: () -> Unit
) {
    val colors = TangleTheme.colors
    var activeTab by remember { mutableStateOf(SettingsSubTab.MENU) }
    var urlDraft by remember(apiBaseUrl) { mutableStateOf(apiBaseUrl) }

    // Profile editing state
    var nameDraft by remember(user.name) { mutableStateOf(user.name) }
    var bioDraft by remember(user.bio) { mutableStateOf(user.bio) }
    var userCharDraft by remember(user.userChar) { mutableStateOf(user.userChar) }
    var themCharDraft by remember(user.themChar) { mutableStateOf(user.themChar) }

    // Password change state
    var currPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var confirmNewPwd by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    var pwdErr by remember { mutableStateOf<String?>(null) }

    // Confirmation modals
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showDeleteAccountConfirm by remember { mutableStateOf(false) }

    val activeCharOption = CARTOON_CHARACTERS.firstOrNull { it.id == user.userChar }
    val userInitial = user.name.trim().take(2).uppercase().ifBlank { "U" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (activeTab != SettingsSubTab.MENU) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { activeTab = SettingsSubTab.MENU }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.textPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when (activeTab) {
                            SettingsSubTab.MY_ANALYSES -> "My Analyses (${savedAnalyses.size})"
                            SettingsSubTab.EDIT_PROFILE -> "Edit Profile & Avatars"
                            SettingsSubTab.PRIVACY -> "Privacy & Security"
                            SettingsSubTab.ACCOUNT -> "Account & Server Settings"
                            else -> "Settings"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                }
            }
        }

        when (activeTab) {
            SettingsSubTab.MENU -> {
                // 1. Web-style Profile Hero Card
                item {
                    BrutalCard(backgroundColor = colors.pastelPurple) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(if (activeCharOption?.drawableRes != null) colors.surface else colors.yellow)
                                    .border(2.5.dp, colors.border, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (activeCharOption?.drawableRes != null) {
                                    Image(
                                        painter = painterResource(id = activeCharOption.drawableRes),
                                        contentDescription = activeCharOption.name,
                                        modifier = Modifier.fillMaxSize().padding(6.dp),
                                        contentScale = ContentScale.Fit
                                    )
                                } else {
                                    Text(
                                        text = userInitial,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF0F0E17)
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = user.name,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = user.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                            Spacer(Modifier.height(6.dp))
                            BrutalPill(
                                text = "★ ${user.role}",
                                backgroundColor = colors.surface,
                                contentColor = colors.textPrimary
                            )
                            if (user.bio.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = user.bio,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // 2. Web-style Menu List: My Analyses, AI Chat, Edit Profile, Appearance, Privacy, Account
                item {
                    BrutalCard(backgroundColor = colors.surface, contentPadding = PaddingValues(8.dp)) {
                        SettingsMenuRow(
                            icon = Icons.Rounded.FolderShared,
                            title = "My Analyses",
                            subtitle = "${savedAnalyses.size} saved report(s) · Open or sync from Neon",
                            badgeBg = colors.pastelMint,
                            onClick = { activeTab = SettingsSubTab.MY_ANALYSES }
                        )
                        SettingsMenuRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "AI Chat (Advisor)",
                            subtitle = "Ask context-aware questions grounded in your chats",
                            badgeBg = colors.pastelYellow,
                            onClick = onOpenAiChat
                        )
                        SettingsMenuRow(
                            icon = Icons.Rounded.Edit,
                            title = "Edit Profile & Avatars",
                            subtitle = "Name, bio & companion characters",
                            badgeBg = colors.pastelPink,
                            onClick = { activeTab = SettingsSubTab.EDIT_PROFILE }
                        )
                        SettingsMenuRow(
                            icon = if (isDarkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            title = "Appearance",
                            subtitle = if (isDarkMode) "Dark Mode (Red Devil) — Tap to switch" else "Light Mode (Heart & Star) — Tap to switch",
                            badgeBg = colors.pastelPurple,
                            onClick = { onSetDarkMode(!isDarkMode) }
                        )
                        SettingsMenuRow(
                            icon = Icons.Rounded.Lock,
                            title = "Privacy & Security",
                            subtitle = "Local-first processing, anonymize & password",
                            badgeBg = colors.pastelCyan,
                            onClick = { activeTab = SettingsSubTab.PRIVACY }
                        )
                        SettingsMenuRow(
                            icon = Icons.Rounded.Settings,
                            title = "Account & Server Settings",
                            subtitle = "Server URL, session info & account removal",
                            badgeBg = colors.surfaceElevated,
                            onClick = { activeTab = SettingsSubTab.ACCOUNT }
                        )
                    }
                }

                // 3. Log Out Button
                item {
                    BrutalButton(
                        text = "Log Out",
                        leadingIcon = Icons.AutoMirrored.Rounded.Logout,
                        onClick = { showSignOutConfirm = true },
                        containerColor = colors.coral,
                        contentColor = Color.White
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }

            SettingsSubTab.MY_ANALYSES -> {
                item {
                    BrutalCard(backgroundColor = colors.pastelMint) {
                        Text(
                            text = "Cloud & Local Analyses",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Tap any report below to open its full Dashboard, Flags, Receipts, and AI Advisor chat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        BrutalButton(
                            text = if (isSyncingHistory) "Syncing from Neon..." else "Sync Saved Analyses from Neon",
                            leadingIcon = Icons.Rounded.CloudSync,
                            enabled = !isSyncingHistory,
                            onClick = onSyncHistory,
                            containerColor = colors.purple,
                            contentColor = Color.White
                        )
                    }
                }
                if (savedAnalyses.isEmpty()) {
                    item {
                        BrutalCard(backgroundColor = colors.surface) {
                            Text(
                                text = "No saved analyses yet. Import a WhatsApp chat from Home or tap Sync Saved Analyses above.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary
                            )
                        }
                    }
                } else {
                    items(savedAnalyses, key = { it.id }) { rec ->
                        val lens = DefaultLenses.resolve(rec.relationshipType)
                        BrutalCard(
                            backgroundColor = colors.surface,
                            onClick = { onOpenAnalysis(rec) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BrutalPill(
                                    text = "${lens.emoji} ${lens.shortLabel}",
                                    backgroundColor = colors.pastelYellow,
                                    contentColor = Color(0xFF0F0E17)
                                )
                                BrutalPill(
                                    text = "${rec.healthScore}/100",
                                    backgroundColor = if (rec.healthScore >= 70) colors.pastelMint else colors.pastelPink,
                                    contentColor = Color(0xFF0F0E17)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "${rec.personA} & ${rec.personB}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = rec.headlineVerdict,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BrutalButton(
                                    text = "Open Report",
                                    onClick = { onOpenAnalysis(rec) },
                                    modifier = Modifier.weight(1f),
                                    containerColor = colors.purple,
                                    contentColor = Color.White
                                )
                                BrutalButton(
                                    text = "Delete",
                                    onClick = { onDeleteAnalysis(rec.id) },
                                    modifier = Modifier.weight(0.6f),
                                    containerColor = colors.pastelPink,
                                    contentColor = colors.danger
                                )
                            }
                        }
                    }
                }
            }

            SettingsSubTab.EDIT_PROFILE -> {
                item {
                    BrutalCard(backgroundColor = colors.surface) {
                        Text("Full Name", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
                        Spacer(Modifier.height(4.dp))
                        BrutalInput(
                            value = nameDraft,
                            onValueChange = { nameDraft = it },
                            placeholder = "Full Name"
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("Email Address", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
                        Spacer(Modifier.height(4.dp))
                        BrutalCard(backgroundColor = colors.surfaceElevated, contentPadding = PaddingValues(12.dp)) {
                            Text(text = user.email, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Relationship Focus / Bio", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
                        Spacer(Modifier.height(4.dp))
                        BrutalInput(
                            value = bioDraft,
                            onValueChange = { bioDraft = it },
                            placeholder = "What communication goal are you focusing on?",
                            singleLine = false,
                            minLines = 3
                        )
                        Spacer(Modifier.height(12.dp))
                        Text("Your Character (You)", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
                        Spacer(Modifier.height(6.dp))
                        CharacterPickerRow(
                            selectedId = userCharDraft,
                            onSelect = { userCharDraft = it }
                        )
                        Spacer(Modifier.height(12.dp))
                        Text("Partner Character (Them)", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
                        Spacer(Modifier.height(6.dp))
                        CharacterPickerRow(
                            selectedId = themCharDraft,
                            onSelect = { themCharDraft = it }
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BrutalButton(
                                text = "Cancel",
                                onClick = { activeTab = SettingsSubTab.MENU },
                                modifier = Modifier.weight(1f),
                                containerColor = colors.surfaceElevated,
                                contentColor = colors.textPrimary
                            )
                            BrutalButton(
                                text = "Save Changes",
                                onClick = {
                                    if (nameDraft.isNotBlank()) {
                                        onSaveProfile(nameDraft, bioDraft, userCharDraft, themCharDraft)
                                        activeTab = SettingsSubTab.MENU
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                containerColor = colors.purple,
                                contentColor = Color.White
                            )
                        }
                    }
                }
            }

            SettingsSubTab.PRIVACY -> {
                item {
                    BrutalCard(backgroundColor = colors.surface) {
                        Text("Data & Privacy Controls", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Local-First Processing", fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                Text("Cache & retrieve vectors locally in Room SQLite", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            }
                            Switch(
                                checked = user.localFirstProcessing,
                                onCheckedChange = { onSetPrivacyToggles(it, null) }
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-Anonymize Names", fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                Text("Mask sensitive labels before exporting PDFs", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            }
                            Switch(
                                checked = user.autoAnonymizeNames,
                                onCheckedChange = { onSetPrivacyToggles(null, it) }
                            )
                        }
                    }
                }
                item {
                    BrutalCard(backgroundColor = colors.surface) {
                        Text("Update Password", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Spacer(Modifier.height(10.dp))
                        BrutalInput(
                            value = currPwd,
                            onValueChange = { currPwd = it; pwdErr = null },
                            placeholder = "Current password",
                            visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingContent = {
                                IconButton(onClick = { showPwd = !showPwd }, modifier = Modifier.size(22.dp)) {
                                    Icon(
                                        imageVector = if (showPwd) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle visibility",
                                        tint = colors.textSecondary
                                    )
                                }
                            }
                        )
                        Spacer(Modifier.height(8.dp))
                        BrutalInput(
                            value = newPwd,
                            onValueChange = { newPwd = it; pwdErr = null },
                            placeholder = "New password (8+ chars, number & symbol)",
                            visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation()
                        )
                        Spacer(Modifier.height(8.dp))
                        BrutalInput(
                            value = confirmNewPwd,
                            onValueChange = { confirmNewPwd = it; pwdErr = null },
                            placeholder = "Confirm new password",
                            visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation()
                        )
                        if (!pwdErr.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(text = pwdErr!!, style = MaterialTheme.typography.bodySmall, color = colors.danger, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(12.dp))
                        BrutalButton(
                            text = "Update Password",
                            onClick = {
                                val err = when {
                                    currPwd.isBlank() -> "Current password is required."
                                    newPwd.length < 8 -> "Password must be at least 8 characters."
                                    !newPwd.any { it.isDigit() } -> "Password must include at least 1 number."
                                    !newPwd.any { !it.isLetterOrDigit() && !it.isWhitespace() } -> "Password must include at least 1 special character."
                                    newPwd != confirmNewPwd -> "New passwords do not match."
                                    else -> null
                                }
                                if (err != null) {
                                    pwdErr = err
                                } else {
                                    onUpdatePassword(currPwd, newPwd) { serverErr ->
                                        if (serverErr != null) {
                                            pwdErr = serverErr
                                        } else {
                                            currPwd = ""; newPwd = ""; confirmNewPwd = ""; pwdErr = null
                                        }
                                    }
                                }
                            },
                            containerColor = colors.purple,
                            contentColor = Color.White
                        )
                    }
                }
            }

            SettingsSubTab.ACCOUNT -> {
                item {
                    BrutalCard(backgroundColor = colors.surface) {
                        Text("Account Information", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text("Signed in as: ${user.name}", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                        Text("Email: ${user.email}", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                        Text("Theme: ${if (isDarkMode) "Dark Mode (Red Devil)" else "Light Mode (Heart & Star)"}", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                    }
                }
                item {
                    BrutalCard(backgroundColor = colors.surface) {
                        Text("Backend API Server", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Spacer(Modifier.height(6.dp))
                        BrutalInput(
                            value = urlDraft,
                            onValueChange = { urlDraft = it },
                            placeholder = "https://un-tangle-silk.vercel.app/"
                        )
                        Spacer(Modifier.height(8.dp))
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
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = serverStatus,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = if (serverStatus.startsWith("Connected")) colors.mint else colors.danger
                            )
                        }
                    }
                }
                item {
                    BrutalCard(backgroundColor = colors.pastelPink) {
                        Text("Storage & Danger Zone", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Spacer(Modifier.height(10.dp))
                        BrutalButton(
                            text = "Clear Local History & Advisor Threads",
                            leadingIcon = Icons.Rounded.DeleteForever,
                            onClick = onClearLocalHistory,
                            containerColor = colors.surface,
                            contentColor = colors.danger
                        )
                        Spacer(Modifier.height(8.dp))
                        BrutalButton(
                            text = "Clear Server Uploads & Reports",
                            onClick = onClearServerUploads,
                            containerColor = colors.coral,
                            contentColor = Color.White
                        )
                        Spacer(Modifier.height(8.dp))
                        BrutalButton(
                            text = "Delete Account Permanently",
                            onClick = { showDeleteAccountConfirm = true },
                            containerColor = Color(0xFFB91C1C),
                            contentColor = Color.White
                        )
                    }
                }
            }
        }
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text("Sign Out Confirmation") },
            text = { Text("Are you sure you want to log out of your current session?") },
            confirmButton = {
                TextButton(onClick = {
                    showSignOutConfirm = false
                    onSignOut()
                }) { Text("Sign Out") }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteAccountConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountConfirm = false },
            title = { Text("Permanently Delete Account") },
            text = { Text("This will permanently erase your Neon profile, analyses, and local data. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteAccountConfirm = false
                    onDeleteAccount()
                }) { Text("Delete Account", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeBg: Color,
    onClick: () -> Unit
) {
    val colors = TangleTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(badgeBg)
                .border(2.dp, colors.border, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = Color(0xFF0F0E17), modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.textSecondary
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CharacterPickerRow(
    selectedId: String,
    onSelect: (String) -> Unit
) {
    val colors = TangleTheme.colors
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CARTOON_CHARACTERS.forEach { c ->
            val selected = selectedId == c.id || (selectedId.isBlank() && c.id == "none")
            Column(
                modifier = Modifier
                    .width(66.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) colors.yellow else colors.surfaceElevated)
                    .border(
                        width = if (selected) 2.5.dp else 1.5.dp,
                        color = if (selected) colors.border else colors.border.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable { onSelect(c.id) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.surface)
                        .border(1.5.dp, colors.border, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (c.drawableRes != null) {
                        Image(
                            painter = painterResource(id = c.drawableRes),
                            contentDescription = c.name,
                            modifier = Modifier.fillMaxSize().padding(3.dp),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Text(
                            text = "AA",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.textPrimary
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = c.name,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                    color = if (selected) Color(0xFF0F0E17) else colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
