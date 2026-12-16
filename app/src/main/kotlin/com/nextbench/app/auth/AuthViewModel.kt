package com.nextbench.app.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseUser
import com.nextbench.data.firebase.AuthFailure
import com.nextbench.data.firebase.AuthFailureKind
import com.nextbench.data.firebase.AuthRepository
import com.nextbench.data.firebase.AuthResult
import com.nextbench.data.firebase.AuthSession
import com.nextbench.data.firebase.StudentSignupData
import com.nextbench.data.firebase.NotificationRepository
import com.nextbench.data.firebase.SessionState
import com.nextbench.data.model.School
import com.nextbench.data.model.UserData
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

enum class OtpMode { Login, Signup }

enum class AuthStep { Email, Password, Otp }

enum class PasswordResetState { Idle, Sending, Requested }

data class AuthUiState(
    val step: AuthStep = AuthStep.Email,
    val mode: OtpMode = OtpMode.Login,
    val email: String = "",
    val otp: String = "",
    val name: String = "",
    val school: String = "",
    val city: String = "",
    val referralCode: String = "",
    val termsAccepted: Boolean = false,
    val schools: List<School> = emptyList(),
    val isLoading: Boolean = false,
    val isGoogleLoading: Boolean = false,
    val passwordReset: PasswordResetState = PasswordResetState.Idle,
    val canResend: Boolean = false,
    val otpRequestId: Int = 0,
    val error: AuthFailure? = null,
    val accountNotFound: Boolean = false,
    val completedSession: AuthSession? = null,
) {
    val busy: Boolean
        get() = isLoading || isGoogleLoading || passwordReset == PasswordResetState.Sending || completedSession != null

    val canUsePassword: Boolean
        get() = mode == OtpMode.Login && step == AuthStep.Password && !busy && email.isNotBlank()

    internal fun changeStep(next: AuthStep): AuthUiState = copy(
        step = next,
        otp = "",
        canResend = false,
        error = null,
        accountNotFound = false,
        passwordReset = PasswordResetState.Idle,
    )

    internal fun afterAuthentication(): AuthUiState = AuthUiState(mode = mode, schools = schools)
}

data class SignOutUiState(
    val isLoading: Boolean = false,
    val error: AuthFailure? = null,
)

/** State for the irreversible account-deletion request. */
data class DeleteAccountUiState(
    val isLoading: Boolean = false,
    val error: AuthFailure? = null,
    /** The server needs a recent sign-in before it will accept this irreversible request. */
    val reauthRequired: Boolean = false,
)

/**
 * What the deletion flow must do after one attempt.
 *
 * Pure, so the rules that matter can be tested without a repository: a failure is never treated
 * as a success, only a stale-session refusal asks for a fresh sign-in, and that refusal keeps the
 * user's intent so they are returned to this request instead of dropped somewhere else.
 */
internal data class DeleteAccountOutcome(
    val state: DeleteAccountUiState,
    val keepDeletionIntent: Boolean,
    val signOut: Boolean,
)

internal fun deleteAccountOutcome(result: AuthResult<Unit>): DeleteAccountOutcome = when (result) {
    is AuthResult.Success -> DeleteAccountOutcome(
        state = DeleteAccountUiState(),
        keepDeletionIntent = false,
        signOut = false,
    )

    is AuthResult.Failure -> {
        val needsReauth = result.error.kind == AuthFailureKind.ReauthRequired
        DeleteAccountOutcome(
            state = DeleteAccountUiState(error = result.error, reauthRequired = needsReauth),
            keepDeletionIntent = needsReauth,
            signOut = needsReauth,
        )
    }
}

/** The typed confirmation is the only thing between a tap and an irreversible deletion. */
internal fun deletionConfirmationAccepted(value: String): Boolean = value.trim() == "DELETE"

/**
 * Whether a new deletion request may start. One request at a time, and only with the typed
 * confirmation, so a double tap or a resumed flow cannot send two irreversible requests.
 */
