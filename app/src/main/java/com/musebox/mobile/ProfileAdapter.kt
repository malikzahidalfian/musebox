package com.musebox.mobile

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.musebox.mobile.databinding.ItemProfileBinding

class ProfileAdapter(
    private val onOpen: (MuseProfile) -> Unit,
    private val onEdit: (MuseProfile) -> Unit,
    private val onDelete: (MuseProfile) -> Unit
) : RecyclerView.Adapter<ProfileAdapter.ProfileViewHolder>() {

    private var items: List<MuseProfile> = emptyList()

    fun submitList(newItems: List<MuseProfile>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProfileViewHolder {
        val binding = ItemProfileBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ProfileViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ProfileViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ProfileViewHolder(
        private val binding: ItemProfileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(profile: MuseProfile) {
            binding.tvProfileName.text = profile.name

            if (profile.museAccount.isNotBlank()) {
                binding.tvProfileAccount.visibility = View.VISIBLE
                binding.tvProfileAccount.text = profile.museAccount
            } else {
                binding.tvProfileAccount.visibility = View.GONE
            }

            binding.btnOpen.setOnClickListener { onOpen(profile) }
            binding.btnEdit.setOnClickListener { onEdit(profile) }
            binding.btnDelete.setOnClickListener { onDelete(profile) }
        }
    }
}
