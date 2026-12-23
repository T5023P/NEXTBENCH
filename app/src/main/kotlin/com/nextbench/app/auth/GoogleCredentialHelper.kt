package com.nextbench.app.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialOption
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.nextbench.app.BuildConfig

/** Shared by the Google buttons on the sign-in and registration screens. */
class GoogleCredentialHelper(
    private val credentialManager: CredentialManager,
) {
    suspend fun getIdToken(context: Context): String {
        val clientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
        if (clientId.isBlank()) throw MissingGoogleClientIdException()
        val activity = context.requireActivity()
        return pickGoogleAccount(
            // A button request can add an account or reauthenticate one hidden by the bottom sheet.
            button = { requestIdToken(activity, GetSignInWithGoogleOption.Builder(clientId).build()) },
            allAccounts = {
                val option = GetGoogleIdOption.Builder()
                    .setServerClientId(clientId)
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .build()
                requestIdToken(activity, option)
            },
        )
    }

    private suspend fun requestIdToken(activity: Activity, option: CredentialOption): String {
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val credential = credentialManager.getCredential(activity, request).credential
        require(
            credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL,
        ) {
            "Choose a Google account to continue."
        }
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }
}

private tailrec fun Context.requireActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.requireActivity()
    else -> error("Google sign-in requires an Activity")
}

internal class MissingGoogleClientIdException : IllegalStateException()

/** Try the unfiltered bottom sheet once if the provider cannot offer the button flow. */
internal suspend fun pickGoogleAccount(
    button: suspend () -> String,
    allAccounts: suspend () -> String,
): String = try {
    button()
} catch (error: GetCredentialException) {
    when (error) {
        is NoCredentialException, is GetCredentialUnsupportedException -> allAccounts()
        else -> throw error // Includes cancellation. Never reopen a dismissed picker.
    }
}
