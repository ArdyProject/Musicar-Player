package com.musicar.player.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.musicar.player.R
import com.musicar.player.data.AudioTrack
import com.musicar.player.data.PreferencesManager
import com.musicar.player.databinding.ItemTrackBinding
import com.musicar.player.util.AudioCoverModel

class TrackAdapter(
    private val onTrackClick: (AudioTrack, Int) -> Unit,
    private val onFavoriteClick: (AudioTrack) -> Unit
) : ListAdapter<AudioTrack, TrackAdapter.TrackViewHolder>(DiffCallback) {

    var currentPlayingId: Long = -1L
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TrackViewHolder {
        val binding = ItemTrackBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return TrackViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TrackViewHolder, position: Int) {
        holder.bind(getItem(position), position)
    }

    inner class TrackViewHolder(
        private val binding: ItemTrackBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(track: AudioTrack, position: Int) {
            val ctx = binding.root.context
            val isCurrent = track.id == currentPlayingId

            binding.tvTitle.text = track.title
            binding.tvSubtitle.text = "${track.artist} • ${track.album}"
            binding.tvDuration.text = track.formattedDuration()
            binding.tvLrcBadge.visibility = if (track.hasLyrics) View.VISIBLE else View.GONE

            binding.tvTitle.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (isCurrent) R.color.accent_emerald else R.color.text_primary
                )
            )
            binding.viewPlayingIndicator.visibility = if (isCurrent) View.VISIBLE else View.GONE

            binding.ivAlbumArt.load(AudioCoverModel(track.contentUri, track.albumArtUri)) {
                crossfade(true)
                placeholder(R.drawable.ic_music_note)
                error(R.drawable.ic_music_note)
            }

            val isFav = PreferencesManager.isFavorite(track.id)
            binding.btnFavorite.setImageResource(
                if (isFav) R.drawable.ic_favorite else R.drawable.ic_favorite_border
            )
            binding.btnFavorite.setColorFilter(
                ContextCompat.getColor(
                    ctx,
                    if (isFav) R.color.accent_emerald else R.color.text_secondary
                )
            )

            binding.root.setOnClickListener { onTrackClick(track, position) }
            binding.btnFavorite.setOnClickListener {
                onFavoriteClick(track)
                notifyItemChanged(position)
            }
        }
    }

    companion object DiffCallback : DiffUtil.ItemCallback<AudioTrack>() {
        override fun areItemsTheSame(oldItem: AudioTrack, newItem: AudioTrack): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: AudioTrack, newItem: AudioTrack): Boolean =
            oldItem == newItem
    }
}
