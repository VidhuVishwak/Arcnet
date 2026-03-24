package com.example.blemeshemergency

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding

@Composable
fun MainScreen(
    statusText: String,
    username: String,
    messages: List<String>,
    onSendMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    onUsernameChange: (String) -> Unit,
    userCount: Int = 0,
    onAboutRequested: (() -> Unit)? = null,
    onSendLocationHelp: () -> Unit,
    onShowUsers: () -> Unit,
    onOpenLocation: (Double, Double) -> Unit,
    isAdmin: Boolean,
    onAdminAlertSend: (String) -> Unit,
    onPredictDisaster: () -> Unit
) {
    var messageInput by remember { mutableStateOf("") }
    var showClearDialog by remember { mutableStateOf(false) }
    var showUsernameDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showAdminDialog by remember { mutableStateOf(false) }
    var adminMessage by remember {
        mutableStateOf(
            "ADMIN has requested everyone to enable Bluetooth for emergency coordination."
        )
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    LaunchedEffect(Unit) {
        drawerState.close()
    }

    LaunchedEffect(messages.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    val sosRegex = Regex("""SOS-\(([-0-9.]+),([-0-9.]+)\)""")

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = false,
        scrimColor = Color.Black.copy(alpha = 0.5f),
        drawerContent = {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.5f)
            ) {
                DrawerContent(
                    onClearClicked = { showClearDialog = true },
                    onAboutClicked = { showAboutDialog = true },
                    onPredictDisasterClicked = {
                        onPredictDisaster()
                        scope.launch { drawerState.close() }
                    },
                    onClose = { scope.launch { drawerState.close() } }
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF050816))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            TopAppBarWithStatus(
                statusText = statusText,
                username = username,
                userCount = userCount,
                onMenuClicked = { scope.launch { drawerState.open() } },
                onEditUsernameClicked = { showUsernameDialog = true },
                onUsersClicked = { onShowUsers() },
                isAdmin = isAdmin,
                onAdminCommandClicked = {
                    if (isAdmin) {
                        showAdminDialog = true
                    }
                }
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.Bottom
            ) {
                messages.forEach { msg ->
                    val isMe = msg.startsWith("$username -")

                    val match = sosRegex.find(msg)
                    val onClick = if (match != null) {
                        val lat = match.groupValues[1].toDoubleOrNull()
                        val lon = match.groupValues[2].toDoubleOrNull()
                        if (lat != null && lon != null) {
                            { onOpenLocation(lat, lon) }
                        } else null
                    } else null

                    MessageBubble(
                        text = msg,
                        isMe = isMe,
                        onClick = onClick
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                FloatingActionButton(
                    onClick = { onSendLocationHelp() },
                    containerColor = Color(0xFFEF4444),
                    contentColor = Color.White,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = "Send SOS Location",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextField(
                    value = messageInput,
                    onValueChange = { messageInput = it },
                    placeholder = { Text("Type emergency message…") },
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                    shape = RoundedCornerShape(999.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.White.copy(alpha = 0.10f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.06f),
                        cursorColor = Color(0xFF10B981),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedPlaceholderColor = Color(0xFF9CA3AF),
                        unfocusedPlaceholderColor = Color(0xFF9CA3AF)
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                if (messageInput.isNotBlank()) {
                                    onSendMessage(messageInput.trim())
                                    messageInput = ""
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Send,
                                contentDescription = "Send",
                                tint = Color(0xFF10B981)
                            )
                        }
                    }
                )
            }
        }
    }



    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear chat?") },
            text = { Text("This will remove all messages on this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearChat()
                        showClearDialog = false
                    }
                ) {
                    Text("Clear", color = Color(0xFFEF4444))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showUsernameDialog) {
        var tempName by remember { mutableStateOf(username) }

        AlertDialog(
            onDismissRequest = { showUsernameDialog = false },
            title = { Text("Edit username") },
            text = {
                TextField(
                    value = tempName,
                    onValueChange = { tempName = it },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = Color.Black,
                        unfocusedTextColor = Color.Black,
                        cursorColor = Color.Black
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUsernameChange(tempName)
                        showUsernameDialog = false
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUsernameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            confirmButton = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(onClick = { showAboutDialog = false }) {
                        Text("Close")
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.logo),
                        contentDescription = "App Logo",
                        tint = Color.Unspecified,
                        modifier = Modifier
                            .size(80.dp)
                            .padding(bottom = 12.dp)
                    )

                    val isDark = isSystemInDarkTheme()
                    val titleColor = MaterialTheme.colorScheme.onSurface
                    val bodyColor = if (isDark) {
                        Color(0xFFCBD5F5)
                    } else {
                        Color(0xFF111827)
                    }

                    Text(
                        text = "About ARCNET",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )

                    Text(
                        text = "ARCNET is an offline Bluetooth mesh emergency communication system.\n\n" +
                                "It enables message transfer without internet or cellular networks, using BLE multi-hop relaying.\n\n" +
                                "ARCNET is built by:\n\n" +
                                "Gokul K\n" +
                                "Vidhu Vishwak\n" +
                                "Vipul Vijay\n" +
                                "Yadhukrishnan K M\n\n" +
                                "We are committed to making communication more resilient during disasters.",
                        fontSize = 15.sp,
                        color = bodyColor,
                        textAlign = TextAlign.Center,
                        lineHeight = 20.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        )
    }

    if (showAdminDialog && isAdmin) {
        AlertDialog(
            onDismissRequest = { showAdminDialog = false },
            title = { Text("Send admin alert") },
            text = {
                Column {
                    Text(
                        text = "Enter the alert message that all users will see:",
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    TextField(
                        value = adminMessage,
                        onValueChange = { adminMessage = it },
                        singleLine = false
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val msg = adminMessage.trim().ifEmpty {
                            "ADMIN has requested to turn on Bluetooth."
                        }
                        onAdminAlertSend(msg)
                        showAdminDialog = false
                    }
                ) {
                    Text("Send")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAdminDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun TopAppBarWithStatus(
    statusText: String,
    username: String,
    userCount: Int,
    onMenuClicked: () -> Unit,
    onEditUsernameClicked: () -> Unit,
    onUsersClicked: () -> Unit,
    isAdmin: Boolean,
    onAdminCommandClicked: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0B1020))
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)
    ) {

        Box(modifier = Modifier.fillMaxWidth()) {

            IconButton(
                onClick = { onMenuClicked() },
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "Menu",
                    tint = Color.White
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clickable { onUsersClicked() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = "Users",
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$userCount",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = "ARCNET",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(modifier = Modifier.fillMaxWidth()) {

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .clickable { onEditUsernameClicked() }
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Edit username",
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "You: $username",
                    color = Color(0xFF10B981),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = statusText,
                    color = Color(0xFF9CA3AF),
                    fontSize = 12.sp
                )

                if (isAdmin) {
                    Spacer(modifier = Modifier.width(8.dp))
                    FloatingActionButton(
                        onClick = { onAdminCommandClicked() },
                        containerColor = Color(0xFF3B82F6),
                        contentColor = Color.White,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Ask everyone to enable Bluetooth",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DrawerContent(
    onClearClicked: () -> Unit,
    onAboutClicked: () -> Unit,
    onPredictDisasterClicked: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .background(Color(0xFF0B1020))
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = "Menu",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "Predict Disaster",
                color = Color.White,
                fontSize = 18.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clickable {
                        onPredictDisasterClicked()
                        onClose()
                    }
            )

            Text(
                text = "About Us",
                color = Color.White,
                fontSize = 18.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clickable {
                        onAboutClicked()
                        onClose()
                    }
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Clear Chat",
                color = Color(0xFFEF4444),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(vertical = 45.dp)
                    .clickable {
                        onClearClicked()
                        onClose()
                    }
            )
        }
    }
}

@Composable
fun MessageBubble(
    text: String,
    isMe: Boolean,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 260.dp)
                .then(
                    if (onClick != null) {
                        Modifier.clickable { onClick() }
                    } else {
                        Modifier
                    }
                )
                .background(
                    color = if (isMe) Color(0xFF10B981) else Color(0xFF1F2933),
                    shape = RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomEnd = if (isMe) 0.dp else 16.dp,
                        bottomStart = if (isMe) 16.dp else 0.dp
                    )
                )
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                text = text,
                color = if (isMe) Color.Black else Color.White,
                fontSize = 14.sp
            )
        }
    }
}
