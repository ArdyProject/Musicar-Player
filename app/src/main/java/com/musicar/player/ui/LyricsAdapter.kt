package com.musicar.player.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.musicar.player.R
import com.musicar.player.data.LyricLine
import com.musicar.player.databinding.ItemLyricLineBinding

class LyricsAdapter(
    private val onLineClick: (LyricLine) -> Unit
) : RecyclerView.Adapter<LyricsAdapter.LyricViewHolder>() {

    private var lines: List<LyricLine> = emptyList()
    var activeIndex: Int = -1
        private set

    fun submitLyrics(newLines: List<LyricLine>) {
        lines = newLines
        activeIndex = -1
        notifyDataSetChanged()
    }

    fun updateActiveIndex(newIndex: Int): Boolean {
        if (newIndex == activeIndex || newIndex !in lines.indices) return false
        val oldIndex = activeIndex
        activeIndex = newIndex
        if (oldIndex in lines.indices) notifyItemChanged(oldIndex)
        notifyItemChanged(newIndex)
        return true
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LyricViewHolder {
        val binding = ItemLyricLineBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return LyricViewHolder(binding)
    }

    override fun onBindViewHolder(holder: LyricViewHolder, position: Int) {
        holder.bind(lines[position], position == activeIndex)
    }

    override fun getItemCount(): Int = lines.size

    inner class LyricViewHolder(
        private val binding: ItemLyricLineBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(line: LyricLine, isActive: Boolean) {
            val ctx = binding.root.context
            binding.tvLyricText.text = line.text

            if (isActive) {
                binding.tvLyricText.setTextColor(ContextCompat.getColor(ctx, R.color.accent_emerald_light))
                binding.tvLyricText.textSize = 18f
                binding.tvLyricText.setTypeface(null, Typeface.BOLD)
                binding.tvLyricText.alpha = 1.0f
            } else {
                binding.tvLyricText.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                binding.tvLyricText.textSize = 15f
                binding.tvLyricText.setTypeface(null, Typeface.NORMAL)
                binding.tvLyricText.alpha = 0.72f
            }

            binding.root.setOnClickListener {
                onLineClick(line)
            }
        }
    }
}
