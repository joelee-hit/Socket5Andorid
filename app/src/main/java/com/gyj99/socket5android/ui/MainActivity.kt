package com.gyj99.socket5android.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.gyj99.socket5android.R
import com.gyj99.socket5android.databinding.ActivityMainBinding
import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.VpnStatus
import com.gyj99.socket5android.service.VpnManager

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()
    private lateinit var profileAdapter: ProfileAdapter

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            startVpnWithActiveProfile()
        } else {
            Toast.makeText(this, R.string.vpn_permission_denied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        setupRecyclerView()
        setupFab()
        setupVpnButton()
        observeViewModel()

        VpnManager.registerReceiver(this)
    }

    override fun onDestroy() {
        VpnManager.unregisterReceiver(this)
        super.onDestroy()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_import -> {
                ImportDialogFragment().show(supportFragmentManager, "import")
                true
            }
            R.id.action_settings -> {
                SettingsDialogFragment().show(supportFragmentManager, "settings")
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun setupRecyclerView() {
        profileAdapter = ProfileAdapter(
            onSelect = { config ->
                viewModel.setActiveProfile(config)
                Toast.makeText(this, getString(R.string.profile_selected, config.name), Toast.LENGTH_SHORT).show()
            },
            onEdit = { config ->
                ProfileEditDialogFragment.newInstance(config).show(supportFragmentManager, "edit_profile")
            },
            onDelete = { config ->
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.delete_profile)
                    .setMessage(getString(R.string.delete_profile_confirm, config.name))
                    .setPositiveButton(R.string.delete) { _, _ ->
                        viewModel.deleteProfile(config.id)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        )
        binding.rvProfiles.layoutManager = LinearLayoutManager(this)
        binding.rvProfiles.adapter = profileAdapter
    }

    private fun setupFab() {
        binding.fabAddProfile.setOnClickListener {
            ProfileEditDialogFragment.newInstance(null).show(supportFragmentManager, "add_profile")
        }
    }

    private fun setupVpnButton() {
        binding.btnConnect.setOnClickListener {
            when (viewModel.vpnStatus.value) {
                VpnStatus.CONNECTED -> VpnManager.stopVpn(this)
                VpnStatus.DISCONNECTED, VpnStatus.ERROR, null -> connectVpn()
                else -> { /* busy */ }
            }
        }
    }

    private fun connectVpn() {
        val profile = viewModel.getActiveProfile()
        if (profile == null) {
            Toast.makeText(this, R.string.no_profile_selected, Toast.LENGTH_SHORT).show()
            return
        }
        if (!profile.isValid) {
            Toast.makeText(this, R.string.profile_invalid, Toast.LENGTH_SHORT).show()
            return
        }

        val prepareIntent = VpnManager.prepareVpn(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            startVpnWithActiveProfile()
        }
    }

    private fun startVpnWithActiveProfile() {
        val profile = viewModel.getActiveProfile() ?: return
        VpnManager.startVpn(this, profile)
    }

    private fun observeViewModel() {
        viewModel.vpnStatus.observe(this) { status ->
            updateVpnUi(status)
        }

        viewModel.profiles.observe(this) { profiles ->
            profileAdapter.submitList(profiles)
            binding.tvEmptyProfiles.visibility = if (profiles.isEmpty()) View.VISIBLE else View.GONE
        }

        viewModel.activeProfile.observe(this) { profile ->
            if (profile != null) {
                binding.tvActiveProfile.text = getString(R.string.active_profile, profile.name)
                binding.tvActiveProfile.visibility = View.VISIBLE
            } else {
                binding.tvActiveProfile.visibility = View.GONE
            }
        }
    }

    private fun updateVpnUi(status: VpnStatus) {
        when (status) {
            VpnStatus.CONNECTED -> {
                binding.btnConnect.text = getString(R.string.disconnect)
                binding.btnConnect.isEnabled = true
                binding.statusIndicator.setImageResource(R.drawable.ic_status_connected)
                binding.tvStatus.text = getString(R.string.status_connected)
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_connected))
            }
            VpnStatus.CONNECTING -> {
                binding.btnConnect.text = getString(R.string.connecting)
                binding.btnConnect.isEnabled = false
                binding.statusIndicator.setImageResource(R.drawable.ic_status_connecting)
                binding.tvStatus.text = getString(R.string.status_connecting)
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_connecting))
            }
            VpnStatus.DISCONNECTING -> {
                binding.btnConnect.text = getString(R.string.disconnecting)
                binding.btnConnect.isEnabled = false
                binding.statusIndicator.setImageResource(R.drawable.ic_status_connecting)
                binding.tvStatus.text = getString(R.string.status_disconnecting)
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_connecting))
            }
            VpnStatus.ERROR -> {
                binding.btnConnect.text = getString(R.string.connect)
                binding.btnConnect.isEnabled = true
                binding.statusIndicator.setImageResource(R.drawable.ic_status_error)
                binding.tvStatus.text = getString(R.string.status_error)
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_error))
            }
            VpnStatus.DISCONNECTED -> {
                binding.btnConnect.text = getString(R.string.connect)
                binding.btnConnect.isEnabled = true
                binding.statusIndicator.setImageResource(R.drawable.ic_status_disconnected)
                binding.tvStatus.text = getString(R.string.status_disconnected)
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_disconnected))
            }
        }
    }
}
