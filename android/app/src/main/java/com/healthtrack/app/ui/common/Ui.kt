package com.healthtrack.app.ui.common

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.healthtrack.app.R
import com.healthtrack.app.databinding.ViewDateTimeBinding
import com.healthtrack.app.domain.Level
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** Collects [flow] while the fragment's view is at least STARTED. */
fun <T> Fragment.collectWhileStarted(flow: Flow<T>, block: (T) -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            flow.collect { block(it) }
        }
    }
}

// ---------------- Text fields ----------------

/**
 * Pushes state into an EditText only when it differs. This keeps the cursor
 * position and avoids feedback loops with the text watcher.
 */
fun EditText.setTextIfDifferent(value: String) {
    if (text?.toString() != value) {
        setText(value)
        setSelection(value.length)
    }
}

fun EditText.onTextChanged(callback: (String) -> Unit) {
    doAfterTextChanged { callback(it?.toString().orEmpty()) }
}

/** Accepts both "2.5" and "2,5" (some keyboards use a comma). */
fun EditText.onDecimalChanged(callback: (String) -> Unit) {
    doAfterTextChanged { callback(it?.toString().orEmpty().replace(',', '.')) }
}

/** Shows [message] in a TextView, or hides it when null. */
fun TextView.showMessage(message: String?) {
    text = message
    isVisible = message != null
}

fun Button.setLoading(loading: Boolean, idleText: String) {
    isEnabled = !loading
    text = if (loading) "Please wait…" else idleText
}

// ---------------- Chips (single choice) ----------------

/** Fills the ChipGroup with one chip per option and reports selections. */
fun <T : Any> ChipGroup.setupChoices(options: List<T>, label: (T) -> String, onSelect: (T) -> Unit) {
    removeAllViews()
    val inflater = LayoutInflater.from(context)
    options.forEach { option ->
        val chip = inflater.inflate(R.layout.item_choice_chip, this, false) as Chip
        chip.id = android.view.View.generateViewId()
        chip.text = label(option)
        chip.tag = option
        addView(chip)
    }
    setOnCheckedStateChangeListener { group, ids ->
        val chip = ids.firstOrNull()?.let { group.findViewById<Chip>(it) } ?: return@setOnCheckedStateChangeListener
        @Suppress("UNCHECKED_CAST")
        onSelect(chip.tag as T)
    }
}

fun <T : Any> ChipGroup.selectChoice(option: T) {
    children.filterIsInstance<Chip>().firstOrNull { it.tag == option }?.let { if (!it.isChecked) it.isChecked = true }
}

// ---------------- Keyboard ----------------

/** Puts the cursor in this field and opens the keyboard (used when adding a new reading). */
fun EditText.focusAndShowKeyboard() {
    post {
        requestFocus()
        setSelection(text?.length ?: 0)
        context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            ?.showSoftInput(this, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }
}

// ---------------- Level badge ----------------

fun TextView.bindLevel(level: Level?) {
    if (level == null) {
        isVisible = false
        return
    }
    isVisible = true
    @ColorRes val colorRes = when (level) {
        Level.LOW -> R.color.level_low
        Level.HIGH -> R.color.level_high
        Level.NORMAL -> R.color.level_normal
    }
    val color = ContextCompat.getColor(context, colorRes)
    text = when (level) {
        Level.LOW -> "Low"
        Level.HIGH -> "High"
        Level.NORMAL -> "In range"
    }
    // An icon as well as the word and colour, so the status never relies on colour alone.
    val icon = when (level) {
        Level.LOW -> R.drawable.ic_level_down
        Level.HIGH -> R.drawable.ic_level_up
        Level.NORMAL -> R.drawable.ic_check
    }
    setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
    compoundDrawableTintList = ColorStateList.valueOf(color)
    setTextColor(color)
    backgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 36))
}

// ---------------- Date & time pickers ----------------

/** Shows a date picker that blocks future dates. */
fun Fragment.pickDate(initial: LocalDate, onPicked: (LocalDate) -> Unit) {
    val picker = MaterialDatePicker.Builder.datePicker()
        .setSelection(initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()) // picker uses UTC midnight
        .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointBackward.now()).build())
        .build()
    picker.addOnPositiveButtonClickListener { utc ->
        onPicked(Instant.ofEpochMilli(utc).atZone(ZoneOffset.UTC).toLocalDate())
    }
    picker.show(childFragmentManager, "date_picker")
}

fun Fragment.pickTime(initial: LocalTime, onPicked: (LocalTime) -> Unit) {
    val picker = MaterialTimePicker.Builder()
        .setTimeFormat(TimeFormat.CLOCK_24H)
        .setHour(initial.hour)
        .setMinute(initial.minute)
        .build()
    picker.addOnPositiveButtonClickListener { onPicked(LocalTime.of(picker.hour, picker.minute)) }
    picker.show(childFragmentManager, "time_picker")
}

/** Binds the date + time buttons (view_date_time.xml) to an epoch-millis value. */
fun Fragment.bindDateTime(views: ViewDateTimeBinding, millis: Long, onChange: (Long) -> Unit) {
    val zoned = Instant.ofEpochMilli(millis).atZone(Dates.zone)
    views.btnDate.text = Dates.relativeDay(zoned.toLocalDate())
    views.btnTime.text = Dates.time(millis)
    views.btnDate.setOnClickListener {
        pickDate(zoned.toLocalDate()) { d ->
            onChange(d.atTime(zoned.toLocalTime()).atZone(Dates.zone).toInstant().toEpochMilli())
        }
    }
    views.btnTime.setOnClickListener {
        pickTime(zoned.toLocalTime()) { t ->
            onChange(zoned.toLocalDate().atTime(t).atZone(Dates.zone).toInstant().toEpochMilli())
        }
    }
}

// ---------------- Dialogs ----------------

fun Fragment.confirm(title: String, message: String, confirmLabel: String, onConfirm: () -> Unit) {
    MaterialAlertDialogBuilder(requireContext())
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton(confirmLabel) { _, _ -> onConfirm() }
        .setNegativeButton("Cancel", null)
        .show()
}

// ---------------- Guest → account ----------------

/**
 * Opens the login screen (or straight to registration) from inside the app.
 * Used by guests who want to back up their data. Back returns to where they were.
 */
fun Fragment.openAccountScreen(register: Boolean) {
    val nav = findNavController()
    nav.navigate(R.id.auth_graph)
    if (register) nav.navigate(R.id.registerFragment)
}
