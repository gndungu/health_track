package com.healthtrack.app.ui.entry

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.appbar.MaterialToolbar
import com.healthtrack.app.R
import com.healthtrack.app.databinding.FragmentActivityEntryBinding
import com.healthtrack.app.databinding.FragmentBpEntryBinding
import com.healthtrack.app.databinding.FragmentGlucoseEntryBinding
import com.healthtrack.app.databinding.FragmentHba1cEntryBinding
import com.healthtrack.app.domain.ActivityType
import com.healthtrack.app.domain.A1cMath
import com.healthtrack.app.domain.GlucoseContext
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.ui.common.BindingFragment
import com.healthtrack.app.ui.common.bindDateTime
import com.healthtrack.app.ui.common.collectWhileStarted
import com.healthtrack.app.ui.common.confirm
import com.healthtrack.app.ui.common.focusAndShowKeyboard
import com.healthtrack.app.ui.common.onDecimalChanged
import com.healthtrack.app.ui.common.onTextChanged
import com.healthtrack.app.ui.common.selectChoice
import com.healthtrack.app.ui.common.setTextIfDifferent
import com.healthtrack.app.ui.common.setupChoices
import com.healthtrack.app.ui.common.showMessage
import dagger.hilt.android.AndroidEntryPoint

/** True when adding a new record (no "id" argument), so the keyboard can open straight away. */
private fun BindingFragment<*>.isNewEntry(savedInstanceState: Bundle?) =
    savedInstanceState == null && arguments?.getString("id") == null

/** Shared toolbar wiring: close, save, delete (edit mode only), and leaving when done. */
private fun BindingFragment<*>.setUpEntryToolbar(toolbar: MaterialToolbar, onSave: () -> Unit, onDelete: () -> Unit) {
    toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    toolbar.setOnMenuItemClickListener { item ->
        when (item.itemId) {
            R.id.action_save -> { onSave(); true }
            R.id.action_delete -> {
                confirm("Delete this entry?", "It will be removed from this phone and from the server.", "Delete", onDelete)
                true
            }
            else -> false
        }
    }
}

private fun BindingFragment<*>.renderMode(toolbar: MaterialToolbar, isEdit: Boolean, what: String, done: Boolean) {
    toolbar.title = if (isEdit) "Edit $what" else "Add $what"
    toolbar.menu.findItem(R.id.action_delete).isVisible = isEdit
    if (done && findNavController().currentDestination?.id == destinationIdOf(this)) findNavController().navigateUp()
}

// The id of the destination this fragment is showing (so we only navigate up once).
private fun destinationIdOf(f: BindingFragment<*>): Int = when (f) {
    is GlucoseEntryFragment -> R.id.glucoseEntryFragment
    is BloodPressureEntryFragment -> R.id.bpEntryFragment
    is Hba1cEntryFragment -> R.id.hba1cEntryFragment
    else -> R.id.activityEntryFragment
}

// ======================= Blood sugar =======================

@AndroidEntryPoint
class GlucoseEntryFragment : BindingFragment<FragmentGlucoseEntryBinding>() {

    private val vm: GlucoseEntryViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentGlucoseEntryBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            setUpEntryToolbar(toolbar, vm::save, vm::delete)
            btnSave.setOnClickListener { vm.save() }
            etValue.onDecimalChanged(vm::onValue)
            etNote.onTextChanged(vm::onNote)
            chipsContext.setupChoices(GlucoseContext.entries, { it.label }, vm::onContext)
            if (isNewEntry(savedInstanceState)) etValue.focusAndShowKeyboard()
        }

        collectWhileStarted(vm.state) { s ->
            with(binding) {
                renderMode(toolbar, s.isEdit, "blood sugar", s.done)
                tilValue.suffixText = s.unit.label
                etValue.setTextIfDifferent(s.value)
                tilValue.error = s.valueError
                chipsContext.selectChoice(s.context)
                bindDateTime(dateTime, s.time, vm::onTime)
                tvError.showMessage(s.error)
                etNote.setTextIfDifferent(s.note)
            }
        }
    }
}

// ======================= Blood pressure =======================

@AndroidEntryPoint
class BloodPressureEntryFragment : BindingFragment<FragmentBpEntryBinding>() {

