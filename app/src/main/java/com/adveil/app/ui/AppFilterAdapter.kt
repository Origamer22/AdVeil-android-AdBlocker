package com.adveil.app.ui

import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.adveil.app.databinding.ItemAppFilterBinding

data class AppFilterItem(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val isActive: Boolean
)

class AppFilterAdapter(
    private val onToggleApp: (packageName: String, active: Boolean) -> Unit
) : ListAdapter<AppFilterItem, AppFilterAdapter.ViewHolder>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAppFilterBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(
        private val binding: ItemAppFilterBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AppFilterItem) {
            binding.tvAppName.text = item.label
            binding.tvPackageName.text = item.packageName
            binding.ivAppIcon.setImageDrawable(item.icon)

            binding.switchAppActive.setOnCheckedChangeListener(null)
            binding.switchAppActive.isChecked = item.isActive
            binding.switchAppActive.contentDescription = item.label
            binding.switchAppActive.setOnCheckedChangeListener { _, isChecked ->
                onToggleApp(item.packageName, isChecked)
            }

            binding.root.setOnClickListener {
                binding.switchAppActive.toggle()
            }
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<AppFilterItem>() {
            override fun areItemsTheSame(oldItem: AppFilterItem, newItem: AppFilterItem): Boolean {
                return oldItem.packageName == newItem.packageName
            }

            override fun areContentsTheSame(oldItem: AppFilterItem, newItem: AppFilterItem): Boolean {
                return oldItem.packageName == newItem.packageName &&
                    oldItem.label == newItem.label &&
                    oldItem.isActive == newItem.isActive
            }
        }
    }
}
