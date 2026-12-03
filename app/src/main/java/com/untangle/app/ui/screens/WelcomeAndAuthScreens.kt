package com.untangle.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.untangle.app.ui.components.BrutalButton
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalIconButton
import com.untangle.app.ui.components.BrutalInput
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

@Composable
fun WelcomeScreen(
    isDarkMode: Boolean,
    onToggleTheme: () -> Unit,
    onGetStarted: () -> Unit
) {
    val colors = TangleTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrutalPill(
                text = "⚡ UNTANGLE • TANGLE LAB",
                backgroundColor = colors.yellow,
                tiltDegrees = -2f
            )
            BrutalIconButton(
                icon = if (isDarkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                contentDescription = "Toggle theme",
                onClick = onToggleTheme,
                backgroundColor = colors.pastelYellow,
                tint = if (isDarkMode) colors.yellow else Color(0xFF0F0E17)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ThemeMascot(
                role = MascotRole.WELCOME,
                size = 190.dp,
                bounce = true
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Understand your connection",
                style = MaterialTheme.typography.displayLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "We read the chat receipts so your group chat doesn't have to.",
                style = MaterialTheme.typography.titleMedium,
                color = colors.purple,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Context-aware behavioral insights, protective-tone fairness, and verified receipts directly from your WhatsApp exports.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BrutalButton(
                text = "Start Analyzing →",
                onClick = onGetStarted,
                containerColor = colors.purple,
                contentColor = Color.White
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Strictly Private • On-Device Preview + AI Engine",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }
    }
}

@Composable
fun AuthScreen(
    isDarkMode: Boolean,
    isLoading: Boolean = false,
    serverError: String? = null,
    onToggleTheme: () -> Unit,
    onClearServerError: () -> Unit = {},
    onAuthSubmit: (isSignUp: Boolean, name: String, email: String, password: String) -> Unit
) {
    val colors = TangleTheme.colors
    var isSignUp by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var emailError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }

    fun validateSignUpPassword(pw: String): String? {
        if (pw.length < 8) return "Password must be at least 8 characters"
        if (!pw.any { it.isDigit() }) return "Password must include at least 1 number"
        if (!pw.any { !it.isLetterOrDigit() && !it.isWhitespace() }) {
            return "Password must include at least 1 special character (!@#\$...)"
        }
        return null
    }

    fun submit() {
        nameError = if (isSignUp && name.trim().length < 2) "Enter at least 2 characters" else null
        emailError = if (!Regex("""^[^\s@]+@[^\s@]+\.[^\s@]+$""").matches(email.trim())) "Enter a valid email" else null
        passwordError = if (isSignUp) {
            validateSignUpPassword(password)
        } else if (password.length < 6) {
            "Password must be at least 6 characters"
        } else {
            null
        }
        if (nameError == null && emailError == null && passwordError == null) {
            val resolvedName = if (isSignUp) name.trim() else email.substringBefore("@").replaceFirstChar { it.uppercase() }
            onAuthSubmit(isSignUp, resolvedName, email.trim(), password)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrutalPill(
                text = "💥 TANGLE",
                backgroundColor = colors.surface,
                contentColor = colors.textPrimary
            )
            BrutalIconButton(
                icon = if (isDarkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                contentDescription = "Toggle theme",
                onClick = onToggleTheme,
                backgroundColor = colors.pastelYellow,
                tint = if (isDarkMode) colors.yellow else Color(0xFF0F0E17)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        ThemeMascot(
            role = if (isSignUp) MascotRole.SIGNUP else MascotRole.SIGNIN,
            size = 128.dp
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = if (isSignUp) "Let's get started!" else "Welcome back!",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.textPrimary
        )
        Text(
            text = if (isSignUp) "Create your private workspace" else "Sign in to view saved insights",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Compact Sign In / Sign Up switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(999.dp))
                .background(colors.surface)
                .border(2.dp, colors.border, RoundedCornerShape(999.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(false to "Sign In", true to "Sign Up").forEach { (tabSignUp, label) ->
                val active = isSignUp == tabSignUp
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (active) colors.yellow else Color.Transparent)
                        .then(if (active) Modifier.border(2.dp, colors.border, RoundedCornerShape(999.dp)) else Modifier)
                        .clickable {
                            isSignUp = tabSignUp
                            nameError = null; emailError = null; passwordError = null
                            onClearServerError()
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        color = if (active) Color(0xFF0F0E17) else colors.textSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        BrutalCard(
            backgroundColor = colors.surface,
            contentPadding = PaddingValues(14.dp)
        ) {
            if (isSignUp) {
                BrutalInput(
                    value = name,
                    onValueChange = { name = it; nameError = null },
                    placeholder = "Full Name",
                    leadingIcon = Icons.Rounded.Person,
                    errorText = nameError
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            BrutalInput(
                value = email,
                onValueChange = { email = it; emailError = null },
                placeholder = "Email Address",
                leadingIcon = Icons.Rounded.Email,
                errorText = emailError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
            )

            Spacer(modifier = Modifier.height(10.dp))

            BrutalInput(
                value = password,
                onValueChange = { password = it; passwordError = null },
                placeholder = if (isSignUp) "Password (8+ chars, number & symbol)" else "Password",
                leadingIcon = Icons.Rounded.Lock,
                errorText = passwordError,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingContent = {
                    IconButton(
                        onClick = { showPassword = !showPassword },
                        modifier = Modifier.size(22.dp)
                    ) {
                        Icon(
                            imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "Toggle password",
                            tint = colors.textSecondary
                        )
                    }
                }
            )

            if (isSignUp) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Must be 8+ characters including at least 1 number and 1 special character.",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }

            if (!serverError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = serverError,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.danger
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            BrutalButton(
                text = when {
                    isLoading && isSignUp -> "Creating Account..."
                    isLoading -> "Signing In..."
                    isSignUp -> "Create Account →"
                    else -> "Sign In →"
                },
                enabled = !isLoading,
                onClick = ::submit,
                containerColor = colors.purple,
                contentColor = Color.White
            )
        }
    }
}
