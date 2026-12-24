package com.nextbench.data.firebase

import com.nextbench.data.model.UserData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthRepositoryContractTest {

    @Test
    fun unreadableProfileDoesNotCrashTheFirstSignInOrReplaceTheLastReadableProfile() {
        val existing = UserData(uid = "member")
        fun malformed(): UserData = throw RuntimeException("No properties to serialize")
        assertEquals(null, readSessionProfile(null, ::malformed))
        assertEquals(existing, readSessionProfile(existing, ::malformed))
        assertEquals(existing, readSessionProfile(null) { existing })
        assertEquals(null, readSessionProfile(existing) { null })
    }

    @Test(expected = kotlinx.coroutines.CancellationException::class)
    fun sessionProfileDoesNotSwallowCancellation() {
        readSessionProfile(null) { throw kotlinx.coroutines.CancellationException() }
    }

    @Test
    fun passwordSignInAndResetUseTheSameAddressAsOtp() {
        val email = " ADA+play@Example.COM "
        assertEquals("ada+play@example.com", validatedEmail(email))
        assertEquals(otpVerificationPayload(email, "123456", null)["email"], validatedEmail(email))
    }

    @Test(expected = IllegalArgumentException::class)
    fun passwordRequestsRejectMalformedEmail() {
        validatedEmail("ada @example.com")
    }

    @Test
    fun failedCredentialsDoNotRevealWhichEmailsHaveAccounts() {
        val failure = passwordFailureForCode("ERROR_WRONG_PASSWORD")
        assertEquals(AuthFailureKind.Validation, failure.kind)
        assertEquals(failure, passwordFailureForCode("ERROR_USER_NOT_FOUND"))
        assertEquals(failure, passwordFailureForCode("ERROR_USER_DISABLED"))
        assertEquals(failure, passwordFailureForCode("ERROR_INVALID_CREDENTIAL"))
        assertEquals(failure, passwordFailureForCode("ERROR_INVALID_LOGIN_CREDENTIALS"))
        assertEquals(AuthFailureKind.Configuration, passwordFailureForCode("ERROR_OPERATION_NOT_ALLOWED").kind)
        assertEquals(AuthFailureKind.Unknown, passwordFailureForCode(null).kind)
    }

    @Test
    fun loginPayloadMatchesCallableContract() {
        val payload = otpVerificationPayload(" ADA@Example.COM ", "12 34 56", null)

        assertEquals("ada@example.com", payload["email"])
        assertEquals("123456", payload["otp"])
        assertFalse(payload.containsKey("isSignup"))
    }

    @Test
    fun signupPayloadMatchesCallableContract() {
        val payload = otpVerificationPayload(
            email = "ada@example.com",
            otp = "123456",
            signupData = StudentSignupData(
                name = " Ada Lovelace ",
                school = " Loreto College ",
                city = " ",
                referralCode = " NB123 ",
            ),
        )

        assertTrue(payload["isSignup"] as Boolean)
        val signup = payload["signupData"] as Map<*, *>
        assertEquals("Ada Lovelace", signup["name"])
        assertEquals("Loreto College", signup["school"])
        assertEquals("Not specified", signup["city"])
        assertEquals("NB123", signup["referralCode"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun otpMustContainExactlySixDigits() {
        otpVerificationPayload("ada@example.com", "12345", null)
    }

    @Test
    fun deletionRequestCarriesOnlyTheTypedConfirmation() {
        // Everything else about the deletion is server-owned; the client must not be able to
        // influence the cascade, and the server refuses a stale session regardless.
        val payload = accountDeletionRequestPayload("  DELETE ")

        assertEquals(setOf("confirmation"), payload.keys)
        assertEquals("DELETE", payload["confirmation"])
    }

    @Test
    fun deletionRequestConfirmationIsNotSilentlyRepaired() {
        // Trimming tolerates a pasted newline; anything else must still reach the server as
        // typed so the deliberate confirmation cannot be satisfied by accident.
        assertEquals("delete", accountDeletionRequestPayload("delete")["confirmation"])
        assertEquals("", accountDeletionRequestPayload("")["confirmation"])
    }

    @Test
    fun emailSignupDoesNotRequireASchoolOrAssignACity() {
        val payload = otpVerificationPayload("ada@example.com", "123456", StudentSignupData(name = "Ada"))
        val signup = payload["signupData"] as Map<*, *>
        assertEquals("Not specified", signup["school"])
        assertEquals("Not specified", signup["city"])
    }

    @Test
    fun googleSignupUsesDisplayNameWithoutClaimingVerificationOrExposingIdentityDocuments() {
        val profile = studentProfilePayload(StudentSignupData(), " Ada ", "me@example.com", null)
        assertEquals("Ada", profile["name"])
        assertEquals("student", profile["accountType"])
        assertEquals(false, profile["verified"])
        assertEquals("pending", profile["verificationStatus"])
        assertEquals(false, profile["isAdmin"])
        assertEquals("Not specified", profile["school"])
        assertFalse(profile.containsKey("selfieUrl"))
        assertFalse(profile.containsKey("idCardUrl"))
    }

    @Test
    fun nameFallsBackToANeutralLabelAndNeverToAnEmailAddress() {
        assertEquals("Student", StudentSignupData().profileName(null))
        assertEquals("Ada", StudentSignupData(name = " Ada ").profileName("Someone Else"))
    }
}