    private val vm: BloodPressureEntryViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentBpEntryBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            setUpEntryToolbar(toolbar, vm::save, vm::delete)
            btnSave.setOnClickListener { vm.save() }
            etSystolic.onTextChanged(vm::onSystolic)
            etDiastolic.onTextChanged(vm::onDiastolic)
            etPulse.onTextChanged(vm::onPulse)
            etNote.onTextChanged(vm::onNote)
            if (isNewEntry(savedInstanceState)) etSystolic.focusAndShowKeyboard()
        }

        collectWhileStarted(vm.state) { s ->
            with(binding) {
                renderMode(toolbar, s.isEdit, "blood pressure", s.done)
                etSystolic.setTextIfDifferent(s.systolic)
                etDiastolic.setTextIfDifferent(s.diastolic)
                etPulse.setTextIfDifferent(s.pulse)
                tilSystolic.error = s.errors["sys"]
                tilDiastolic.error = s.errors["dia"]
                tilPulse.error = s.errors["pulse"]
                tvPairError.showMessage(s.errors["pair"])
                bindDateTime(dateTime, s.time, vm::onTime)
                tvError.showMessage(s.error)
                etNote.setTextIfDifferent(s.note)
            }
        }
    }
}

// ======================= Activity =======================

@AndroidEntryPoint
class ActivityEntryFragment : BindingFragment<FragmentActivityEntryBinding>() {

    private val vm: ActivityEntryViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentActivityEntryBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            setUpEntryToolbar(toolbar, vm::save, vm::delete)
            btnSave.setOnClickListener { vm.save() }
            chipsType.setupChoices(ActivityType.entries, { it.label }, vm::onType)
            etDuration.onTextChanged(vm::onDuration)
            etDistance.onDecimalChanged(vm::onDistance)
            etCalories.onTextChanged { text ->
                // Ignore the echo when the estimate fills the field; only real typing counts as manual.
                if (text != vm.state.value.calories) vm.onCalories(text)
            }
            btnUseEstimate.setOnClickListener { vm.useEstimate() }
            etNote.onTextChanged(vm::onNote)
            if (isNewEntry(savedInstanceState)) etDuration.focusAndShowKeyboard()
        }

        collectWhileStarted(vm.state) { s ->
            with(binding) {
                renderMode(toolbar, s.isEdit, "activity", s.done)
                chipsType.selectChoice(s.type)
                etDuration.setTextIfDifferent(s.duration)
                tilDistance.isVisible = s.type.hasDistance
                etDistance.setTextIfDifferent(s.distance)
                etCalories.setTextIfDifferent(s.calories)
                tilDuration.error = s.errors["duration"]
                tilDistance.error = s.errors["distance"]
                tilCalories.error = s.errors["calories"]
                tilCalories.helperText = when {
                    !s.autoCalories -> "Entered manually"
                    s.weightKnown -> "Estimated from activity, duration and your weight (${s.weightKg} kg)"
                    else -> "Estimated using 70 kg. Add your weight in Settings for accuracy."
                }
                btnUseEstimate.isVisible = !s.autoCalories
                bindDateTime(dateTime, s.time, vm::onTime)
                tvError.showMessage(s.error)
                etNote.setTextIfDifferent(s.note)
            }
        }
    }
}

// ======================= HbA1c =======================

@AndroidEntryPoint
class Hba1cEntryFragment : BindingFragment<FragmentHba1cEntryBinding>() {

    private val vm: Hba1cEntryViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentHba1cEntryBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            setUpEntryToolbar(toolbar, vm::save, vm::delete)
            btnSave.setOnClickListener { vm.save() }
            chipsUnit.setupChoices(A1cInputUnit.entries, { it.label }, vm::onInputUnit)
            etValue.onDecimalChanged(vm::onValue)
            etNote.onTextChanged(vm::onNote)
            if (isNewEntry(savedInstanceState)) etValue.focusAndShowKeyboard()
        }

        collectWhileStarted(vm.state) { s ->
            with(binding) {
                renderMode(toolbar, s.isEdit, "HbA1c", s.done)
                chipsUnit.selectChoice(s.inputUnit)
                tilValue.suffixText = s.inputUnit.suffix
                etValue.setTextIfDifferent(s.value)
                tilValue.error = s.valueError
                bindDateTime(dateTime, s.time, vm::onTime)
                tvError.showMessage(s.error)
                etNote.setTextIfDifferent(s.note)

                // The link to blood sugar: what this HbA1c means as an everyday average.
                val p = s.percent?.takeIf { it in 3.0..20.0 }
                tvEag.showMessage(p?.let {
                    val eag = HealthMath.format(A1cMath.eagMgdl(it), s.glucoseUnit)
                    val other = if (s.inputUnit == A1cInputUnit.PERCENT)
                        "${Math.round(A1cMath.percentToMmolMol(it))} mmol/mol" else "${A1cMath.format(it)}%"
                    "$other. An HbA1c of ${A1cMath.format(it)}% matches an average blood sugar of about " +
                        "$eag ${s.glucoseUnit.label} over the last 2–3 months."
                })
            }
        }
    }
}
