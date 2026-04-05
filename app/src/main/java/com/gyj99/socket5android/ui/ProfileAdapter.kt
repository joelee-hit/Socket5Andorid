package com.gyj99.socket5android.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.gyj99.socket5android.R
import com.gyj99.socket5android.databinding.ItemProfileBinding
import com.gyj99.socket5android.model.ProxyConfig

class ProfileAdapter(
    private val onSelect: (ProxyConfig) -> Unit,
    private val onEdit: (ProxyConfig) -> Unit,
    private val onDelete: (ProxyConfig) -> Unit
) : ListAdapter<ProxyConfig, ProfileAdapter.ViewHolder>(DIFF_CALLBACK) {

    companion object {
        val DIFF_CALLBACK = object : DiffUtil.ItemCallback<ProxyConfig>() {
            override fun areItemsTheSame(a: ProxyConfig, b: ProxyConfig) = a.id == b.id
            override fun areContentsTheSame(a: ProxyConfig, b: ProxyConfig) = a == b
        }
    }

    inner class ViewHolder(private val binding: ItemProfileBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(config: ProxyConfig) {
            binding.tvProfileName.text = config.name.ifEmpty { config.host }
            binding.tvProfileType.text = config.type.displayName
            binding.tvProfileAddress.text = "${config.host}:${config.port}"
            if (config.requiresAuth) {
                binding.ivAuth.setImageResource(R.drawable.ic_lock)
            } else {
                binding.ivAuth.setImageResource(R.drawable.ic_lock_open)
            }

            binding.root.setOnClickListener { onSelect(config) }
            binding.btnEdit.setOnClickListener { onEdit(config) }
            binding.btnDelete.setOnClickListener { onDelete(config) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemProfileBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }
}
