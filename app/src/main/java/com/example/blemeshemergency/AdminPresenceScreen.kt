package com.example.blemeshemergency
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.dp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AdminPresenceScreen(
    bluetoothOnUsers: List<UserPresence>,
    bluetoothOffUsers: List<UserPresence>,
    onSendSmsToOffline: (List<UserPresence>, String) -> Unit
) {
    var selectedTab by remember { mutableStateOf(1) }

    val currentList =
        if (selectedTab == 0) bluetoothOnUsers else bluetoothOffUsers


    var showSmsDialog by remember { mutableStateOf(false) }
    var smsText by remember {
        mutableStateOf(
            "This is an ARCNET emergency alert. " +
                    "Please enable Bluetooth to receive local mesh messages."
        )
    }

    val avatarColors = listOf(
        Color(0xFFFFC107),
        Color(0xFFF44336),
        Color(0xFF2196F3),
        Color(0xFF8BC34A),
        Color(0xFF00BCD4),
        Color(0xFFE91E63),
    )

    val isOnTab = selectedTab == 0


    val onBg by animateColorAsState(
        targetValue = if (isOnTab)
            Color(0xFF16A34A)
        else
            Color.White.copy(alpha = 0.10f),
        label = "onBg"
    )
    val offBg by animateColorAsState(
        targetValue = if (!isOnTab)
            Color(0xFFEF4444)
        else
            Color.White.copy(alpha = 0.10f),
        label = "offBg"
    )

    val onTextColor by animateColorAsState(
        targetValue = if (isOnTab)
            Color.White
        else
            Color.White.copy(alpha = 0.7f),
        label = "onTextColor"
    )
    val offTextColor by animateColorAsState(
        targetValue = if (!isOnTab)
            Color.White
        else
            Color.White.copy(alpha = 0.7f),
        label = "offTextColor"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050816))
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 45.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Admin Dashboard",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Device Status",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp
            )
        }



        Spacer(modifier = Modifier.height(8.dp))


        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color.White.copy(alpha = 0.16f))
        ) {
            val isOnTab = selectedTab == 0
            val tabWidth = maxWidth / 2

            val thumbOffsetX by animateDpAsState(
                targetValue = if (isOnTab) 0.dp else tabWidth,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "thumbOffset"
            )


            val onThumbColor by animateColorAsState(
                targetValue = Color(0xFF16A34A),
                label = "onThumbColor"
            )
            val offThumbColor by animateColorAsState(
                targetValue = Color(0xFFEF4444),
                label = "offThumbColor"
            )

            val onTextColor by animateColorAsState(
                targetValue = if (isOnTab) Color.White else Color.White.copy(alpha = 0.7f),
                label = "onTextColor"
            )
            val offTextColor by animateColorAsState(
                targetValue = if (!isOnTab) Color.White else Color.White.copy(alpha = 0.7f),
                label = "offTextColor"
            )


            Box(
                modifier = Modifier
                    .offset(x = thumbOffsetX)
                    .width(tabWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(26.dp))
                    .background(if (isOnTab) onThumbColor else offThumbColor)
            )


            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { selectedTab = 0 },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "BT ON",
                        color = onTextColor,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { selectedTab = 1 },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "BT OFF",
                        color = offTextColor,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                }
            }
    }

        Spacer(modifier = Modifier.height(16.dp))


        Text(
            text = "TOTAL : ${currentList.size}",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp
        )

        Spacer(modifier = Modifier.height(16.dp))


        if (!isOnTab) {
            ElevatedButton(
                onClick = { showSmsDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.elevatedButtonColors(
                    containerColor = Color(0xFFFF9800),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(26.dp)
            ) {
                Text(
                    text = "SEND ALERT TO ALL!",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        } else {
            Spacer(modifier = Modifier.height(8.dp))
        }


        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            currentList.forEachIndexed { index, user ->
                val avatarColor = avatarColors[index % avatarColors.size]

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color.White.copy(alpha = 0.08f)
                    ),
                    shape = RoundedCornerShape(22.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = user.name,
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = user.phone ?: "No phone",
                                color = Color(0xFF9CA3AF),
                                fontSize = 14.sp
                            )
                        }

                        RippleStatusDot(isOnline = user.isBluetoothOn)

                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }


    if (showSmsDialog) {
        AlertDialog(
            onDismissRequest = { showSmsDialog = false },
            title = { Text("Message to send") },
            text = {
                Column {
                    Text(
                        text = "Edit the alert message that will be sent.",
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = smsText,
                        onValueChange = { smsText = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 5
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val body = smsText.trim().ifEmpty {
                            "This is an ARCNET emergency alert. Please enable Bluetooth."
                        }

                        onSendSmsToOffline(bluetoothOffUsers, body)
                        showSmsDialog = false
                    }
                ) {
                    Text("Send")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSmsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
@Composable
fun RippleStatusDot(isOnline: Boolean) {
    val color = if (isOnline) Color(0xFF22C55E) else Color(0xFFEF4444)

    val infiniteTransition = rememberInfiniteTransition()
    val rippleAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    val rippleSize by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(
            tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    Box(contentAlignment = Alignment.Center) {


        Box(
            modifier = Modifier
                .size(rippleSize.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = rippleAlpha))
        )


        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}