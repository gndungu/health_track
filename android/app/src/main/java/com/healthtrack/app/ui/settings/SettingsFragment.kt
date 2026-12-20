package com.healthtrack.app.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.healthtrack.app.BuildConfig
import com.healthtrack.app.databinding.FragmentSettingsBinding
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.sync.SyncStatus
import com.healthtrack.app.ui.common.BindingFragment
import com.healthtrack.app.ui.common.Dates
import com.healthtrack.app.ui.common.collectWhileStarted
import com.healthtrack.app.ui.common.confirm
import com.healthtrack.app.ui.common.onDecimalChanged
import com.healthtrack.app.ui.common.onTextChanged
import com.healthtrack.app.ui.common.openAccountScreen
import com.healthtrack.app.ui.common.selectChoice
import com.healthtrack.app.ui.common.setLoading
import com.healthtrack.app.ui.common.setTextIfDifferent
import com.healthtrack.app.ui.common.setupChoices
import com.healthtrack.app.ui.common.showMessage
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class SettingsFragment : BindingFragment<FragmentSettingsBinding>() {

    private val vm: SettingsViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentSettingsBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            etName.onTextChanged { v -> vm.edit { it.copy(name = v) } }
            etWeight.onDecimalChanged { v -> vm.edit { it.copy(weight = v) } }
            chipsUnit.setupChoices(GlucoseUnit.entries, { it.label }, vm::onUnit)
            etGLow.onDecimalChanged { v -> vm.edit { it.copy(gLow = v) } }
            etGHigh.onDecimalChanged { v -> vm.edit { it.copy(gHigh = v) } }
            etSysHigh.onTextChanged { v -> vm.edit { it.copy(sysHigh = v) } }
            etDiaHigh.onTextChanged { v -> vm.edit { it.copy(diaHigh = v) } }
            etSysLow.onTextChanged { v -> vm.edit { it.copy(sysLow = v) } }
            etDiaLow.onTextChanged { v -> vm.edit { it.copy(diaLow = v) } }
            etA1cHigh.onDecimalChanged { v -> vm.edit { it.copy(a1cHigh = v) } }

            btnSave.setOnClickListener { vm.save() }
            btnSyncNow.setOnClickListener { vm.syncNow() }
            btnLogout.setOnClickListener { showLogoutDialog() }
            btnCreateAccount.setOnClickListener { openAccountScreen(register = true) }
            btnLogIn.setOnClickListener { openAccountScreen(register = false) }
            btnDelete.setOnClickListener {
                confirm(
                    "Delete account?",
                    "This permanently deletes your account and all your readings from the server and this phone. This can't be undone.",
                    "Delete forever",
                ) { vm.deleteAccount() }
            }
            // What I track: each switch saves straight away.
            featureSwitches().forEach { (feature, sw) ->
                sw.setOnCheckedChangeListener { button, isChecked ->
                    if (!vm.setFeature(feature, isChecked)) {
                        button.isChecked = true // the last one can't be turned off
                        Snackbar.make(root, "Keep at least one thing turned on.", Snackbar.LENGTH_SHORT).show()
                    }
                }
            }

            tvServer.text = "Server: ${BuildConfig.BASE_URL}"
            tvVersion.text = "HealthTrack ${BuildConfig.VERSION_NAME}"
        }

        collectWhileStarted(vm.form) { s ->
            with(binding) {
                tvEmail.text = if (s.isGuest) "Not signed in — data is saved on this phone only" else s.email
                cardSync.isVisible = !s.isGuest
                guestAccount.isVisible = s.isGuest
                userAccount.isVisible = !s.isGuest
                tvGuestAccount.text = "You're using HealthTrack without an account. If this phone is lost or the app " +
                    "is removed, your readings are lost too. Create an account and everything you've recorded is uploaded."
                etName.setTextIfDifferent(s.name)
                etWeight.setTextIfDifferent(s.weight)
                chipsUnit.selectChoice(s.unit)
                etGLow.setTextIfDifferent(s.gLow)
                etGHigh.setTextIfDifferent(s.gHigh)
                etSysHigh.setTextIfDifferent(s.sysHigh)
                etDiaHigh.setTextIfDifferent(s.diaHigh)
                etSysLow.setTextIfDifferent(s.sysLow)
                etDiaLow.setTextIfDifferent(s.diaLow)
                etA1cHigh.setTextIfDifferent(s.a1cHigh)
                tilGLow.suffixText = s.unit.label
                tilGHigh.suffixText = s.unit.label

                tilName.error = s.errors["name"]
                tilWeight.error = s.errors["weight"]
                tilGLow.error = s.errors["gLow"]
                tilGHigh.error = s.errors["gHigh"]
                tilSysHigh.error = s.errors["sysHigh"]
                tilDiaHigh.error = s.errors["diaHigh"]
                tilSysLow.error = s.errors["sysLow"]
                tilDiaLow.error = s.errors["diaLow"]
                tilA1cHigh.error = s.errors["a1cHigh"]

                tvMessage.showMessage(s.message)
                btnSave.setLoading(s.saving, "Save changes")
                btnDelete.isEnabled = !s.deleting
                btnDelete.text = if (s.deleting) "Deleting…" else "Delete account and all data"
            }
        }

        collectWhileStarted(vm.features) { on ->
            featureSwitches().forEach { (feature, sw) ->
                val want = feature in on
                if (sw.isChecked != want) sw.isChecked = want
            }
            // Only show targets for the things being tracked.
            with(binding) {
                tilGLow.isVisible = Feature.GLUCOSE in on
                tilGHigh.isVisible = Feature.GLUCOSE in on
                tilSysHigh.isVisible = Feature.BLOOD_PRESSURE in on
                tilDiaHigh.isVisible = Feature.BLOOD_PRESSURE in on
                tilSysLow.isVisible = Feature.BLOOD_PRESSURE in on
                tilDiaLow.isVisible = Feature.BLOOD_PRESSURE in on
                tilA1cHigh.isVisible = Feature.HBA1C in on
            }
        }

        collectWhileStarted(vm.syncInfo) { sync ->
            binding.tvSyncStatus.text = when {
                sync.status == SyncStatus.SYNCING -> "Syncing…"
                sync.pending > 0 -> "${sync.pending} change(s) waiting to upload"
                else -> "All changes are saved to the server"
            }
            binding.tvLastSync.text =
                if (sync.lastSync == 0L) "Never synced" else "Last sync: ${Dates.dateTime(sync.lastSync)}"
        }
    }

    private fun featureSwitches(): List<Pair<Feature, MaterialSwitch>> = listOf(
        Feature.GLUCOSE to binding.switchGlucose,
        Feature.HBA1C to binding.switchHba1c,
        Feature.BLOOD_PRESSURE to binding.switchBp,
        Feature.ACTIVITY to binding.switchActivity,
    )

    private fun showLogoutDialog() {
        val pending = vm.syncInfo.value.pending
        val message = if (pending > 0)
            "$pending change(s) haven't reached the server yet. If you remove data from this phone now, those changes will be lost."
        else
            "Your data is saved on the server. You can keep a copy on this phone or remove it (recommended on a shared phone)."

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Log out?")
            .setMessage(message)
            .setPositiveButton("Keep on phone") { _, _ -> vm.logout(wipeLocal = false) }
            .setNegativeButton("Remove from phone") { _, _ -> vm.logout(wipeLocal = true) }
            .setNeutralButton("Cancel", null)
            .show()
    }
}
