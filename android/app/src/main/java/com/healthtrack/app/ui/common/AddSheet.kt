package com.healthtrack.app.ui.common

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.IdRes
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.healthtrack.app.R
import com.healthtrack.app.databinding.SheetAddBinding
import com.healthtrack.app.domain.Feature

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
        // Only the things this person tracks (Settings → What I track).
        val on = Feature.parse(arguments?.getStringArrayList(ARG_FEATURES)?.toSet())
        with(binding) {
            tileAddGlucose.isVisible = Feature.GLUCOSE in on
            tileAddBp.isVisible = Feature.BLOOD_PRESSURE in on
            tileAddActivity.isVisible = Feature.ACTIVITY in on
            tileAddHba1c.isVisible = Feature.HBA1C in on
            rowAdd1.isVisible = tileAddGlucose.isVisible || tileAddBp.isVisible
            rowAdd2.isVisible = tileAddActivity.isVisible || tileAddHba1c.isVisible
        }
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
        private const val ARG_FEATURES = "features"

        fun newInstance(features: Set<Feature>) = AddSheet().apply {
            arguments = bundleOf(ARG_FEATURES to ArrayList(features.map { it.name }))
        }

        /** The entry screen for each feature. */
        @IdRes
        fun entryFor(feature: Feature): Int = when (feature) {
            Feature.GLUCOSE -> R.id.glucoseEntryFragment
            Feature.HBA1C -> R.id.hba1cEntryFragment
            Feature.BLOOD_PRESSURE -> R.id.bpEntryFragment
            Feature.ACTIVITY -> R.id.activityEntryFragment
        }
    }
}
