package com.healthtrack.app.ui.common

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.IdRes
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.healthtrack.app.R
import com.healthtrack.app.databinding.SheetAddBinding

/** Opens an entry screen. Implemented by MainActivity. */
interface EntryOpener {
    fun openEntry(@IdRes destination: Int)
}

/** The "What do you want to add?" sheet behind the + Add button. */
class AddSheet : BottomSheetDialogFragment() {

    private var _binding: SheetAddBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = SheetAddBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.tileAddGlucose.setOnClickListener { open(R.id.glucoseEntryFragment) }
        binding.tileAddBp.setOnClickListener { open(R.id.bpEntryFragment) }
        binding.tileAddActivity.setOnClickListener { open(R.id.activityEntryFragment) }
        binding.tileAddHba1c.setOnClickListener { open(R.id.hba1cEntryFragment) }
    }

    private fun open(@IdRes destination: Int) {
        (activity as? EntryOpener)?.openEntry(destination)
        dismiss()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "add_sheet"
    }
}
