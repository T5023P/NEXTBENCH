package com.nextbench.app.auth

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.nextbench.app.navigation.NbRoute
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AuthNavigationTest {
    @Test
    fun `closing auth preserves a public caller`() {
        assertNull(authExitDestination(NbRoute.PostDetail.path))
    }

    @Test
    fun `closing auth discards a protected caller`() {
        assertEquals(NbRoute.Feed.path, authExitDestination(NbRoute.Profile.path))
        assertEquals(NbRoute.Feed.path, authExitDestination(NbRoute.Messages.path))
    }

    @Test
    fun `closing root auth falls back to feed`() {
        assertEquals(NbRoute.Feed.path, authExitDestination(null))
    }

    @Test
    fun `Google button accepts a token without opening another picker`() = runTest {
        val token = pickGoogleAccount(
            button = { "button-token" },
            allAccounts = { error("Unexpected second picker") },
        )
        assertEquals("button-token", token)
    }

    @Test
    fun `empty and unsupported button requests fall back to all accounts`() = runTest {
        for (failure in listOf(NoCredentialException(), GetCredentialUnsupportedException())) {
            val token = pickGoogleAccount(
                button = { throw failure },
                allAccounts = { "another-account" },
            )
            assertEquals("another-account", token)
        }
    }

    @Test
    fun `cancellation interruption and provider errors do not open another picker`() = runTest {
        for (failure in listOf(
            GetCredentialCancellationException(),
            GetCredentialInterruptedException(),
            GetCredentialProviderConfigurationException(),
        )) {
            val result = runCatching {
                pickGoogleAccount(
                    button = { throw failure },
                    allAccounts = { error("Unexpected second picker") },
                )
            }
            assertSame(failure, result.exceptionOrNull())
        }
    }

    @Test
    fun `a dismissed fallback picker stays dismissed`() = runTest {
        val dismissed = GetCredentialCancellationException()
        val result = runCatching {
            pickGoogleAccount(
                button = { throw NoCredentialException() },
                allAccounts = { throw dismissed },
            )
        }
        assertSame(dismissed, result.exceptionOrNull())
    }

    @Test
    fun `credential errors explain the next step without exposing provider messages`() {
        assertEquals(
            "Google sign-in could not start. Please try again.",
            IllegalStateException("internal failure").authMessage(),
        )
        assertEquals(
            "Google couldn’t show any accounts. Check your Google account in Android Settings and try again.",
            NoCredentialException().authMessage(),
        )
        assertEquals(
            "Google sign-in is not configured for this version of NextBench.",
            MissingGoogleClientIdException().authMessage(),
        )
        assertEquals(
            "Google sign-in was interrupted. Check your connection and try again.",
            GetCredentialInterruptedException().authMessage(),
        )
        assertEquals(
            "Google sign-in is unavailable. Check that Google Play services is enabled and up to date.",
            GetCredentialProviderConfigurationException().authMessage(),
        )
    }
}
