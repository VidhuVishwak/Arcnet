package com.example.blemeshemergency

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.firestore.FirebaseFirestore

data class ArcnetUser(
    val uid: String,
    val email: String?,
    val displayName: String?,
    val phone: String?
)

class AuthManager(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {

    fun currentUser() = auth.currentUser?.let { u ->
        ArcnetUser(
            uid = u.uid,
            email = u.email,
            displayName = u.displayName ?: u.email,
            phone = null
        )
    }

    fun signOut() {
        auth.signOut()
    }

    fun signUp(
        email: String,
        password: String,
        displayName: String,
        phone: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        auth.createUserWithEmailAndPassword(email, password)
            .addOnCompleteListener { task ->
                if (!task.isSuccessful) {
                    onResult(false, task.exception?.localizedMessage)
                    return@addOnCompleteListener
                }

                val user = auth.currentUser
                if (user == null) {
                    onResult(false, "User created but not available.")
                    return@addOnCompleteListener
                }

                val profile = hashMapOf(
                    "uid" to user.uid,
                    "email" to email,
                    "displayName" to displayName,
                    "phone" to phone,
                    "createdAt" to System.currentTimeMillis(),
                    "isBluetoothOn" to false,
                    "accountActive" to true,
                    "lastSeenAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                )

                db.collection("users")
                    .document(user.uid)
                    .set(profile)
                    .addOnSuccessListener {
                        Log.d("AuthManager", "User profile stored in Firestore")
                        onResult(true, null)
                    }
                    .addOnFailureListener { e ->
                        Log.e("AuthManager", "Error storing profile", e)
                        onResult(false, e.localizedMessage)
                    }
            }
    }

    private var failedAttempts = 0

    fun login(
        email: String,
        password: String,
        onResult: (Boolean, String?, Boolean) -> Unit
    ) {
        auth.signInWithEmailAndPassword(email, password)
            .addOnCompleteListener { task ->
                if (!task.isSuccessful) {
                    failedAttempts++

                    val showReset = failedAttempts >= 5
                    onResult(false, task.exception?.localizedMessage, showReset)
                } else {
                    failedAttempts = 0
                    onResult(true, null, false)
                }
            }
    }


    fun deleteAccount(onResult: (Boolean, String?) -> Unit) {
        val user = auth.currentUser ?: run {
            onResult(false, "No logged-in user")
            return
        }
        val uid = user.uid


        db.collection("users").document(uid)
            .delete()
            .addOnSuccessListener {

                user.delete()
                    .addOnSuccessListener { onResult(true, null) }
                    .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
            }
            .addOnFailureListener { e ->
                onResult(false, e.localizedMessage)
            }
    }


    fun loadUserProfile(
        uid: String,
        onResult: (ArcnetUser?) -> Unit
    ) {
        db.collection("users")
            .document(uid)
            .get()
            .addOnSuccessListener { snap ->
                if (!snap.exists()) {
                    onResult(null)
                    return@addOnSuccessListener
                }

                val email = snap.getString("email")
                val displayName = snap.getString("displayName")
                val phone = snap.getString("phone")

                onResult(
                    ArcnetUser(
                        uid = uid,
                        email = email,
                        displayName = displayName,
                        phone = phone
                    )
                )
            }
            .addOnFailureListener { e ->
                Log.e("AuthManager", "Failed to load user profile", e)
                onResult(null)
            }
    }
}
