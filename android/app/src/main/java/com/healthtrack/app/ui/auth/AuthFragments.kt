package com.healthtrack.app.ui.auth

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.healthtrack.app.R
import com.healthtrack.app.databinding.FragmentForgotPasswordBinding
import com.healthtrack.app.databinding.FragmentLoginBinding
import com.healthtrack.app.databinding.FragmentRegisterBinding
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.ui.common.BindingFragment
import com.healthtrack.app.ui.common.collectWhileStarted
import com.healthtrack.app.ui.common.onDecimalChanged
import com.healthtrack.app.ui.common.onTextChanged
import com.healthtrack.app.ui.common.selectChoice
import com.healthtrack.app.ui.common.setLoading
import com.healthtrack.app.ui.common.setTextIfDifferent
import com.healthtrack.app.ui.common.setupChoices
import com.healthtrack.app.ui.common.showMessage
import dagger.hilt.android.AndroidEntryPoint

// On successful login or registration the session changes, and MainActivity
// moves to the main app on its own, so these screens never navigate there.

@AndroidEntryPoint
class LoginFragment : BindingFragment<FragmentLoginBinding>() {

    private val vm: LoginViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentLoginBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            etEmail.onTextChanged(vm::onEmail)
            etPassword.onTextChanged(vm::onPassword)
            etPassword.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) { vm.login(); true } else false
            }
            btnLogin.setOnClickListener { vm.login() }
            btnForgot.setOnClickListener { findNavController().navigate(R.id.toForgot) }
            btnRegister.setOnClickListener { findNavController().navigate(R.id.toRegister) }
            btnGuest.setOnClickListener { vm.continueAsGuest() }
            btnNotNow.setOnClickListener { findNavController().popBackStack() }
        }

        collectWhileStarted(vm.state) { s ->
            with(binding) {
                etEmail.setTextIfDifferent(s.email)
                etPassword.setTextIfDifferent(s.password)
                tilEmail.error = s.emailError
                tilPassword.error = s.passwordError
                tvError.showMessage(s.error)
                btnLogin.setLoading(s.loading, "Log in")

                // A guest came here to back up: offer "Not now" instead of "Continue without an account".
                btnGuest.isVisible = !s.isGuest
                tvGuestHint.isVisible = !s.isGuest
                btnNotNow.isVisible = s.isGuest
                tvGuestInfo.showMessage(
                    if (s.isGuest && s.guestRecords > 0)
                        "Log in and the ${s.guestRecords} record(s) on this phone will be added to your account and backed up."
                    else if (s.isGuest) "Log in to back up your data and use it on other devices."
                    else null
                )
            }
        }
    }
}

@AndroidEntryPoint
class RegisterFragment : BindingFragment<FragmentRegisterBinding>() {

    private val vm: RegisterViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentRegisterBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            etName.onTextChanged(vm::onName)
            etEmail.onTextChanged(vm::onEmail)
            etPassword.onTextChanged(vm::onPassword)
            etConfirm.onTextChanged(vm::onConfirm)
            etWeight.onDecimalChanged(vm::onWeight)
            chipsUnit.setupChoices(GlucoseUnit.entries, { it.label }, vm::onUnit)
            cbTerms.setOnCheckedChangeListener { _, checked -> vm.onTerms(checked) }
            btnRegister.setOnClickListener { vm.register() }
        }

        collectWhileStarted(vm.state) { s ->
            with(binding) {
                etName.setTextIfDifferent(s.name)
                etEmail.setTextIfDifferent(s.email)
                etPassword.setTextIfDifferent(s.password)
                etConfirm.setTextIfDifferent(s.confirm)
                etWeight.setTextIfDifferent(s.weight)
                chipsUnit.selectChoice(s.unit)
                if (cbTerms.isChecked != s.acceptedTerms) cbTerms.isChecked = s.acceptedTerms

                tilName.error = s.errors["name"]
                tilEmail.error = s.errors["email"]
                tilPassword.error = s.errors["password"]
                tilConfirm.error = s.errors["confirm"]
                tilWeight.error = s.errors["weight"]
                tvTermsError.showMessage(s.errors["terms"])
                tvError.showMessage(s.error)
                btnRegister.setLoading(s.loading, "Create account")
                tvGuestInfo.showMessage(
                    if (s.guestRecords > 0)
                        "The ${s.guestRecords} record(s) on this phone will be uploaded to your new account."
                    else null
                )
            }
        }
    }
}

@AndroidEntryPoint
class ForgotPasswordFragment : BindingFragment<FragmentForgotPasswordBinding>() {

    private val vm: ForgotPasswordViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentForgotPasswordBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            etEmail.onTextChanged(vm::onEmail)
            etCode.onTextChanged(vm::onCode)
            etNewPassword.onTextChanged(vm::onNewPassword)
        }

        collectWhileStarted(vm.state) { s ->
            with(binding) {
                etEmail.setTextIfDifferent(s.email)
                etCode.setTextIfDifferent(s.code)
                etNewPassword.setTextIfDifferent(s.newPassword)

                tilEmail.isVisible = s.step == 1
                tilCode.isVisible = s.step == 2
                tilNewPassword.isVisible = s.step == 2
                tilEmail.error = if (s.step == 1) s.fieldError else null
                tvError.showMessage(s.error ?: s.fieldError.takeIf { s.step == 2 })

                when (s.step) {
                    1 -> {
                        tvInfo.text = "Enter the email you registered with. We'll send you a reset code."
                        btnAction.setLoading(s.loading, "Send code")
                        btnAction.setOnClickListener { vm.sendCode() }
                    }
                    2 -> {
                        tvInfo.text = "We sent a 6-digit code to ${s.email}. Enter it below with your new password."
                        btnAction.setLoading(s.loading, "Reset password")
                        btnAction.setOnClickListener { vm.reset() }
                    }
                    else -> {
                        tvInfo.text = "Your password has been changed. You can now log in."
                        btnAction.setLoading(false, "Back to login")
                        btnAction.setOnClickListener { findNavController().navigateUp() }
                    }
                }
            }
        }
    }
}
