package com.nextbench.app.auth

import com.nextbench.data.firebase.AuthFailure
import com.nextbench.data.firebase.AuthFailureKind
import com.nextbench.data.model.School
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordLoginTest {
    private val login = AuthUiState(email = "student@example.com")

    @Test
    fun passwordRequiresExplicitChoiceOnLogin() {
        assertEquals(AuthStep.Email, login.step)
        assertFalse(login.canUsePassword)
        assertFalse(login.copy(step = AuthStep.Otp).canUsePassword)
        val password = login.changeStep(AuthStep.Password)
        assertTrue(password.canUsePassword)
        assertFalse(password.copy(mode = OtpMode.Signup).canUsePassword)
        assertFalse(password.copy(email = " ").canUsePassword)
    }

    @Test
    fun passwordActionsCannotOverlapOtherSignInRequests() {
        val password = login.changeStep(AuthStep.Password)
        assertFalse(password.copy(isLoading = true).canUsePassword)
        assertFalse(password.copy(isGoogleLoading = true).canUsePassword)
        assertFalse(password.copy(passwordReset = PasswordResetState.Sending).canUsePassword)
        assertTrue(password.copy(passwordReset = PasswordResetState.Requested).canUsePassword)
    }

    @Test
    fun changingMethodsKeepsEmailAndClearsPreviousAttempt() {
        val previous = login.copy(
            step = AuthStep.Otp,
            otp = "123456",
            canResend = true,
            error = AuthFailure(AuthFailureKind.NotFound, "No profile"),
            accountNotFound = true,
        )
        val password = previous.changeStep(AuthStep.Email).changeStep(AuthStep.Password)
        assertEquals(login.email, password.email)
        assertEquals("", password.otp)
        assertFalse(password.canResend)
        assertFalse(password.accountNotFound)
        assertNull(password.error)
        assertEquals(login, password.copy(passwordReset = PasswordResetState.Requested).changeStep(AuthStep.Email))
    }

    @Test
    fun aNewLoginDoesNotReplayTheLastCodeOrKeepThePreviousEmail() {
        val schools = listOf(School(name = "Campus"))
        val otp = login.copy(step = AuthStep.Otp, otp = "123456", canResend = true, schools = schools)
        assertEquals(AuthUiState(schools = schools), otp.afterAuthentication())
        assertEquals(AuthUiState(), login.changeStep(AuthStep.Password).afterAuthentication())
    }
}
