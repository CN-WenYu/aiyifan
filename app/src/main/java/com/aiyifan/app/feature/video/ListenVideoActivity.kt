package com.aiyifan.app.feature.video

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.ui.PressFeedbackTier
import com.aiyifan.app.core.ui.applySystemBarsPadding
import com.aiyifan.app.core.ui.attachPressFeedback
import com.aiyifan.app.core.ui.setupEdgeToEdge
import com.aiyifan.app.databinding.ActivityListenVideoBinding
import com.bumptech.glide.Glide
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class ListenVideoActivity : AppCompatActivity() {
    private lateinit var binding: ActivityListenVideoBinding
    private lateinit var controller: VideoPlaybackController
    private val listeningId get() = intent.getStringExtra(EXTRA_LISTENING_ID)
    private var removeStateListener: (() -> Unit)? = null
    private var coverUrl: String? = null
    private var switchFailed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = AppGraph.videoPlaybackController
        if (!ownsListeningSession()) {
            finish()
            return
        }
        binding = ActivityListenVideoBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.cover.clipToOutline = true
        setupEdgeToEdge()
        binding.root.applySystemBarsPadding(left = true, top = true, right = true, bottom = true)
        binding.controls.doOnLayout { resizeCover() }
        binding.root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> resizeCover() }
        binding.previousEpisode.attachPressFeedback(PressFeedbackTier.ICON)
        binding.nextEpisode.attachPressFeedback(PressFeedbackTier.ICON)
        binding.playPause.attachPressFeedback(PressFeedbackTier.ICON)
        binding.previousEpisode.setOnClickListener { switchEpisode(-1) }
        binding.nextEpisode.setOnClickListener { switchEpisode(1) }
        binding.playPause.setOnClickListener { togglePlayback() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
                listeningId?.let(controller::endListening)
            }
        })
    }

    override fun onStart() {
        super.onStart()
        if (isFinishing) return
        removeStateListener = controller.addStateListener(::render)
    }

    override fun onStop() {
        removeStateListener?.invoke()
        removeStateListener = null
        super.onStop()
    }

    private fun render() {
        if (!ownsListeningSession()) {
            finish()
            return
        }
        val failure = controller.animePlaybackFailure?.takeIf { it.detail?.mediaKey == controller.requestedMediaKey }
        val detail = controller.activeSession?.detail ?: failure?.detail ?: return
        if (coverUrl != detail.coverUrl) {
            coverUrl = detail.coverUrl
            binding.cover.contentDescription = detail.title
            Glide.with(this).load(detail.coverUrl).placeholder(R.drawable.bg_poster)
                .error(R.drawable.bg_poster).into(binding.cover)
        }
        val hasError = controller.hasPlaybackError || failure != null
        val playing = !hasError && controller.playWhenReady && !controller.isPlaybackEnded
        binding.playPause.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        binding.playPause.contentDescription = getString(if (playing) R.string.listen_video_pause else R.string.listen_video_play)
        binding.playPause.isEnabled = (controller.isPrepared || failure != null) && !controller.isLoading
        binding.previousEpisode.isEnabled = controller.canSwitchListeningEpisode(-1)
        binding.nextEpisode.isEnabled = controller.canSwitchListeningEpisode(1)
        binding.previousEpisode.alpha = if (binding.previousEpisode.isEnabled) 1f else 0.38f
        binding.nextEpisode.alpha = if (binding.nextEpisode.isEnabled) 1f else 0.38f
        if (!switchFailed && hasError) showPlaybackFailure()
        switchFailed = hasError
    }

    private fun switchEpisode(offset: Int) {
        if (!ownsListeningSession()) return
        lifecycleScope.launch {
            if (controller.switchListeningEpisode(offset) is EpisodeSwitchResult.Failed &&
                ownsListeningSession() && !switchFailed
            ) showPlaybackFailure()
        }
    }

    private fun togglePlayback() {
        if (!ownsListeningSession()) return
        val failure = controller.animePlaybackFailure?.takeIf { it.detail?.mediaKey == controller.requestedMediaKey }
        if (!controller.hasPlaybackError && failure == null) {
            if (!controller.replayCurrentEpisode()) controller.togglePlayPause()
            return
        }
        if (failure != null) {
            val failedDetail = failure.detail ?: controller.activeSession?.detail ?: return
            lifecycleScope.launch {
                val result = controller.loadEpisode(
                    failedDetail,
                    failure.episode,
                    failure.resumePositionMs,
                    startPlaying = true,
                    savedDurationMs = failure.savedDurationMs,
                )
                if (!ownsListeningSession()) return@launch
                if (result is EpisodeSwitchResult.Failed) showPlaybackFailure()
                if (result is EpisodeSwitchResult.Switched && !controller.playWhenReady) controller.togglePlayPause()
            }
            return
        }
        val current = controller.activeSession ?: return
        lifecycleScope.launch {
            val position = controller.currentPositionMs
            val offlineId = current.offlineDownloadId?.takeIf { controller.isOffline }
            val result = if (offlineId != null) {
                controller.loadOfflineDownload(offlineId, position)
            } else {
                controller.loadEpisode(current.detail, current.episode, position, startPlaying = true)
            }
            if (!ownsListeningSession()) return@launch
            if (result is EpisodeSwitchResult.Failed) showPlaybackFailure()
            if (result is EpisodeSwitchResult.Switched && !controller.playWhenReady) controller.togglePlayPause()
        }
    }

    private fun showPlaybackFailure() =
        Toast.makeText(this, R.string.listen_video_playback_failed, Toast.LENGTH_SHORT).show()

    private fun ownsListeningSession() =
        controller.isListening && listeningId != null && controller.listeningId == listeningId

    private fun resizeCover() {
        val root = binding.root
        val maxWidth = resources.getDimensionPixelSize(R.dimen.listen_video_cover_max_width)
        val gap = resources.getDimensionPixelSize(R.dimen.dp_24)
        val availableWidth = (root.width - root.paddingLeft - root.paddingRight).coerceAtLeast(0)
        val availableHeight = (root.height - root.paddingTop - root.paddingBottom - binding.controls.height - gap)
            .coerceAtLeast(0)
        val width = minOf(maxWidth, availableWidth, availableHeight * 2 / 3)
        val height = (width * 1.5f).roundToInt()
        if (binding.cover.layoutParams.width != width || binding.cover.layoutParams.height != height) {
            binding.cover.updateLayoutParams {
                this.width = width
                this.height = height
            }
        }
    }

    companion object {
        internal const val EXTRA_LISTENING_ID = "listeningId"

        internal fun intent(context: Context, id: String) =
            Intent(context, ListenVideoActivity::class.java).putExtra(EXTRA_LISTENING_ID, id)
    }
}
