package com.healthtrack.app.ui.auth

import android.util.Patterns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthtrack.app.data.repository.AuthRepository
import com.healthtrack.app.data.repository.Outcome
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.domain.GlucoseUnit
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

object AuthValidation {
    fun email(v: String): String? = when {
        v.isBlank() -> "Enter your email"
        !Patterns.EMAIL_ADDRESS.matcher(v.trim()).matches() -> "Enter a valid email"
        else -> null
    }

    fun password(v: String): String? = when {
        v.length < 8 -> "At least 8 characters"
        !v.any { it.isLetter() } || !v.any { it.isDigit() } -> "Use letters and numbers"
        else -> null
    }
}

// ---------------- Login ----------------

data class LoginState(
    val email: String = "",
    val password: String = "",
    val emailError: String? = null,
    val passwordError: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** Already using the app without an account (came here to back up their data). */
    val isGuest: Boolean = false,
    val guestRecords: Int = 0,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val repo: AuthRepository,
    private val session: SessionManager,
) : ViewModel() {
    private val _state = MutableStateFlow(LoginState())
    val state: StateFlow<LoginState> = _state

    init {
        viewModelScope.launch {
            if (session.isGuest()) _state.update { it.copy(isGuest = true, guestRecords = repo.guestRecordCount()) }
        }
    }

    /** Skip registration. MainActivity opens the app as soon as the session changes. */
    fun continueAsGuest() {
        viewModelScope.launch { repo.continueAsGuest() }
    }

    fun onEmail(v: String) = _state.update { it.copy(email = v, emailError = null, error = null) }
    fun onPassword(v: String) = _state.update { it.copy(password = v, passwordError = null, error = null) }

    fun login() {
        val s = _state.value
        val emailErr = AuthValidation.email(s.email)
        val passErr = if (s.password.isEmpty()) "Enter your password" else null
        if (emailErr != null || passErr != null) {
            _state.update { it.copy(emailError = emailErr, passwordError = passErr) }
            return
        }
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            when (val r = repo.login(s.email, s.password)) {
                // On success the session changes and MainActivity opens the main app.
                is Outcome.Ok -> _state.update { it.copy(loading = false) }
                is Outcome.Err -> _state.update { it.copy(loading = false, error = r.message) }
            }
        }
    }
}

// ---------------- Register ----------------

data class RegisterState(
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val confirm: String = "",
    val weight: String = "",
    val unit: GlucoseUnit = GlucoseUnit.MG_DL,
    val acceptedTerms: Boolean = false,
    val errors: Map<String, String> = emptyMap(),
    val loading: Boolean = false,
    val error: String? = null,
    /** Records captured as a guest that will be uploaded to the new account. */
    val guestRecords: Int = 0,
)

@HiltViewModel
class RegisterViewModel @Inject constructor(
    private val repo: AuthRepository,
    private val session: SessionManager,
) : ViewModel() {
    private val _state = MutableStateFlow(RegisterState())
    val state: StateFlow<RegisterState> = _state

    init {
        // A guest who registers keeps the profile they already set up.
        viewModelScope.launch {
            if (!session.isGuest()) return@launch
            val guest = session.currentUser() ?: return@launch
            val count = repo.guestRecordCount()
            _state.update {
                it.copy(
                    name = it.name.ifEmpty { guest.name },
                    weight = it.weight.ifEmpty {
                        guest.weightKg?.let { w -> if (w % 1.0 == 0.0) w.toInt().toString() else w.toString() }.orEmpty()
                    },
                    unit = guest.glucoseUnit,
                    guestRecords = count,
                )
            }
        }
    }

    private fun edit(field: String, f: (RegisterState) -> RegisterState) =
        _state.update { f(it).copy(errors = it.errors - field, error = null) }

    fun onName(v: String) = edit("name") { it.copy(name = v) }
    fun onEmail(v: String) = edit("email") { it.copy(email = v) }
    fun onPassword(v: String) = edit("password") { it.copy(password = v) }
    fun onConfirm(v: String) = edit("confirm") { it.copy(confirm = v) }
    fun onWeight(v: String) = edit("weight") { it.copy(weight = v) }
    fun onUnit(v: GlucoseUnit) = _state.update { it.copy(unit = v) }
    fun onTerms(v: Boolean) = edit("terms") { it.copy(acceptedTerms = v) }

    fun register() {
        val s = _state.value
        val errors = buildMap {
            if (s.name.isBlank()) put("name", "Enter your name")
            AuthValidation.email(s.email)?.let { put("email", it) }
            AuthValidation.password(s.password)?.let { put("password", it) }
            if (s.confirm != s.password) put("confirm", "Passwords don't match")
            if (s.weight.isNotBlank()) {
                val w = s.weight.toDoubleOrNull()
                if (w == null || w !in 20.0..350.0) put("weight", "Enter a weight between 20 and 350 kg")
            }
            if (!s.acceptedTerms) put("terms", "Please accept to continue")
        }
        if (errors.isNotEmpty()) {
            _state.update { it.copy(errors = errors) }
            return
        }
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            when (val r = repo.register(s.name, s.email, s.password, s.weight.toDoubleOrNull(), s.unit)) {
                is Outcome.Ok -> _state.update { it.copy(loading = false) }
                is Outcome.Err -> _state.update { it.copy(loading = false, error = r.message) }
            }
        }
    }
}

// ---------------- Forgot password ----------------

data class ForgotState(
    val step: Int = 1, // 1 = enter email, 2 = enter code + new password, 3 = done
    val email: String = "",
    val code: String = "",
    val newPassword: String = "",
    val fieldError: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class ForgotPasswordViewModel @Inject constructor(private val repo: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(ForgotState())
    val state: StateFlow<ForgotState> = _state

    fun onEmail(v: String) = _state.update { it.copy(email = v, fieldError = null, error = null) }
    fun onCode(v: String) = _state.update { it.copy(code = v.filter(Char::isLetterOrDigit).take(8), fieldError = null, error = null) }
    fun onNewPassword(v: String) = _state.update { it.copy(newPassword = v, fieldError = null, error = null) }

    fun sendCode() {
        val s = _state.value
        AuthValidation.email(s.email)?.let { e -> _state.update { it.copy(fieldError = e) }; return }
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            when (val r = repo.forgotPassword(s.email)) {
                is Outcome.Ok -> _state.update { it.copy(loading = false, step = 2) }
                is Outcome.Err -> _state.update { it.copy(loading = false, error = r.message) }
            }
        }
    }

    fun reset() {
        val s = _state.value
        if (s.code.length < 4) { _state.update { it.copy(fieldError = "Enter the code from the email") }; return }
        AuthValidation.password(s.newPassword)?.let { e -> _state.update { it.copy(fieldError = e) }; return }
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            when (val r = repo.resetPassword(s.email, s.code, s.newPassword)) {
                is Outcome.Ok -> _state.update { it.copy(loading = false, step = 3) }
                is Outcome.Err -> _state.update { it.copy(loading = false, error = r.message) }
            }
        }
    }
}
