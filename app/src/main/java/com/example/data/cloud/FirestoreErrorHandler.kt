package com.example.data.cloud

import android.util.Log
import com.example.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val errorCode = (rootError as? FirebaseFirestoreException)?.code?.name
        ?: rootError.javaClass.simpleName
    val isSignedIn = runCatching { FirebaseAuth.getInstance().currentUser != null }.getOrDefault(false)
    val redactedPath = path?.replace(Regex("users/[^/]+"), "users/<redacted>")

    val errorInfoJson = JSONObject().apply {
        put("errorCode", errorCode)
        put("operationType", operationType.value)
        put("path", redactedPath ?: "unknown")
        put("authenticated", isSignedIn)
    }

    val jsonString = errorInfoJson.toString()
    if (BuildConfig.DEBUG) {
        Log.e("FirestoreError", "Firestore Error: $jsonString (${rootError.message})")
    } else {
        Log.e("FirestoreError", "Firestore Error: $errorCode on ${operationType.value}")
    }
    return jsonString
}
