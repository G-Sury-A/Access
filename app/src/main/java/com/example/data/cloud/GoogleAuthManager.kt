package com.example.data.cloud

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object GoogleAuthManager {

    @SuppressLint("DiscouragedApi")
    private fun resolveWebClientId(context: Context): String? {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId == 0) return null
        return runCatching { context.getString(resId) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun Context.findActivity(): Activity? {
        var ctx = this
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    fun attemptSilentSignIn(
        context: Context,
        scope: CoroutineScope,
        onSignedIn: (String) -> Unit,
        onUnauthenticated: () -> Unit
    ) {
        val existing = runCatching { Firebase.auth.currentUser }.getOrNull()
        if (existing != null) {
            onSignedIn(existing.uid)
            return
        }
        val clientId = resolveWebClientId(context) ?: run {
            onUnauthenticated()
            return
        }
        val credentialManager = CredentialManager.create(context)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        scope.launch {
            try {
                val activity = context.findActivity() ?: run {
                    onUnauthenticated()
                    return@launch
                }
                val credential = credentialManager.getCredential(activity, request).credential
                if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    val result = Firebase.auth.signInWithCredential(
                        GoogleAuthProvider.getCredential(token, null)
                    ).await()
                    val uid = result.user?.uid
                    if (!uid.isNullOrBlank()) onSignedIn(uid) else onUnauthenticated()
                } else {
                    onUnauthenticated()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: NoCredentialException) {
                onUnauthenticated()
            } catch (_: Exception) {
                onUnauthenticated()
            }
        }
    }

    fun signInWithGoogleInteractive(
        context: Context,
        scope: CoroutineScope,
        onSuccess: (String) -> Unit,
        onCancelled: () -> Unit,
        onError: (String) -> Unit
    ) {
        val clientId = resolveWebClientId(context) ?: run {
            onError("Google Sign-In configuration missing.")
            return
        }
        val activity = context.findActivity()
        if (activity == null) {
            onError("Unable to launch Google Sign-In from this screen.")
            return
        }
        val credentialManager = CredentialManager.create(context)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            try {
                val credential = credentialManager.getCredential(activity, request).credential
                if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    val result = Firebase.auth.signInWithCredential(
                        GoogleAuthProvider.getCredential(token, null)
                    ).await()
                    val uid = result.user?.uid
                    if (!uid.isNullOrBlank()) {
                        onSuccess(uid)
                    } else {
                        onError("Sign-in succeeded without a valid user profile.")
                    }
                } else {
                    onError("Unexpected credential type returned.")
                }
            } catch (e: GetCredentialCancellationException) {
                if (BuildConfig.DEBUG) {
                    Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}")
                }
                onCancelled()
            } catch (_: NoCredentialException) {
                onError("No Google account available on this device.")
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) {
                    Log.e("Auth", "Google Sign-In failed", e)
                } else {
                    Log.e("Auth", "Google Sign-In failed (${e.javaClass.simpleName})")
                }
                onError("Sign-in failed. Please try again.")
            }
        }
    }

    fun signOut(
        context: Context,
        scope: CoroutineScope,
        onComplete: () -> Unit
    ) {
        val credentialManager = CredentialManager.create(context)
        scope.launch {
            withContext(NonCancellable) {
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG) {
                        Log.w("Auth", "Failed to clear credential state: ${e.message}")
                    }
                } finally {
                    Firebase.auth.signOut()
                    onComplete()
                }
            }
        }
    }
}