internal fun deletionRequestAllowed(isLoading: Boolean, confirmation: String): Boolean =
    !isLoading && deletionConfirmationAccepted(confirmation)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val repository: AuthRepository,
    private val notificationRepository: NotificationRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    private val _signOutState = MutableStateFlow(SignOutUiState())
    val signOutState: StateFlow<SignOutUiState> = _signOutState.asStateFlow()

    private val _deleteAccountState = MutableStateFlow(DeleteAccountUiState())
    val deleteAccountState: StateFlow<DeleteAccountUiState> = _deleteAccountState.asStateFlow()

    /**
     * True while a deletion the user started is waiting for a fresh sign-in.
     *
     * Held in the (activity-scoped) view model deliberately: it has to survive the sign-out and
     * the sign-in screen, so the user is returned to their own deletion request rather than
     * having to remember to start again.
     */
    private val _pendingDeletion = MutableStateFlow(false)
    val pendingDeletion: StateFlow<Boolean> = _pendingDeletion.asStateFlow()

    val session: StateFlow<SessionState> = repository.sessionState.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SessionState.Loading,
    )
    val currentUser: StateFlow<FirebaseUser?> = session.map { state ->
        (state as? SessionState.SignedIn)?.firebaseUser
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val userData: StateFlow<UserData?> = session.map { state ->
        (state as? SessionState.SignedIn)?.userData
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        loadSchools()
        viewModelScope.launch {
            session.collect { current ->
                (current as? SessionState.SignedIn)?.firebaseUser?.uid?.let { uid ->
                    notificationRepository.syncMessagingToken(uid)
                }
            }
        }
    }

    fun setMode(mode: OtpMode) = _state.update {
        if (it.mode == mode || it.busy) it else it.changeStep(AuthStep.Email).copy(mode = mode)
    }
    fun setEmail(value: String) = _state.update {
        it.copy(email = value, error = null, accountNotFound = false, passwordReset = PasswordResetState.Idle)
    }
    fun setOtp(value: String) = _state.update { it.copy(otp = value.filter(Char::isDigit).take(6), error = null) }
    fun setName(value: String) = _state.update { it.copy(name = value, error = null) }
    fun setSchool(value: String) = _state.update { it.copy(school = value, error = null) }
    fun setCity(value: String) = _state.update { it.copy(city = value, error = null) }
    fun setReferralCode(value: String) = _state.update { it.copy(referralCode = value.uppercase(), error = null) }
    fun setTermsAccepted(value: Boolean) = _state.update { it.copy(termsAccepted = value, error = null) }
    fun backToEmail() = _state.update { if (it.busy) it else it.changeStep(AuthStep.Email) }
    fun usePassword() = _state.update {
        if (!it.busy && it.mode == OtpMode.Login) it.changeStep(AuthStep.Password) else it
    }
    fun onPasswordEdited() = _state.update { it.copy(error = null, accountNotFound = false) }
    fun enableResend() = _state.update { it.copy(canResend = true) }

    suspend fun setPresence(uid: String, online: Boolean) {
        repository.setPresence(uid, online)
    }

    fun validateSignupDetails(): Boolean {
        val failure = signupFailure(state.value) ?: return true
        _state.update { it.copy(error = failure) }
        return false
    }

    fun sendOtp() {
        val snapshot = state.value
        if (snapshot.busy || snapshot.step == AuthStep.Password) return
        if (snapshot.mode == OtpMode.Signup) {
            val failure = signupFailure(snapshot)
            if (failure != null) {
                _state.update { it.copy(error = failure) }
                return
            }
        }
        _state.update { it.copy(isLoading = true, error = null, accountNotFound = false) }
        viewModelScope.launch {
            when (val result = repository.sendOtp(snapshot.email)) {
                is AuthResult.Success -> _state.update {
                    it.copy(
                        step = AuthStep.Otp,
                        isLoading = false,
                        otp = "",
                        canResend = false,
                        otpRequestId = it.otpRequestId + 1,
                    )
                }
                is AuthResult.Failure -> _state.update { it.copy(isLoading = false, error = result.error) }
            }
        }
    }

    fun verifyOtp() {
        val snapshot = state.value
        if (snapshot.step != AuthStep.Otp || snapshot.otp.length != 6 || snapshot.busy) return
        _state.update { it.copy(isLoading = true, error = null, accountNotFound = false) }
        viewModelScope.launch {
            val signup = if (snapshot.mode == OtpMode.Signup) {
                StudentSignupData(snapshot.name, snapshot.school, snapshot.city, snapshot.referralCode)
            } else null
            finishAuthentication(repository.verifyOtp(snapshot.email, snapshot.otp, signup))
        }
    }

    fun signInWithPassword(password: String) {
        val snapshot = state.value
        if (!snapshot.canUsePassword || password.isEmpty()) return
        _state.update {
            it.copy(isLoading = true, passwordReset = PasswordResetState.Idle, error = null, accountNotFound = false)
        }
        viewModelScope.launch {
            finishAuthentication(repository.signInWithPassword(snapshot.email, password))
        }
    }

    fun sendPasswordReset() {
        val snapshot = state.value
        if (!snapshot.canUsePassword || snapshot.passwordReset == PasswordResetState.Requested) return
        _state.update { it.copy(passwordReset = PasswordResetState.Sending, error = null, accountNotFound = false) }
        viewModelScope.launch {
            when (val result = repository.sendPasswordReset(snapshot.email)) {
                is AuthResult.Success -> _state.update { it.copy(passwordReset = PasswordResetState.Requested) }
                is AuthResult.Failure -> _state.update {
                    it.copy(passwordReset = PasswordResetState.Idle, error = result.error)
                }
            }
        }
    }

    private fun finishAuthentication(result: AuthResult<AuthSession>) = _state.update {
        when (result) {
            is AuthResult.Success -> it.copy(isLoading = false, isGoogleLoading = false, completedSession = result.data)
            is AuthResult.Failure -> it.copy(
                isLoading = false,
                isGoogleLoading = false,
                error = result.error,
                accountNotFound = result.error.kind == AuthFailureKind.NotFound,
            )
        }
    }

    fun completeGoogleLogin(idToken: String) {
        if (state.value.busy) return
        _state.update { it.copy(isGoogleLoading = true, error = null, accountNotFound = false) }
        viewModelScope.launch {
            finishAuthentication(repository.signInWithGoogleIdToken(idToken))
        }
    }

    fun completeGoogleSignup(idToken: String) {
        val snapshot = state.value
        if (snapshot.busy) return
        val failure = signupFailure(snapshot)
        if (failure != null) {
            _state.update { it.copy(error = failure) }
            return
        }
        _state.update { it.copy(isGoogleLoading = true, error = null) }
        viewModelScope.launch {
            val signup = StudentSignupData(snapshot.name, snapshot.school, snapshot.city, snapshot.referralCode)
            when (val result = repository.signUpStudentWithGoogleIdToken(idToken, signup)) {
                is AuthResult.Success -> _state.update { it.copy(isGoogleLoading = false, completedSession = result.data) }
                is AuthResult.Failure -> _state.update { it.copy(isGoogleLoading = false, error = result.error) }
            }
        }
    }

    fun setExternalError(message: String) = _state.update {
        it.copy(isGoogleLoading = false, error = AuthFailure(AuthFailureKind.Unknown, message))
    }

    fun clearCompletedSession() = _state.update { it.afterAuthentication() }

    fun signOut() {
        if (signOutState.value.isLoading) return
        _signOutState.value = SignOutUiState(isLoading = true)
        viewModelScope.launch {
            when (val result = performSignOut()) {
                is AuthResult.Success -> _signOutState.value = SignOutUiState()
                is AuthResult.Failure -> _signOutState.value = SignOutUiState(error = result.error)
            }
        }
    }

    /**
     * One sign-out path for both the user's own sign-out and the re-authentication step of a
     * deletion: this device stops receiving push for the account, then the session is cleared.
     * The caller decides how to report a failure.
     */
    private suspend fun performSignOut(): AuthResult<Unit> {
        (session.value as? SessionState.SignedIn)?.firebaseUser?.uid?.let { uid ->
            // Push-token removal is remote bookkeeping that has to happen while the session is
            // still valid. It is time-boxed so a missing push function or a slow network cannot
            // hold the user on the sign-out spinner: the local sign-out below always runs.
            withTimeoutOrNull(TokenRemovalTimeoutMillis) {
                notificationRepository.removeMessagingToken(uid)
            }
        }
        return repository.signOut()
    }

    fun clearSignOutError() {
        if (!signOutState.value.isLoading) _signOutState.update { it.copy(error = null) }
    }

    /**
     * Deletes the account server-side and clears the local session on success.
     *
     * Nothing is treated as done until the callable confirms it. When the server needs a recent
     * sign-in (the session is older than its window), the user's intent is kept and the session is
     * cleared so the existing auth flow — and its gate on protected routes — takes over; after
     * signing in again the user lands back on this request and confirms it once more.
     */
    fun deleteAccount(confirmation: String) {
        if (!deletionRequestAllowed(_deleteAccountState.value.isLoading, confirmation)) return
        _deleteAccountState.value = DeleteAccountUiState(isLoading = true)
        viewModelScope.launch {
            val outcome = deleteAccountOutcome(repository.deleteAccount(confirmation))
            _pendingDeletion.value = outcome.keepDeletionIntent
            if (outcome.signOut) performSignOut()
            _deleteAccountState.value = outcome.state
        }
    }

    fun clearDeleteAccountError() {
        if (!_deleteAccountState.value.isLoading) _deleteAccountState.update { it.copy(error = null) }
    }

    /** Called when the user abandons a resumed deletion, so it is not reopened later. */
    fun clearPendingDeletion() {
        _pendingDeletion.value = false
    }

    private fun loadSchools() {
        viewModelScope.launch {
            when (val result = repository.schools()) {
                is AuthResult.Success -> _state.update { it.copy(schools = result.data) }
                is AuthResult.Failure -> Unit // Signup can still show a manual school field.
            }
        }
    }

    private companion object {
        /** Upper bound on the best-effort push-token cleanup that runs before sign-out. */
        const val TokenRemovalTimeoutMillis = 4_000L
    }

    private fun signupFailure(snapshot: AuthUiState): AuthFailure? {
        val usesKnownSchool = snapshot.schools.any {
            it.name.equals(snapshot.school.trim(), ignoreCase = true)
        }
        val message = when {
            snapshot.name.trim().length < 2 -> "Enter your full name."
            snapshot.school.isBlank() -> "Select your school."
            !usesKnownSchool && snapshot.city.isBlank() -> "Enter the city for your institute."
            !snapshot.termsAccepted -> "Accept the Terms and Privacy Policy to continue."
            else -> return null
        }
        return AuthFailure(AuthFailureKind.Validation, message)
    }
}
