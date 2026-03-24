package com.example.blemeshemergency

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class MyFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d("FCM", "New token: $token")
        saveTokenToFirestore(token)
    }

    private fun saveTokenToFirestore(token: String) {
        val db = FirebaseFirestore.getInstance()
        val device = hashMapOf(
            "token" to token,
            "timestamp" to System.currentTimeMillis()
        )

        db.collection("devices")
            .document(token)
            .set(device)
            .addOnSuccessListener { Log.d("FCM", "Token stored") }
            .addOnFailureListener { e -> Log.e("FCM", "Error storing token", e) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        Log.d("FCM", "Message Data: ${message.data}")

        val command = message.data["command"] ?: return

        when (command) {
            "TURN_ON_BLUETOOTH" -> {

                Log.d("FCM", "Admin requested Bluetooth enable (via FCM)")
            }
        }
    }
}
