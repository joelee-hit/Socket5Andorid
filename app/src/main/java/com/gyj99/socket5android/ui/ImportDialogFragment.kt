package com.gyj99.socket5android.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.gyj99.socket5android.R
import com.gyj99.socket5android.databinding.DialogImportBinding
import com.gyj99.socket5android.importer.ImportManager
import com.gyj99.socket5android.model.ProxyConfig
import kotlinx.coroutines.launch

class ImportDialogFragment : BottomSheetDialogFragment() {

    private var _binding: DialogImportBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()

    // File picker for .ovpn files
    private val openVpnFileLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { handleOpenVpnFile(it) }
    }

    // File picker for Clash .yaml/.yml files
    private val clashFileLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { handleClashFile(it) }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogImportBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // OpenVPN file import
        binding.btnImportOvpn.setOnClickListener {
            openVpnFileLauncher.launch("*/*")
        }

        // Clash file import
        binding.btnImportClashFile.setOnClickListener {
            clashFileLauncher.launch("*/*")
        }

        // Clash URL import
        binding.btnImportClashUrl.setOnClickListener {
            val url = binding.etClashUrl.text.toString().trim()
            if (url.isBlank()) {
                binding.tilClashUrl.error = getString(R.string.error_url_required)
                return@setOnClickListener
            }
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                binding.tilClashUrl.error = getString(R.string.error_url_invalid)
                return@setOnClickListener
            }
            binding.tilClashUrl.error = null
            handleClashUrl(url)
        }

        binding.btnClose.setOnClickListener { dismiss() }
    }

    private fun handleOpenVpnFile(uri: Uri) {
        setLoading(true)
        lifecycleScope.launch {
            when (val result = ImportManager.importFromOpenVpnFile(requireContext(), uri)) {
                is ImportManager.ImportResult.Success -> {
                    setLoading(false)
                    showImportSuccess(result.profiles, result.warnings, "OpenVPN")
                }
                is ImportManager.ImportResult.Error -> {
                    setLoading(false)
                    Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun handleClashFile(uri: Uri) {
        setLoading(true)
        lifecycleScope.launch {
            when (val result = ImportManager.importFromClashFile(requireContext(), uri)) {
                is ImportManager.ImportResult.Success -> {
                    setLoading(false)
                    showImportSuccess(result.profiles, result.warnings, "Clash")
                }
                is ImportManager.ImportResult.Error -> {
                    setLoading(false)
                    Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun handleClashUrl(url: String) {
        setLoading(true)
        lifecycleScope.launch {
            when (val result = ImportManager.importFromClashUrl(url)) {
                is ImportManager.ImportResult.Success -> {
                    setLoading(false)
                    showImportSuccess(result.profiles, result.warnings, "Clash")
                }
                is ImportManager.ImportResult.Error -> {
                    setLoading(false)
                    Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showImportSuccess(
        profiles: List<ProxyConfig>,
        warnings: List<String>,
        source: String
    ) {
        // Save all imported profiles
        profiles.forEach { viewModel.saveProfile(it) }

        // Auto-select first profile if nothing is selected
        if (viewModel.getActiveProfile() == null && profiles.isNotEmpty()) {
            viewModel.setActiveProfile(profiles[0])
        }

        val msg = buildString {
            append(getString(R.string.import_success, profiles.size, source))
            if (warnings.isNotEmpty()) {
                append("\n")
                append(warnings.joinToString("\n") { "⚠ $it" })
            }
        }
        Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
        dismiss()
    }

    private fun setLoading(loading: Boolean) {
        binding.progressBar.visibility = if (loading) View.VISIBLE else View.GONE
        binding.btnImportOvpn.isEnabled = !loading
        binding.btnImportClashFile.isEnabled = !loading
        binding.btnImportClashUrl.isEnabled = !loading
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
