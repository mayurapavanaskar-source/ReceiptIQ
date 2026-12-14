package com.example.ui.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

sealed interface GoogleSignInResult {
    data class Success(val user: FirebaseUser) : GoogleSignInResult
    data object Cancelled : GoogleSignInResult
    data object NoSavedCredential : GoogleSignInResult
    data class Error(val message: String) : GoogleSignInResult
}

object GoogleSignInHelper {

    suspend fun attemptSilentSignIn(context: Context): GoogleSignInResult {
        val activity = context.findActivity() ?: return GoogleSignInResult.NoSavedCredential
        val webClientId = context.getString(R.string.default_web_client_id)
        val credentialManager = CredentialManager.create(activity)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(webClientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val response = credentialManager.getCredential(activity, request)
            exchangeGoogleCredential(response.credential)
        } catch (e: CancellationException) {
            throw e
        } catch (_: NoCredentialException) {
            GoogleSignInResult.NoSavedCredential
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (_: GetCredentialException) {
            GoogleSignInResult.NoSavedCredential
        } catch (e: Exception) {
            GoogleSignInResult.Error(e.message ?: "Silent sign-in failed")
        }
    }

    suspend fun signInInteractive(context: Context): GoogleSignInResult {
        val activity = context.findActivity()
            ?: return GoogleSignInResult.Error("Unable to access Android Activity for sign-in.")
        val webClientId = context.getString(R.string.default_web_client_id)
        val credentialManager = CredentialManager.create(activity)
        val signInOption = GetSignInWithGoogleOption.Builder(webClientId)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val response = credentialManager.getCredential(activity, request)
            exchangeGoogleCredential(response.credential)
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (e: NoCredentialException) {
            GoogleSignInResult.Error("No Google account found on this device. Please add a Google account in device settings.")
        } catch (e: GetCredentialException) {
            GoogleSignInResult.Error(e.errorMessage?.toString() ?: e.message ?: "Google Sign-In failed.")
        } catch (e: Exception) {
            GoogleSignInResult.Error(e.message ?: "Unexpected sign-in error.")
        }
    }

    private suspend fun exchangeGoogleCredential(credential: androidx.credentials.Credential): GoogleSignInResult {
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val tokenCred = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(tokenCred.idToken, null)
            val authResult = Firebase.auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
                ?: return GoogleSignInResult.Error("Firebase sign-in returned no user.")
            return GoogleSignInResult.Success(user)
        }
        return GoogleSignInResult.Error("Unsupported credential type returned.")
    }
}
