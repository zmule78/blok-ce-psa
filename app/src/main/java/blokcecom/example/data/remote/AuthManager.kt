package com.example.data.remote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.example.data.repository.AuthRepository
import com.example.data.repository.AuthSignInOutcome
import com.example.data.repository.GoogleCredentialGateway
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    trySend(currentUser)
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

private class CredentialManagerGatewayAdapter(
    private val credentialManager: CredentialManager
) : GoogleCredentialGateway {
    override suspend fun getCredential(activity: Activity, request: GetCredentialRequest): Credential {
        return credentialManager.getCredential(activity, request).credential
    }

    override suspend fun clearCredentialState(context: Context) {
        credentialManager.clearCredentialState(ClearCredentialStateRequest())
    }
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    val authRepository = AuthRepository(
        context = context.applicationContext,
        firebaseAuth = Firebase.auth,
        credentialGateway = CredentialManagerGatewayAdapter(credentialManager)
    )
    scope.launch {
        try {
            when (authRepository.attemptAutoSignIn(context)) {
                is AuthSignInOutcome.Success -> onAuthSuccess()
                AuthSignInOutcome.Cancelled,
                is AuthSignInOutcome.Failure -> onUnauthenticated()
            }
        } finally {
            authRepository.dispose()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val authRepository = AuthRepository(
        context = context.applicationContext,
        firebaseAuth = Firebase.auth,
        credentialGateway = CredentialManagerGatewayAdapter(credentialManager)
    )
    scope.launch {
        try {
            when (val outcome = authRepository.signInWithGoogle(context)) {
                is AuthSignInOutcome.Success -> onAuthSuccess()
                AuthSignInOutcome.Cancelled -> onAuthCancelled()
                is AuthSignInOutcome.Failure -> onAuthError(outcome.message)
            }
        } finally {
            authRepository.dispose()
        }
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onBeforeSignOut: suspend () -> Unit = {},
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        val gateway = CredentialManagerGatewayAdapter(credentialManager)
        var tempRepo: AuthRepository? = null
        try {
            val app = com.google.firebase.FirebaseApp.getInstance().applicationContext
            tempRepo = AuthRepository(
                context = app,
                firebaseAuth = Firebase.auth,
                credentialGateway = gateway
            )
            tempRepo.signOut(context = app, onBeforeSignOut = onBeforeSignOut)
        } catch (_: Exception) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { onBeforeSignOut() }
                runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
                Firebase.auth.signOut()
            }
        } finally {
            tempRepo?.dispose()
            onSignOutComplete()
        }
    }
}
