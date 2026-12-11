package com.ennbi.khanqah

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

private const val RETRY_DELAY_MS = 2_000L
private const val MAX_RETRIES = 20

class LiveStreamPlayer {
    var player: ExoPlayer? = null
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var retries = 0

    fun ensure(url: String, context: Context) {
        if (player != null) return
        retries = 0
        player = ExoPlayer.Builder(context.applicationContext).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            addListener(object : Player.Listener {
                // The playlist can be missing for the first seconds of a broadcast (the relay has not
                // written a segment yet), and the network can blip later. Try again instead of giving up.
                override fun onPlayerError(error: PlaybackException) {
                    if (retries++ >= MAX_RETRIES) return
                    handler.postDelayed({
                        if (player === this@apply) { prepare(); play() }
                    }, RETRY_DELAY_MS)
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) retries = 0
                }
            })
            prepare()
            play()
        }
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }
}
