package com.example.blemeshemergency

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth

@Composable
fun AuthScreen(
    authManager: AuthManager,
    hasAcceptedPrivacy: Boolean,
    onPrivacyAccepted: () -> Unit,
    onAuthenticated: (String?) -> Unit
) {
    var isLogin by remember { mutableStateOf(true) }

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var phoneNumber by remember { mutableStateOf("") }

    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    var privacyAccepted by remember { mutableStateOf(hasAcceptedPrivacy) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    // track wrong-password attempts
    var failedAttempts by remember { mutableStateOf(0) }
    var showResetDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050816)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .padding(16.dp)
                .background(Color(0xFF0B1020), shape = RoundedCornerShape(16.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            Text(
                text = "ARCNET",
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = if (isLogin) "Login to continue" else "Create a new account",
                color = Color(0xFF9CA3AF),
                fontSize = 14.sp
            )

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Login",
                    color = if (isLogin) Color.White else Color(0xFF6B7280),
                    fontWeight = if (isLogin) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .padding(8.dp)
                        .clickable { isLogin = true }
                )
                Text(
                    text = "Sign up",
                    color = if (!isLogin) Color.White else Color(0xFF6B7280),
                    fontWeight = if (!isLogin) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .padding(8.dp)
                        .clickable { isLogin = false }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (!isLogin) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    placeholder = { Text("Display name") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedIndicatorColor = Color(0xFF10B981),
                        unfocusedIndicatorColor = Color(0xFF4B5563),
                        cursorColor = Color(0xFF10B981),
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    )
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = phoneNumber,
                    onValueChange = { phoneNumber = it },
                    placeholder = { Text("Phone number") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedIndicatorColor = Color(0xFF10B981),
                        unfocusedIndicatorColor = Color(0xFF4B5563),
                        cursorColor = Color(0xFF10B981),
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    )
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                placeholder = { Text("Email") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedIndicatorColor = Color(0xFF10B981),
                    unfocusedIndicatorColor = Color(0xFF4B5563),
                    cursorColor = Color(0xFF10B981),
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                placeholder = { Text("Password") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                colors = TextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedIndicatorColor = Color(0xFF10B981),
                    unfocusedIndicatorColor = Color(0xFF4B5563),
                    cursorColor = Color(0xFF10B981),
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent
                )
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (errorText != null) {
                Text(
                    text = errorText ?: "",
                    color = Color(0xFFEF4444),
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            Button(
                onClick = {
                    errorText = null

                    if (email.isBlank() || password.isBlank()) {
                        errorText = "Email and password are required."
                        return@Button
                    }

                    if (!isLogin) {
                        if (!privacyAccepted) {
                            showPrivacyDialog = true
                            return@Button
                        }
                        if (displayName.isBlank() || phoneNumber.isBlank()) {
                            errorText = "All fields are required."
                            return@Button
                        }
                        if (phoneNumber.length < 10) {
                            errorText = "Enter a valid phone number."
                            return@Button
                        }
                    }

                    isLoading = true

                    if (isLogin) {

                        authManager.login(
                            email = email,
                            password = password
                        ) { success, error, isWrongPassword ->
                            if (!success) {
                                isLoading = false

                                if (isWrongPassword) {
                                    failedAttempts += 1
                                    val remaining = 5 - failedAttempts

                                    if (failedAttempts >= 5) {
                                        showResetDialog = true
                                        errorText =
                                            "Too many incorrect password attempts. You can reset your password."
                                    } else {
                                        errorText =
                                            "Incorrect password. Attempts left: $remaining"
                                    }
                                } else {

                                    errorText = error ?: "Login failed."
                                }
                            } else {
                                // success: reset attempts
                                failedAttempts = 0
                                val firebaseUser = authManager.currentUser()
                                val uid = firebaseUser?.uid
                                if (uid == null) {
                                    isLoading = false
                                    onAuthenticated(null)
                                } else {
                                    authManager.loadUserProfile(uid) { profile ->
                                        isLoading = false
                                        val nickname = profile?.displayName
                                        onAuthenticated(nickname)
                                    }
                                }
                            }
                        }
                    } else {
                        // SIGN UP FLOW
                        authManager.signUp(
                            email = email,
                            password = password,
                            displayName = displayName,
                            phone = phoneNumber
                        ) { success, error ->
                            isLoading = false
                            if (!success) {
                                errorText = error ?: "Sign up failed."
                            } else {
                                onAuthenticated(displayName)
                            }
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF10B981),
                    contentColor = Color.Black
                ),
                enabled = !isLoading
            ) {
                Text(
                    text = if (isLogin) "Login" else "Sign Up",
                    fontWeight = FontWeight.Bold
                )
            }

            if (isLoading) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Please wait…",
                    color = Color(0xFF9CA3AF),
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isLogin) {
                TextButton(onClick = { isLogin = false }) {
                    Text(
                        text = "Don't have an account? Sign up",
                        color = Color(0xFF9CA3AF),
                        fontSize = 13.sp
                    )
                }
            } else {
                TextButton(onClick = { isLogin = true }) {
                    Text(
                        text = "Already have an account? Login",
                        color = Color(0xFF9CA3AF),
                        fontSize = 13.sp
                    )
                }
            }
        }
    }

    // Privacy dialog (sign-up only)
    if (showPrivacyDialog && !privacyAccepted && !isLogin) {
        AlertDialog(
            onDismissRequest = {
                showPrivacyDialog = false
            },
            title = { Text("Privacy Notice") },
            text = {
                Text(
                    "To provide reliable offline communication during emergencies, ARCNET requires:\n\n" +
                            "• Bluetooth access for device-to-device mesh\n" +
                            "• Location permission on some devices to scan for BLE\n" +
                            "• Notification access for alerts\n\n" +
                            "We do not store your personal messages or track your precise location.\n\n" +
                            "By selecting \"Accept & Continue\", you agree to these conditions."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onPrivacyAccepted()
                    privacyAccepted = true
                    showPrivacyDialog = false
                }) {
                    Text("Accept & Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }


    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Too many attempts") },
            text = {
                Text(
                    "You’ve entered the wrong password too many times.\n\n" +
                            "Would you like to reset your password via email?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmedEmail = email.trim()
                        if (trimmedEmail.isNotEmpty()) {
                            FirebaseAuth.getInstance()
                                .sendPasswordResetEmail(trimmedEmail)
                            showResetDialog = false
                        }
                    }
                ) {
                    Text("Send reset link")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}