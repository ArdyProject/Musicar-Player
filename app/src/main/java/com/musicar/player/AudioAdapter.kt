package com.musicar.player

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.musicar.player.databinding.ItemSongBinding
import java.util.Locale

class AudioAdapter(
    private val songs: List<Song>,
    private val listener: OnItemClickListener
) : RecyclerView.Adapter<AudioAdapter.SongViewHolder>() {

    var selectedPosition = -1

    interface OnItemClickListener {
        fun onItemClick(position: Int)
    }

    inner class SongViewHolder(val binding: ItemSongBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongViewHolder {
        val binding = ItemSongBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return SongViewHolder(binding)
    }

    override fun getItemCount(): Int = songs.size

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: SongViewHolder, position: Int) {
        val song = songs[position]
        holder.binding.txtTitle.text = song.title
        holder.binding.txtArtist.text = "${song.artist} • ${formatDuration(song.duration)}"
        holder.binding.root.isSelected = position == selectedPosition
        holder.binding.root.setOnClickListener { listener.onItemClick(position) }
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = ms / 1000
        val min = totalSec / 60
        val sec = totalSec % 60
        return String.format(Locale.getDefault(), "%d:%02d", min, sec)
    }
}
