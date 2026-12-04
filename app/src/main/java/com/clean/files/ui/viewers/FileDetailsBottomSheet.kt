package com.clean.files.ui.viewers

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.clean.files.core.utils.FileUtils
import com.clean.files.databinding.BottomSheetFileDetailsBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class FileDetailsBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetFileDetailsBinding? = null
    private val binding get() = _binding!!

    companion object {
        private const val ARG_NAME = "ARG_NAME"
        private const val ARG_PATH = "ARG_PATH"
        private const val ARG_SIZE = "ARG_SIZE"
        private const val ARG_DATE = "ARG_DATE"
        private const val ARG_FORMAT = "ARG_FORMAT"
        private const val ARG_DIMENSIONS = "ARG_DIMENSIONS"

        fun newInstance(
            name: String,
            path: String,
            size: Long,
            date: Long,
            format: String,
            dimensions: String = "N/A"
        ): FileDetailsBottomSheet {
            return FileDetailsBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_NAME, name)
                    putString(ARG_PATH, path)
                    putLong(ARG_SIZE, size)
                    putLong(ARG_DATE, date)
                    putString(ARG_FORMAT, format)
                    putString(ARG_DIMENSIONS, dimensions)
                }
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetFileDetailsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val args = arguments ?: return
        val name = args.getString(ARG_NAME, "File")
        val path = args.getString(ARG_PATH, "Unknown Location")
        val size = args.getLong(ARG_SIZE, 0L)
        val date = args.getLong(ARG_DATE, 0L)
        val format = args.getString(ARG_FORMAT, "Unknown")
        val dimensions = args.getString(ARG_DIMENSIONS, "N/A")

        binding.tvDetailsName.text = name
        binding.tvDetailsPath.text = path.ifEmpty { "External Storage" }
        binding.tvDetailsSize.text = FileUtils.formatBytes(size)
        binding.tvDetailsDate.text = if (date > 0) FileUtils.formatDate(date) else "Unknown"
        binding.tvDetailsFormat.text = format
        binding.tvDetailsDimensions.text = dimensions

        binding.btnDetailsClose.setOnClickListener {
            dismiss()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
