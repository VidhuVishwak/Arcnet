package com.example.blemeshemergency

import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

import android.Manifest
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog as M3AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.blemeshemergency.mesh.ArcnetMeshController
import com.example.blemeshemergency.mesh.MeshStatus
import com.example.blemeshemergency.ui.theme.BleMeshEmergencyTheme
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

data class UserPresence(
    val uid: String,
    val name: String,
    val phone: String?,
    val isBluetoothOn: Boolean
)

class MainActivity : ComponentActivity() {

    companion object {
        private const val ADMIN_CHANNEL_ID = "arcnet_admin_alerts"

        const val EXTRA_LAUNCH_BT_PROMPT = "launch_bt_prompt"

        private const val ADMIN_NOTIFICATION_ID = 1002
        private const val ADMIN_NOTIFICATION_REQUEST_CODE = 1001
        private const val EXTRA_FROM_ADMIN_NOTIFICATION = "from_admin_notification"


        private const val ADMIN_EMAIL = "admin@gmail.com"
    }

    private val authManager = AuthManager()

    private lateinit var meshController: ArcnetMeshController

    private val messagesState = mutableStateListOf<String>()
    private val usernameState = mutableStateOf("")
    private val discoveredUsers = mutableStateListOf<String>()

    private var locationManager: LocationManager? = null
    private var latestStatusCallback: ((String) -> Unit)? = null
    private var bluetoothAdapter: BluetoothAdapter? = null

    private lateinit var permissionLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var enableBluetoothLauncher: ActivityResultLauncher<Intent>

    private var isInForeground: Boolean = false


