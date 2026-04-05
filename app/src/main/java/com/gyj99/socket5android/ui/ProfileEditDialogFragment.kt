package com.gyj99.socket5android.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.activityViewModels
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.gyj99.socket5android.R
import com.gyj99.socket5android.databinding.DialogProfileEditBinding
import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.ProxyType

class ProfileEditDialogFragment : BottomSheetDialogFragment() {

    private var _binding: DialogProfileEditBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()

    companion object {
        private const val ARG_PROFILE_ID = "profile_id"

        fun newInstance(config: ProxyConfig?): ProfileEditDialogFragment {
            return ProfileEditDialogFragment().apply {
                arguments = Bundle().apply {
                    config?.id?.let { putString(ARG_PROFILE_ID, it) }
                }
            }
        }
    }

    private var existingConfig: ProxyConfig? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogProfileEditBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Setup proxy type spinner
        val types = ProxyType.values().map { it.displayName }
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, types)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerType.adapter = adapter

        // Load existing profile if editing
        val profileId = arguments?.getString(ARG_PROFILE_ID)
        if (profileId != null) {
            existingConfig = viewModel.profiles.value?.find { it.id == profileId }
            existingConfig?.let { populateForm(it) }
            binding.tvTitle.text = getString(R.string.edit_profile)
        } else {
            binding.tvTitle.text = getString(R.string.add_profile)
        }

        binding.btnSave.setOnClickListener { saveProfile() }
        binding.btnCancel.setOnClickListener { dismiss() }
    }

    private fun populateForm(config: ProxyConfig) {
        binding.etName.setText(config.name)
        binding.spinnerType.setSelection(ProxyType.values().indexOf(config.type))
        binding.etHost.setText(config.host)
        binding.etPort.setText(config.port.toString())
        binding.etUsername.setText(config.username)
        binding.etPassword.setText(config.password)
        binding.switchUdp.isChecked = config.udpEnabled
        binding.switchDnsRemote.isChecked = config.dnsRemote
    }

    private fun saveProfile() {
        val name = binding.etName.text.toString().trim()
        val host = binding.etHost.text.toString().trim()
        val portStr = binding.etPort.text.toString().trim()
        val username = binding.etUsername.text.toString().trim()
        val password = binding.etPassword.text.toString()
        val type = ProxyType.values()[binding.spinnerType.selectedItemPosition]
        val udpEnabled = binding.switchUdp.isChecked
        val dnsRemote = binding.switchDnsRemote.isChecked

        if (host.isBlank()) {
            binding.tilHost.error = getString(R.string.error_host_required)
            return
        }
        binding.tilHost.error = null

        val port = portStr.toIntOrNull()
        if (port == null || port !in 1..65535) {
            binding.tilPort.error = getString(R.string.error_port_invalid)
            return
        }
        binding.tilPort.error = null

        val config = ProxyConfig(
            id = existingConfig?.id ?: java.util.UUID.randomUUID().toString(),
            name = name.ifEmpty { "$type $host:$port" },
            type = type,
            host = host,
            port = port,
            username = username,
            password = password,
            udpEnabled = udpEnabled,
            dnsRemote = dnsRemote
        )

        viewModel.saveProfile(config)
        Toast.makeText(requireContext(), R.string.profile_saved, Toast.LENGTH_SHORT).show()
        dismiss()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
