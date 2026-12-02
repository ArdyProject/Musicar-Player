package com.musicar.player.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.musicar.player.R
import com.musicar.player.databinding.ItemLyricLineBinding
import com.musicar.player.lyrics.LrcLine

class LyricsAdapter(
    private val onLineClick: (LrcLine) -> Unit
) : RecyclerView.Adapter<LyricsAdapter.LyricViewHolder>() {

    private var lines: List<LrcLine> = emptyList()
    var activeIndex: Int = -1
        set(value) {
            if (field != value) {
                val old = field
                field = value
                if (old in lines.indices) notifyItemChanged(old)
                if (value in lines.indices) notifyItemChanged(value)
            }
        }

    fun submitLyrics(newLines: List<LrcLine>) {
        lines = newLines
        activeIndex = -1
        notifyDataSetChanged()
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

        fun bind(line: LrcLine, isActive: Boolean) {
            val ctx = binding.root.context
            binding.tvLyricLine.text = line.text

            if (isActive) {
                binding.tvLyricLine.setTextColor(
                    ContextCompat.getColor(ctx, R.color.accent_emerald_light)
                )
                binding.tvLyricLine.textSize = 18.5f
                binding.tvLyricLine.setTypeface(null, Typeface.BOLD)
                binding.tvLyricLine.alpha = 1.0f
            } else {
                binding.tvLyricLine.setTextColor(
                    ContextCompat.getColor(ctx, R.color.text_primary)
                )
                binding.tvLyricLine.textSize = 14.5f
                binding.tvLyricLine.setTypeface(null, Typeface.NORMAL)
                binding.tvLyricLine.alpha = 0.62f
            }

            binding.root.setOnClickListener {
                onLineClick(line)
            }
        }
    }
}
