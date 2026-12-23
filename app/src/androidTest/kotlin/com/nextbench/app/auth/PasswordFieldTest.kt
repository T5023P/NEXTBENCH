package com.nextbench.app.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.ImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextbench.core.designsystem.NbTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PasswordFieldTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun signupOffersGoogleWithAnEmptyFormAndKeepsSchoolOptional() {
        var googleAttempts = 0
        var schoolLoads = 0
        compose.setContent {
            NbTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AuthDetailsStep(
                        state = AuthUiState(mode = OtpMode.Signup),
                        credentialPickerOpen = false,
                        onEmailChange = {}, onNameChange = {}, onSchoolChange = {}, onCityChange = {},
                        onLoadSchools = { schoolLoads++ },
                        onReferralChange = {}, onTermsChange = {}, onSendOtp = { error("Unexpected OTP") },
                        onUsePassword = {}, onUseCode = {}, onPasswordEdited = {}, onPasswordLogin = {},
                        onPasswordReset = {}, onGoogle = { googleAttempts++ }, onTerms = {}, onPrivacy = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Continue with Google").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, googleAttempts)
            assertEquals(0, schoolLoads)
        }
        compose.onNodeWithText("Choose your institute").assertDoesNotExist()
        compose.onNodeWithText("School or invite code (optional)").performScrollTo().performClick()
        compose.onNodeWithText("Choose your institute").assertExists()
        compose.runOnIdle { assertEquals(1, schoolLoads) }
    }

    @Test
    fun passwordIsMaskedAndBothSubmitActionsPreserveSpacesWithoutRequestingAnOtp() {
        val submissions = mutableListOf<String>()
        compose.setContent {
            var state by remember { mutableStateOf(AuthUiState(email = "student@example.com")) }
            NbTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AuthDetailsStep(
                        state = state,
                        credentialPickerOpen = false,
                        onEmailChange = { state = state.copy(email = it) },
                        onNameChange = {},
                        onLoadSchools = {},
                        onSchoolChange = {},
                        onCityChange = {},
                        onReferralChange = {},
                        onTermsChange = {},
                        onSendOtp = { error("Unexpected OTP request") },
                        onUsePassword = { state = state.changeStep(AuthStep.Password) },
                        onUseCode = { state = state.changeStep(AuthStep.Email) },
                        onPasswordEdited = {},
                        onPasswordLogin = { submissions += it },
                        onPasswordReset = { state = state.copy(passwordReset = PasswordResetState.Requested) },
                        onGoogle = {},
                        onTerms = {},
                        onPrivacy = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Send one-time code").assertIsEnabled()
        compose.onNodeWithText("Use password").performScrollTo().performClick()
        compose.onNodeWithText("Sign in").assertIsNotEnabled()
        compose.onNodeWithText("Set or reset password").performScrollTo().performClick()
        compose.onNodeWithText("check your inbox", substring = true).assertExists()

        val password = compose.onNode(hasSetTextAction() and hasImeAction(ImeAction.Done))
        val masked = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
        val input = "  Sample text!  "
        password.assert(masked).performTextInput(input)
        compose.onNodeWithContentDescription("Show password").performClick()
        compose.onNodeWithContentDescription("Hide password").performClick()
        password.assert(masked).performImeAction()
        compose.onNodeWithText("Sign in").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(input, input), submissions) }

        compose.onNodeWithText("Use one-time code").performScrollTo().performClick()
        compose.onNodeWithText("Password").assertDoesNotExist()
        compose.onNodeWithText("Use password").performScrollTo().performClick()
        compose.onNodeWithText("Sign in").assertIsNotEnabled()
    }
}
