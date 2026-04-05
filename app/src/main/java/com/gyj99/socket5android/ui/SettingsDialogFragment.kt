package com.gyj99.socket5android.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.activityViewModels
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.gyj99.socket5android.R
import com.gyj99.socket5android.databinding.DialogSettingsBinding

class SettingsDialogFragment : BottomSheetDialogFragment() {

    private var _binding: DialogSettingsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Load current settings
        binding.etDns.setText(viewModel.getDns())
        binding.switchBypassLan.isChecked = viewModel.isBypassLan()

        binding.btnSave.setOnClickListener {
            val dns = binding.etDns.text.toString().trim()
            if (dns.isBlank()) {
                binding.tilDns.error = getString(R.string.error_dns_required)
                return@setOnClickListener
            }
            binding.tilDns.error = null

            viewModel.setDns(dns)
            viewModel.setBypassLan(binding.switchBypassLan.isChecked)
            Toast.makeText(requireContext(), R.string.settings_saved, Toast.LENGTH_SHORT).show()
            dismiss()
        }

        binding.btnCancel.setOnClickListener { dismiss() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