    private var btStateReceiverRegistered = false
    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                Log.d("Presence", "Bluetooth state changed, updating presence")
                updateBluetoothPresence()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)


        handleAdminNotificationIntent(intent)

        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        meshController = ArcnetMeshController.getInstance(applicationContext)


        messagesState.addAll(loadMessagesFromStorage())
        usernameState.value = loadUsernameFromStorage()
        meshController.setNickname(usernameState.value)

        setupPermissionLauncher()
        setupEnableBluetoothLauncher()


        if (intent?.getBooleanExtra(EXTRA_LAUNCH_BT_PROMPT, false) == true) {
            askUserToEnableBluetooth()
        }

        if (!BatteryOptHelper.isIgnoringBatteryOptimizations(this)) {
            showBatteryOptimizationDialog()
        }

        setupAdminCommandListener()
        scheduleWeatherAlerts()


        registerBluetoothStateReceiver()

        enableEdgeToEdge()

        setContent {
            BleMeshEmergencyTheme {

                var isAuthenticated by remember { mutableStateOf(authManager.currentUser() != null) }

                if (!isAuthenticated) {

                    AuthScreen(
                        authManager = authManager,
                        hasAcceptedPrivacy = hasAcceptedPrivacy(),
                        onPrivacyAccepted = { setPrivacyAccepted() },
                        onAuthenticated = { maybeDisplayName ->
                            if (!maybeDisplayName.isNullOrBlank()) {
                                usernameState.value = maybeDisplayName
                                saveUsernameToStorage(maybeDisplayName)
                                meshController.setNickname(maybeDisplayName)
                            }
                            isAuthenticated = true
                        }
                    )
                } else {

                    val currentUser = authManager.currentUser()
                    val isAdmin =
                        currentUser?.email?.equals(ADMIN_EMAIL, ignoreCase = true) == true


                    val allUsers = remember { mutableStateListOf<UserPresence>() }

                    LaunchedEffect(isAdmin) {
                        if (!isAdmin) return@LaunchedEffect

                        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()

                        db.collection("users")
                            .addSnapshotListener { snap, e ->
                                if (e != null || snap == null) {
                                    Log.e("AdminPresence", "Error loading users", e)
                                    return@addSnapshotListener
                                }

                                val tempMap = mutableMapOf<String, UserPresence>()

                                for (doc in snap.documents) {
                                    val isActive = doc.getBoolean("accountActive") ?: true
                                    if (!isActive) continue

                                    val uid = doc.id
                                    val name = doc.getString("displayName")
                                        ?: doc.getString("email")
                                        ?: "Unknown"
                                    val phone = doc.getString("phone")
                                    val isBtOn = doc.getBoolean("isBluetoothOn") ?: false

                                    tempMap[uid] = UserPresence(
                                        uid = uid,
                                        name = name,
                                        phone = phone,
                                        isBluetoothOn = isBtOn
                                    )
                                }

                                allUsers.clear()
                                allUsers.addAll(tempMap.values)
                            }
                    }


                    val bluetoothOnUsers = allUsers.filter { it.isBluetoothOn }
                    val bluetoothOffUsers = allUsers.filter { !it.isBluetoothOn }

                    var statusText by remember { mutableStateOf("Checking permissions…") }
                    var showSplash by remember { mutableStateOf(true) }

                    val username by usernameState


                    var adminAlertDialogVisible by remember { mutableStateOf(false) }
                    var adminAlertText by remember {
                        mutableStateOf(
                            "ADMIN has requested everyone to enable Bluetooth for emergency coordination."
                        )
                    }


                    val pagerState = rememberPagerState(
                        initialPage = 0,
                        pageCount = { 3 }
                    )
                    val pagerScope = rememberCoroutineScope()


                    LaunchedEffect("permissions") {
                        checkAndRequestPermissions { statusText = it }
                    }


                    LaunchedEffect(meshController) {
                        meshController.status.collectLatest { status ->
                            statusText = when (status) {
                                MeshStatus.Idle -> "Mesh idle"
                                MeshStatus.Starting -> "Starting mesh…"
                                MeshStatus.Running -> "Connected to mesh"
                                MeshStatus.Stopping -> "Stopping mesh…"
                                MeshStatus.Stopped -> "Mesh stopped"
                            }
                        }
                    }


                    LaunchedEffect(meshController) {
                        meshController.incomingMessages.collectLatest { msg ->
                            val time = currentTimeString()
                            messagesState.add("${msg.senderName} - $time : ${msg.content}")
                            saveMessagesToStorage()
                        }
                    }


                    LaunchedEffect(meshController) {
                        meshController.peers.collectLatest { peers ->
                            discoveredUsers.clear()
                            discoveredUsers.addAll(peers.map { it.take(8) })
                        }
                    }

                    if (showSplash) {
                        SplashScreen(onFinish = { showSplash = false })
                    } else {
                        Surface(color = Color(0xFF050816)) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                HorizontalPager(
                                    state = pagerState,
                                    modifier = Modifier.fillMaxSize()
                                ) { page ->
                                    when (page) {
                                        0 -> MainScreen(
                                            statusText = statusText,
                                            username = username,
                                            messages = messagesState,
                                            onSendMessage = { userMsg ->
                                                val text = userMsg.trim()
                                                if (text.isEmpty()) return@MainScreen

                                                messagesState.add(
                                                    "${usernameState.value} - ${
                                                        currentTimeString()
                                                    } : $text"
                                                )
                                                saveMessagesToStorage()
                                                meshController.sendBroadcast(text)
                                            },
                                            onClearChat = {
                                                messagesState.clear()
                                                saveMessagesToStorage()
                                            },
                                            onUsernameChange = { newName ->
                                                val clean = newName.trim()
                                                if (clean.isNotEmpty()) {
                                                    usernameState.value = clean
                                                    saveUsernameToStorage(clean)
                                                    meshController.setNickname(clean)
                                                }
                                            },
                                            userCount = discoveredUsers.size,
                                            onSendLocationHelp = { sendSOSLocation() },
                                            onShowUsers = {
                                                pagerScope.launch {
                                                    pagerState.animateScrollToPage(1)
                                                }
                                            },
                                            onOpenLocation = { lat, lon ->
                                                openLocationInMaps(lat, lon)
                                            },
                                            isAdmin = isAdmin,
                                            onAdminAlertSend = { message ->
                                                if (isAdmin) {
                                                    sendAdminCommand(message)
                                                }
                                            },
                                            onPredictDisaster = {
                                                predictDisasterFromDrawer()
                                            }
                                        )

                                        1 -> UserListScreen(discoveredUsers)

                                        2 -> {
                                            if (isAdmin) {
                                                AdminPresenceScreen(
                                                    bluetoothOnUsers = bluetoothOnUsers,
                                                    bluetoothOffUsers = bluetoothOffUsers,
                                                    onSendSmsToOffline = { offlineUsers, message ->
                                                        sendSmsToOfflineUsers(
                                                            offlineUsers,
                                                            message
                                                        )
                                                    }
                                                )
                                            } else {
                                                NonAdminInfoScreen()
                                            }
                                        }
                                    }
                                }


                                if (adminAlertDialogVisible && isAdmin) {
                                    M3AlertDialog(
                                        onDismissRequest = {
                                            adminAlertDialogVisible = false
                                        },
                                        title = {
                                            Text("Send admin alert")
                                        },
                                        text = {
                                            Column {
                                                Text(
                                                    text = "Enter the alert message that all users will see:",
                                                    color = Color.White
                                                )
                                                Spacer(modifier = Modifier.height(8.dp))
                                                TextField(
                                                    value = adminAlertText,
                                                    onValueChange = { adminAlertText = it },
                                                    singleLine = false
                                                )
                                            }
                                        },
                                        confirmButton = {
                                            TextButton(
                                                onClick = {
                                                    val msg =
                                                        adminAlertText.trim()
                                                            .ifEmpty {
                                                                "ADMIN has requested to turn on Bluetooth."
                                                            }
                                                    sendAdminCommand(msg)
                                                    adminAlertDialogVisible = false
                                                }
                                            ) {
                                                Text("Send")
                                            }
                                        },
                                        dismissButton = {
                                            TextButton(
                                                onClick = {
                                                    adminAlertDialogVisible = false
                                                }
                                            ) {
                                                Text("Cancel")
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }



    private fun predictDisasterFromDrawer() {
        buildLocationForPrediction(
            onResult = { lat, lon ->
                callWeatherPrediction(lat, lon)
            },
            onError = { msg ->
                AlertDialog.Builder(this)
                    .setTitle("Location Error")
                    .setMessage(msg)
                    .setPositiveButton("OK", null)
                    .show()
            }
        )
    }

    private fun callWeatherPrediction(lat: Double, lon: Double) {
        val request = WeatherRequest(latitude = lat, longitude = lon)

        lifecycleScope.launch {
            try {
                val response = RetrofitClient.instance.getDisasterPrediction(request)
                showWeatherAlert(response, null)
            } catch (e: Exception) {
                Log.e("WeatherAPI", "Error calling prediction API", e)
                showWeatherAlert(null, e)
            }
        }
    }


    private fun formatPercent(score: Double?): String? {
        if (score == null) return null
        val value = if (score <= 1.0) score * 100.0 else score
        return String.format(Locale.US, "%.0f%%", value)
    }

    private fun showWeatherAlert(
        response: WeatherResponse?,
        error: Throwable? = null
    ) {
        val message = if (response == null || error != null) {
            "Could not get prediction.\n\n" +
                    "Reason: ${error?.localizedMessage ?: "Unknown error"}"
        } else {
            val overallLevel = response.combinedRisk?.level ?: "Unknown"
            val overallPct = formatPercent(response.combinedRisk?.score)

            val floodLevel = response.floodRisk?.level ?: "Unknown"
            val floodPct = formatPercent(response.floodRisk?.score)

            val cycloneLevel = response.cycloneRisk?.level ?: "Unknown"
            val cyclonePct = formatPercent(response.cycloneRisk?.score)

            val recs = response.recommendations
                ?.take(3)
                ?.joinToString(separator = "\n• ", prefix = "• ")
                ?: "No recommendations available."

            "Overall risk: $overallLevel${overallPct?.let { " ($it)" } ?: ""}\n" +
                    "Flood risk:   $floodLevel${floodPct?.let { " ($it)" } ?: ""}\n" +
                    "Cyclone risk: $cycloneLevel${cyclonePct?.let { " ($it)" } ?: ""}\n\n" +
                    "Recommendations:\n$recs"
        }

        AlertDialog.Builder(this)
            .setTitle("Disaster Prediction")
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }



    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAdminNotificationIntent(intent)

        if (intent.getBooleanExtra(EXTRA_LAUNCH_BT_PROMPT, false)) {
            askUserToEnableBluetooth()
        }
    }

    private fun handleAdminNotificationIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_FROM_ADMIN_NOTIFICATION, false) == true) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.cancel(ADMIN_NOTIFICATION_ID)
        }
    }

    override fun onStart() {
        super.onStart()
        isInForeground = true
        updateBluetoothPresence()
    }

    override fun onStop() {
        super.onStop()
        isInForeground = false
        updateBluetoothPresence()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::meshController.isInitialized) {
            meshController.stop()
        }
        unregisterBluetoothStateReceiver()
    }



    private fun registerBluetoothStateReceiver() {
        if (btStateReceiverRegistered) return
        try {
            val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
            registerReceiver(bluetoothStateReceiver, filter)
            btStateReceiverRegistered = true
        } catch (e: Exception) {
            Log.e("Presence", "Failed to register BT state receiver", e)
        }
    }

    private fun unregisterBluetoothStateReceiver() {
        if (!btStateReceiverRegistered) return
        try {
            unregisterReceiver(bluetoothStateReceiver)
        } catch (e: Exception) {
            Log.e("Presence", "Failed to unregister BT state receiver", e)
        } finally {
            btStateReceiverRegistered = false
        }
    }



    private fun setupAdminCommandListener() {
        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()

        db.collection("adminCommands")
            .document("global")
            .addSnapshotListener { snapshot, e ->
                if (e != null) {
                    Log.e("ARCNET_ADMIN", "Firestore listener error", e)
                    return@addSnapshotListener
                }

                if (snapshot == null || !snapshot.exists()) return@addSnapshotListener

                val command = snapshot.getString("command")
                val message =
                    snapshot.getString("message")
                        ?: "ADMIN has requested to turn on Bluetooth."

                Log.d(
                    "ARCNET_ADMIN",
                    "Snapshot update, command = $command, message = $message"
                )

                if (command == "TURN_ON_BLUETOOTH") {

                    val current = authManager.currentUser()
                    val isAdminUser =
                        current?.email?.equals(ADMIN_EMAIL, ignoreCase = true) == true
                    if (isAdminUser) return@addSnapshotListener

                    runOnUiThread {
                        if (isInForeground) {
                            latestStatusCallback?.invoke(message)
                            askUserToEnableBluetooth()
                        } else {
                            showAdminBluetoothNotification(message)
                        }
                    }
                }
            }
    }

    private fun sendAdminCommand(message: String) {
        val safeMessage = message.ifBlank { "ADMIN has requested to turn on Bluetooth." }

        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
        val payload = mapOf(
            "command" to "TURN_ON_BLUETOOTH",
            "message" to safeMessage,
            "nonce" to System.currentTimeMillis()
        )
        db.collection("adminCommands").document("global").set(payload)

        val logEntry = mapOf(
            "adminName" to usernameState.value,
            "command" to "TURN_ON_BLUETOOTH",
            "message" to safeMessage,
            "createdAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
        )
        db.collection("adminLogs").add(logEntry)
    }

    private fun showAdminBluetoothNotification(message: String) {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (mgr.getNotificationChannel(ADMIN_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    ADMIN_CHANNEL_ID,
                    "ARCNET Admin Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Notifications when admin requests Bluetooth to be turned on"
                }
                mgr.createNotificationChannel(channel)
            }
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_FROM_ADMIN_NOTIFICATION, true)
        }

        val pendingFlags =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }

        val pendingIntent = PendingIntent.getActivity(
            this,
            ADMIN_NOTIFICATION_REQUEST_CODE,
            intent,
            pendingFlags
        )

        val notification = NotificationCompat.Builder(this, ADMIN_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("ARCNET Admin Alert")
            .setContentText(message)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(message)
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pendingIntent)
            .build()

        mgr.notify(ADMIN_NOTIFICATION_ID, notification)
    }



    private fun setupPermissionLauncher() {
        permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->
            val basePerms = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.SEND_SMS
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                basePerms.add(Manifest.permission.BLUETOOTH_SCAN)
                basePerms.add(Manifest.permission.BLUETOOTH_ADVERTISE)
                basePerms.add(Manifest.permission.BLUETOOTH_CONNECT)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                basePerms.add(Manifest.permission.POST_NOTIFICATIONS)
            }

            val requiredPerms = basePerms.toList()

            val allRequiredGranted = requiredPerms.all { perm ->
                permissions[perm] == true ||
                        ContextCompat.checkSelfPermission(this, perm) ==
                        PackageManager.PERMISSION_GRANTED
            }

            val cb = latestStatusCallback

            if (allRequiredGranted) {
                cb?.invoke("Checking Bluetooth…")
                initBluetooth(cb ?: {})
            } else {
                cb?.invoke("Permissions needed")
            }
        }
    }

    private fun setupEnableBluetoothLauncher() {
        enableBluetoothLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) {
            val cb = latestStatusCallback
            if (bluetoothAdapter?.isEnabled == true) {
                updateBluetoothPresence()
                if (cb != null) initBluetooth(cb)
            } else {
                updateBluetoothPresence()
                cb?.invoke("Turn on Bluetooth")
            }
        }
    }

    private fun checkAndRequestPermissions(onStatusChange: (String) -> Unit) {
        latestStatusCallback = onStatusChange

        val needed = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.SEND_SMS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.SEND_SMS)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_SCAN
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_ADVERTISE
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            }
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (needed.isNotEmpty()) {
            onStatusChange("Requesting permissions…")
            permissionLauncher.launch(needed.toTypedArray())
        } else {
            onStatusChange("Checking Bluetooth…")
            initBluetooth(onStatusChange)
        }
    }

    private fun initBluetooth(onStatusChange: (String) -> Unit) {
        latestStatusCallback = onStatusChange

        val bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter: BluetoothAdapter? = bluetoothManager.adapter
        bluetoothAdapter = adapter

        if (adapter == null) {
            onStatusChange("Bluetooth not supported")
            updateBluetoothPresence()
            return
        }

        if (!adapter.isEnabled) {
            onStatusChange("Turn on Bluetooth")
            updateBluetoothPresence()
            askUserToEnableBluetooth()
        } else {
            updateBluetoothPresence()
            startMesh()
        }
    }

    private fun askUserToEnableBluetooth() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val hasConnectPerm = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED

            if (!hasConnectPerm) {
                latestStatusCallback?.invoke("Grant Bluetooth permission")
                checkAndRequestPermissions(latestStatusCallback ?: { })
                return
            }
        }

        val enableIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
        enableBluetoothLauncher.launch(enableIntent)
    }

    private fun startMesh() {
        latestStatusCallback?.invoke("Starting mesh…")
        meshController.setNickname(usernameState.value)

        val svcIntent = Intent(this, BleForegroundService::class.java)
        startForegroundService(svcIntent)

        meshController.start()
    }



    private fun updateBluetoothPresence() {
        val firebaseUser = authManager.currentUser() ?: return

        val bm = getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bm?.adapter
        val isOn = adapter?.isEnabled == true

        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()

        db.collection("users")
            .document(firebaseUser.uid)
            .update(
                mapOf(
                    "isBluetoothOn" to isOn,
                    "lastSeenAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                )
            )
            .addOnFailureListener { e ->
                Log.e("Presence", "Failed to update BT presence", e)
            }
    }



    private fun getPrefs() =
        getSharedPreferences("offline_mesh_prefs", MODE_PRIVATE)

    private fun hasAcceptedPrivacy(): Boolean {
        return getPrefs().getBoolean("privacy_accepted", false)
    }

    private fun setPrivacyAccepted() {
        getPrefs().edit().putBoolean("privacy_accepted", true).apply()
    }

    private fun saveMessagesToStorage() {
        val arr = JSONArray()
        for (msg in messagesState) {
            arr.put(msg)
        }
        getPrefs().edit()
            .putString("messages_v1", arr.toString())
            .apply()
    }

    private fun loadMessagesFromStorage(): List<String> {
        val json = getPrefs().getString("messages_v1", null) ?: return emptyList()
        return try {
            val arr = JSONArray(json)
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                list.add(arr.getString(i))
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun loadUsernameFromStorage(): String {
        val prefs = getPrefs()
        val existing = prefs.getString("username_v1", null)
        if (!existing.isNullOrBlank()) return existing

        val defaultName = "User-" + generateShortTag()
        prefs.edit().putString("username_v1", defaultName).apply()
        return defaultName
    }

    private fun saveUsernameToStorage(name: String) {
        getPrefs().edit()
            .putString("username_v1", name)
            .apply()
    }

    private fun generateShortTag(): String {
        val chars = "0123456789ABCDEF"
        return (1..2).map { chars[Random.nextInt(chars.length)] }.joinToString("")
    }



    private fun buildLocationForPrediction(
        onResult: (Double, Double) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val lm = locationManager
                ?: (getSystemService(Context.LOCATION_SERVICE) as LocationManager).also {
                    locationManager = it
                }

            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                onError("Location permission not granted")
                return
            }

            val providers = lm.getProviders(true)
            var best: Location? = null
            for (p in providers) {
                val loc = lm.getLastKnownLocation(p) ?: continue
                if (best == null || loc.accuracy < best!!.accuracy) {
                    best = loc
                }
            }

            if (best != null) {
                onResult(best.latitude, best.longitude)
            } else {
                onError("Unable to get current location")
            }
        } catch (e: Exception) {
            onError("Unable to get current location")
        }
    }

    private fun buildHelpLocationMessage(
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val lm = locationManager
                ?: (getSystemService(Context.LOCATION_SERVICE) as LocationManager).also {
                    locationManager = it
                }

            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                onError("Location permission not granted")
                return
            }

            val providers = lm.getProviders(true)
            var best: Location? = null
            for (p in providers) {
                val loc = lm.getLastKnownLocation(p) ?: continue
                if (best == null || loc.accuracy < best!!.accuracy) {
                    best = loc
                }
            }

            if (best != null) {
                val lat = String.format(Locale.US, "%.5f", best.latitude)
                val lon = String.format(Locale.US, "%.5f", best.longitude)
                val text = "SOS-($lat,$lon)"
                onResult(text)
            } else {
                onError("Unable to get location")
            }
        } catch (e: Exception) {
            onError("Unable to get location")
        }
    }

    private fun sendSOSLocation() {
        buildHelpLocationMessage(
            onResult = { helpText ->
                messagesState.add("${usernameState.value} - ${currentTimeString()} : $helpText")
                saveMessagesToStorage()
                meshController.sendBroadcast(helpText)
            },
            onError = { error ->
                latestStatusCallback?.invoke(error)
            }
        )
    }

    private fun showBatteryOptimizationDialog() {
        AlertDialog.Builder(this)
            .setTitle("Improve Reliability")
            .setMessage("To keep ARCNET running during emergencies, allow it to run without battery restrictions.")
            .setPositiveButton("Allow") { _, _ ->
                BatteryOptHelper.requestDisableBatteryOptimizations(this)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun currentTimeString(): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(Date())
    }

    private fun openLocationInMaps(lat: Double, lon: Double) {
        val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(SOS%20Location)")
        val intent = Intent(Intent.ACTION_VIEW, uri)

        try {
            intent.setPackage("com.google.android.apps.maps")
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            intent.setPackage(null)
            try {
                startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private fun sendSmsToOfflineUsers(
        offlineUsers: List<UserPresence>,
        message: String
    ) {
        val phones = offlineUsers
            .mapNotNull { it.phone?.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (phones.isEmpty()) {
            android.widget.Toast.makeText(
                this,
                "No phone numbers available for offline users.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.SEND_SMS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            android.widget.Toast.makeText(
                this,
                "SMS permission not granted. Please allow SMS in app settings.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }

        val body = message.ifBlank {
            "Please enable Bluetooth to receive ARCNET emergency messages."
        }

        val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(android.telephony.SmsManager::class.java)
        } else {
            android.telephony.SmsManager.getDefault()
        }

        var sentCount = 0
        phones.forEach { number ->
            try {
                smsManager?.sendTextMessage(number, null, body, null, null)
                sentCount++
            } catch (e: Exception) {
                Log.e("AdminSMS", "Failed to send SMS to $number", e)
            }
        }

        android.widget.Toast.makeText(
            this,
            "Sent SMS to $sentCount offline user(s).",
            android.widget.Toast.LENGTH_LONG
        ).show()
    }



    private fun scheduleWeatherAlerts() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request =
            PeriodicWorkRequestBuilder<WeatherAlertWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "arcnet_weather_alerts",
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}



@Composable
private fun NonAdminInfoScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050816)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Admin-only device status panel",
            color = Color(0xFF9CA3AF),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
