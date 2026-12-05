package com.aiyifan.app.feature.video

import com.aiyifan.app.core.startup.AppMode
import com.aiyifan.app.core.startup.StartupSession
import com.aiyifan.app.feature.startup.StartupActivity

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.view.MotionEvent
import android.view.Gravity
import android.view.View
import android.view.ViewConfiguration
import android.media.AudioManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ImageButton
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.anime.AnimeLineKey
import com.aiyifan.app.core.data.anime.AnimePlaybackLine
import com.aiyifan.app.core.data.anime.isAnimeKey
import com.aiyifan.app.feature.download.DownloadSelectionDialog
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.ui.CommentAdapter
import com.aiyifan.app.core.ui.EpisodeAdapter
import com.aiyifan.app.core.ui.FullscreenLockState
import com.aiyifan.app.core.ui.VideoListAdapter
import com.aiyifan.app.core.ui.applySystemBarsPadding
import com.aiyifan.app.core.ui.gridSpansFor
import com.aiyifan.app.core.ui.setupEdgeToEdge
import com.aiyifan.app.core.ui.ScreenOffPlaybackObserver
import com.aiyifan.app.databinding.ActivityVideoPlayerBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlin.math.abs

class VideoPlayerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityVideoPlayerBinding
    private lateinit var playbackController: VideoPlaybackController
    private var playbackSelectionToken = -1L
    private var offlineErrorShown = false
    private val offlineDownloadId: String? get() = intent.getStringExtra(EXTRA_DOWNLOAD_ID)
    private var detail: VideoDetail? = null
    private var selectedEpisode: Episode? = null
    private var playingEpisode: Episode? = null
    private lateinit var episodeAdapter: EpisodeAdapter
    private var isFullScreen = false
    private var isInAppMiniPlayerVisible = false
    private var restoreMiniPlayerOnStart = false
    private var controllerVisibility = View.GONE
    private lateinit var autoSkipPreferenceStore: AutoSkipPreferenceStore
    private var removePositionListener: (() -> Unit)? = null
    private var removeStateListener: (() -> Unit)? = null
    private var playbackJob: Job? = null
    private var automaticAdvanceJob: Job? = null
    private var detailJob: Job? = null
    private var animeDetailFailed = false
    private var animeDetailConfigMissing = false
    private var preferredAnimeSite: String? = null
    private var shownAnimeLine: AnimeLineKey? = null
    private var shownAnimeLineText: String? = null
    private var sourceLabelJob: Job? = null
    private var sourceSheet: AnimePlaybackSourceSheet? = null
    private var sourceSheetEpisodeKey: String? = null
    private var autoPlayAnimeRequested = false
    private var overlayHandoffPending = false
    private var openingOverlaySettings = false
    private var overlayRequestId = 0L
    private var pendingOverlayStart: Intent? = null
    private val overlayPermissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Granting permission never starts playback or opens a window by itself.
        openingOverlaySettings = false
    }
    private var playerBrightness = -1f
    private var sleepTimerDialog: com.google.android.material.bottomsheet.BottomSheetDialog? = null
    private var seriesSkipSheet: com.google.android.material.bottomsheet.BottomSheetDialog? = null
    private var restorePipLayout: (() -> Unit)? = null
    private val fullscreenLockState = FullscreenLockState()
    private val unlockPromptHideRunnable = Runnable {
        fullscreenLockState.hideUnlockPrompt()
        renderFullscreenLock()
    }
    private val gestureFeedbackHideRunnable = Runnable { binding.playerGestureFeedback.isVisible = false }

    @UnstableApi
    override fun onCreate(savedInstanceState: Bundle?) {
        if (StartupSession.mode != AppMode.ONLINE) {
            super.onCreate(null)
            StartupActivity.restart(this)
            return
        }
        super.onCreate(savedInstanceState)
        autoPlayAnimeRequested = savedInstanceState?.getBoolean(EXTRA_AUTO_PLAY_ANIME) ?: intent.requestsAnimeAutoPlay()
        preferredAnimeSite = intent.getStringExtra(EXTRA_ANIME_SOURCE)
        setupEdgeToEdge()
        binding = ActivityVideoPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        playbackController = AppGraph.videoPlaybackController
        autoSkipPreferenceStore = AutoSkipPreferenceStore(this)
        binding.pageContent.applySystemBarsPadding(
            left = true,
            right = true,
            bottom = true,
            shouldApply = { restorePipLayout == null && FullScreenInsetsPolicy.shouldApplyPageInsets(isFullScreen) },
        )
        binding.playerTopBar.applySystemBarsPadding(top = true, growHeight = true)

        binding.backButton.setOnClickListener { handleBack() }
        binding.fullScreenButton.setOnClickListener { setFullScreen(!isFullScreen) }
        binding.fullScreenBackButton.setOnClickListener { setFullScreen(false) }
        binding.fullScreenLockButton.setOnClickListener {
            if (!isFullScreen || restorePipLayout != null) return@setOnClickListener
            fullscreenLockState.lock()
            renderFullscreenLock()
        }
        binding.fullScreenLockOverlay.setOnClickListener {
            binding.root.removeCallbacks(unlockPromptHideRunnable)
            if (fullscreenLockState.value == FullscreenLockState.Value.UNLOCK_PROMPT) {
                fullscreenLockState.hideUnlockPrompt()
            } else {
                fullscreenLockState.revealUnlockPrompt()
                binding.root.postDelayed(unlockPromptHideRunnable, FullscreenLockState.UNLOCK_PROMPT_TIMEOUT_MS)
            }
            renderFullscreenLock()
        }
        binding.fullScreenUnlockButton.setOnClickListener {
            fullscreenLockState.unlock()
            renderFullscreenLock()
            binding.playerView.showController()
        }
        binding.playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { controllerVisibility ->
                this.controllerVisibility = controllerVisibility
                updateFullScreenTitleBar()
            },
        )
        binding.playerView.setOnTouchListener(PlayerGestureTouchListener())
        PlayerSettingsSheet(this, binding.playerView) {
            if ((detail?.episodes?.size ?: 0) > 1) R.string.series_skip_title to ::showSeriesSkipSheet else null
        }
        binding.playerView.findViewById<ImageButton>(R.id.playerPreviousEpisodeButton).setOnClickListener { switchEpisode(-1) }
        binding.playerView.findViewById<ImageButton>(R.id.playerNextEpisodeButton).setOnClickListener { switchEpisode(1) }
        binding.playerView.findViewById<View>(R.id.playerSleepTimerButton).setOnClickListener { showSleepTimer() }
        binding.inAppMiniSleepTimerButton.setOnClickListener { showSleepTimer() }
        // 三个动作按钮的底色由 styles.xml 的 EpisodeActionButton / .Primary 决定。
        // 之前在这里把 backgroundTintList 清成 null 想让形状 drawable 生效，结果把橙底一起清成纯黑；
        // 现在样式里直接用 backgroundTint，不要在代码里再覆盖一次，否则改样式不会有任何效果。
        binding.downloadButton.setOnClickListener {
            detail?.takeUnless { playbackController.isOffline }
                ?.let { DownloadSelectionDialog.show(this, it) }
        }
        binding.animePlaybackRetry.setOnClickListener { retryAnimePlayback() }
        binding.animePlaybackSource.isVisible = offlineDownloadId == null && intent.getStringExtra(EXTRA_MEDIA_KEY).orEmpty().isAnimeKey()
        binding.animePlaybackSource.setOnClickListener { selectAnimeSource() }
        binding.floatingWindowButton.setOnClickListener { showFloatingPresentation() }
        binding.autoSkipIntroOutroSwitch.apply {
            isChecked = autoSkipPreferenceStore.isEnabled()
            setOnCheckedChangeListener { _, isChecked ->
                autoSkipPreferenceStore.setEnabled(isChecked)
                renderNextEpisodeHint()
                renderSkipRow(detail)
            }
        }
        binding.seriesSkipSettingsButton.setOnClickListener { showSeriesSkipSheet() }
        binding.inAppMiniPlayPauseButton.setOnClickListener {
            playbackController.togglePlayPause()
            updateInAppMiniPlayPauseButton()
        }
        binding.inAppMiniCloseButton.setOnClickListener { closePlayback() }
        binding.inAppMiniRewindButton.setOnClickListener { playbackController.seekBy(-10_000L) }
        binding.inAppMiniForwardButton.setOnClickListener { playbackController.seekBy(10_000L) }
        binding.inAppMiniPlayer.configureResize(binding.inAppMiniResizeHandle, ::resizeInAppMiniPlayer)
        binding.root.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val sizeChanged = right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop
            if (isInAppMiniPlayerVisible && sizeChanged) {
                binding.inAppMiniPlayer.post { resizeInAppMiniPlayer(binding.inAppMiniPlayer.layoutParams.width) }
            }
            // 普通播放态高度跟随宽度，旋转或分屏改变尺寸后需要重算
            if (sizeChanged && !isFullScreen && !isInAppMiniPlayerVisible &&
                binding.playerContainer.layoutParams.height > 0
            ) {
                binding.playerContainer.post {
                    if (isFullScreen || binding.playerContainer.layoutParams.height <= 0) return@post
                    (binding.playerContainer.layoutParams as LinearLayout.LayoutParams).apply {
                        height = normalPlayerHeight()
                        binding.playerContainer.layoutParams = this
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBack()
            }
        })
        setupStaticLists()
    }

    override fun onStart() {
        super.onStart()
        if (!::binding.isInitialized) return
        if (playbackController.isReleased) playbackController = AppGraph.videoPlaybackController
        if (playbackController.hasOverlayOwner) {
            playbackController.hasOverlayOwner = false
            stopService(FloatingPlayerService.intent(this))
        }
        val mediaKey = intent.getStringExtra(EXTRA_MEDIA_KEY).orEmpty()
        val needsLoad = playbackController.requestedMediaKey != mediaKey ||
            playbackController.requestedOfflineDownloadId != offlineDownloadId ||
            playbackController.activeSession == null && !playbackController.isLoading
        playbackController.openVideo(mediaKey, offlineDownloadId)
        playbackSelectionToken = playbackController.selectionToken
        window.attributes = window.attributes.apply { screenBrightness = playerBrightness }
        registerPositionListener()
        removeStateListener = playbackController.addStateListener {
            if (playbackSelectionToken != playbackController.selectionToken) return@addStateListener
            if (playbackController.wasOfflineDownloadRemoved && offlineDownloadId != null) {
                Toast.makeText(this, R.string.offline_playback_removed, Toast.LENGTH_SHORT).show()
                finish()
                return@addStateListener
            }
            showOfflinePlaybackError()
            if (playbackController.hasPlaybackError) resetFullscreenLock()
            val timerLabel = SleepTimerDialog.label(this, playbackController.sleepTimerState)
            binding.playerView.findViewById<android.widget.TextView>(R.id.playerSleepTimerButton).text = timerLabel
            binding.inAppMiniSleepTimerButton.text = timerLabel
            syncFromActivePlaybackSession()
            renderAnimePlaybackRetry()
            updateEpisodeButtons()
            updateInAppMiniPlayPauseButton()
            renderNextEpisodeHint()
            if (playbackController.isPlaybackEnded) {
                resetFullscreenLock()
                advanceEpisodeAutomatically()
            }
        }
        syncFromActivePlaybackSession()
        renderAnimePlaybackRetry()
        if (needsLoad) {
            loadRequestedDetail(mediaKey)
        } else if (autoPlayAnimeRequested && !playbackController.isLoading) {
            loadDetail(mediaKey)
        }
        val recovery = FloatingPlayerRecovery.consumePosition(this)
        if (playbackController.activeSession?.detail?.mediaKey == intent.getStringExtra(EXTRA_MEDIA_KEY)) {
            if (recovery != null || playbackController.hasOverlayOwner) {
                playbackController.hasOverlayOwner = false
                stopService(FloatingPlayerService.intent(this))
            }
            attachPlayerToCurrentSurface()
        }
        if (restoreMiniPlayerOnStart && !isInPictureInPictureMode) {
            restoreMiniPlayerOnStart = false
            showInAppMiniPlayer()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        cancelPendingOverlayStart()
        resetFullscreenLock()
        setIntent(intent)
        preferredAnimeSite = intent.getStringExtra(EXTRA_ANIME_SOURCE)
        sourceSheet?.dismiss()
        autoPlayAnimeRequested = intent.requestsAnimeAutoPlay()
        detailJob?.cancel()
        playbackJob?.cancel()
        automaticAdvanceJob?.cancel()
        detail = null
        playingEpisode = null
        selectedEpisode = null
        offlineErrorShown = false
        playbackController.openVideo(intent.getStringExtra(EXTRA_MEDIA_KEY).orEmpty(), offlineDownloadId)
        playbackSelectionToken = playbackController.selectionToken
        loadRequestedDetail(intent.getStringExtra(EXTRA_MEDIA_KEY).orEmpty())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(EXTRA_AUTO_PLAY_ANIME, autoPlayAnimeRequested)
    }

    private fun Intent.requestsAnimeAutoPlay(): Boolean =
        getBooleanExtra(EXTRA_AUTO_PLAY_ANIME, false) &&
            getStringExtra(EXTRA_MEDIA_KEY)?.isAnimeKey() == true &&
            getStringExtra(EXTRA_DOWNLOAD_ID) == null

    private fun ownsPlaybackSelection(): Boolean =
        playbackSelectionToken == playbackController.selectionToken &&
        playbackController.requestedMediaKey == intent.getStringExtra(EXTRA_MEDIA_KEY) &&
            playbackController.requestedOfflineDownloadId == offlineDownloadId

    private fun loadRequestedDetail(mediaKey: String) {
        binding.playerEpisodeTotal.isVisible = false
        val downloadId = offlineDownloadId
        binding.animePlaybackSource.isVisible = downloadId == null && mediaKey.isAnimeKey()
        binding.downloadButton.isVisible = downloadId == null
        if (downloadId == null) {
            loadDetail(mediaKey)
        } else {
            if (playbackController.activeSession?.offlineDownloadId == downloadId) {
                syncFromActivePlaybackSession()
                attachPlayerToCurrentSurface()
                return
            }
            detailJob?.cancel()
            val token = playbackSelectionToken
            binding.title.setText(R.string.video_loading)
            detailJob = lifecycleScope.launch {
                try {
                    AppGraph.downloadRepository.awaitLoaded()
                    val history = AppGraph.catalogRepository.latestHistory(setOf(mediaKey))[mediaKey]
                    if (token != playbackController.selectionToken || offlineDownloadId != downloadId) return@launch
                    val cachedEpisode = AppGraph.downloadRepository.get(downloadId)?.metadata?.episode
                    val position = history?.takeIf { it.episodeKey == cachedEpisode?.episodeKey }?.progressMs ?: 0L
                    val result = playbackController.loadOfflineDownload(downloadId, position)
                    handleEpisodeResult(result)
                    if (result is EpisodeSwitchResult.Failed) finish()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    if (token != playbackController.selectionToken) return@launch
                    Toast.makeText(this@VideoPlayerActivity, R.string.offline_playback_unavailable, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
    }

    private fun showOfflinePlaybackError() {
        if (!playbackController.hasOfflinePlaybackError) {
            offlineErrorShown = false
        } else if (!offlineErrorShown) {
            offlineErrorShown = true
            Toast.makeText(this, R.string.offline_playback_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun setupStaticLists() {
        episodeAdapter = EpisodeAdapter { episode ->
            detail?.let { currentDetail ->
                loadEpisodePlayback(currentDetail, episode)
            }
        }
        binding.episodeRecycler.adapter = episodeAdapter
        binding.episodeAllButton.setOnClickListener { showEpisodePicker() }
        binding.root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, oldBottom ->
            // Rotation or a split-screen resize changes the listing geometry while the window is live.
            // 清单声明了 configChanges，旋转不会重建 Activity，所以列宽和播放器高度都要在这里重算；
            // 否则平板从竖屏转横屏后详情列还按旧窗口宽度限宽，文字会贴到屏幕边缘。
            applyDetailContentWidth()
            applyEpisodeLayout(detail)
            if (oldBottom > 0) renderEpisodeSelection()
        }
        applyDetailContentWidth()

        binding.relatedRecycler.layoutManager = LinearLayoutManager(this)
        binding.commentRecycler.layoutManager = LinearLayoutManager(this)
    }

    /**
     * 选集轨是横向的，形态不再按内容分叉：有剧名时卡片自然变宽，
     * 只有序号时收到最小宽。这里只负责告诉适配器要不要第二行。
     */
    private fun applyEpisodeLayout(source: VideoDetail?) {
        episodeAdapter.setTitled(source?.hasTitledEpisodes == true)
        val recycler = binding.episodeRecycler
        if (recycler.layoutManager !is LinearLayoutManager ||
            (recycler.layoutManager as? GridLayoutManager) != null
        ) {
            recycler.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
            // 轨道内边距用内边距而不是条目 margin：首尾卡片才能和内容列对齐，
            // 并且滚动到末端时最后一张不会被裁掉。
            // contentColumn 自身已有 16dp 水平内边距，这里不能再加，否则首张卡片会比标题多缩进。
            val edge = resources.getDimensionPixelSize(R.dimen.episode_rail_padding)
            recycler.setPadding(edge, 0, edge, 0)
            recycler.clipToPadding = false
        }
    }

    /** 把当前集滚到轨道正中；靠近两端时夹住，避免留白。 */
    private fun centerEpisodeRail() {
        val position = episodeAdapter.selectedPosition()
        if (position < 0) return
        val recycler = binding.episodeRecycler
        val manager = recycler.layoutManager as? LinearLayoutManager ?: return
        recycler.post {
            if (!::binding.isInitialized) return@post
            val child = manager.findViewByPosition(position)
            val offset = if (child != null) {
                (recycler.width - child.width) / 2 - child.left
            } else {
                // 还没测量出来：先按近似半宽偏移，下次布局修正
                -(recycler.width - resources.getDimensionPixelSize(R.dimen.episode_card_min_width)) / 2
            }
            manager.scrollToPositionWithOffset(position, offset)
        }
    }

    private fun loadDetail(mediaKey: String) {
        if (mediaKey.isBlank()) {
            Toast.makeText(this, R.string.video_not_found, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val canResumeActiveSession = !playbackController.isPlaybackEnded &&
            !playbackController.hasPlaybackError && playbackController.animePlaybackFailure == null
        val active = playbackController.activeSession
        if (active?.detail?.mediaKey == mediaKey &&
            (!autoPlayAnimeRequested || canResumeActiveSession)
        ) {
            syncFromActivePlaybackSession()
            attachPlayerToCurrentSurface()
            if (autoPlayAnimeRequested) {
                autoPlayAnimeRequested = false
                if (!playbackController.playWhenReady) playbackController.togglePlayPause()
            }
            return
        }
        animeDetailFailed = false
        animeDetailConfigMissing = false
        renderAnimePlaybackRetry()
        showDetailSkeleton()
        detailJob?.cancel()
        detailJob = lifecycleScope.launch {
            runCatching { AppGraph.catalogRepository.getVideoDetail(mediaKey) }
                .onSuccess { loadedDetail ->
                    val history = AppGraph.catalogRepository.latestHistory(setOf(mediaKey))[mediaKey]
                    if (playbackController.requestedMediaKey != mediaKey || playbackController.isOffline) return@onSuccess
                    detail = loadedDetail
                    AppGraph.downloadRepository.rememberFilm(loadedDetail.copy(related = emptyList()))
                    renderDetail(loadedDetail)
                    renderAnimePlaybackRetry()
                    AppGraph.catalogRepository.markFavoriteEpisodesKnown(loadedDetail)
                    val autoPlay = autoPlayAnimeRequested
                    autoPlayAnimeRequested = false
                    val target = if (autoPlay || !mediaKey.isAnimeKey() || history != null) {
                        PlaybackResumePolicy.target(loadedDetail, history)
                    } else null
                    target?.let { target ->
                        episodeAdapter.submitList(loadedDetail.episodes, target.episode)
                        loadEpisodePlayback(loadedDetail, target.episode, resumePositionMs = target.positionMs,
                            startPlaying = autoPlay)
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (playbackController.requestedMediaKey != mediaKey || playbackController.isOffline) return@onFailure
                    // 失败也要收起骨架：否则占位块会一直悬在页面上，读起来像卡死。
                    hideDetailSkeleton()
                    if (mediaKey.isAnimeKey()) {
                        animeDetailFailed = true
                        animeDetailConfigMissing = error is com.aiyifan.app.core.data.anime.AnimeConfigMissing
                        binding.title.setText(R.string.video_detail_load_failed)
                        renderAnimePlaybackRetry()
                    } else {
                        Toast.makeText(this@VideoPlayerActivity, R.string.video_detail_load_failed, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
        }
    }

    private fun renderDetail(detail: VideoDetail) {
        hideDetailSkeleton()
        binding.title.text = detail.title
        binding.playerEpisodeTotal.isVisible = detail.episodes.isNotEmpty()
        binding.playerEpisodeTotal.text = getString(R.string.video_episode_total, detail.episodes.size)
        renderSkipRow(detail)
        binding.videoTitle.text = detail.title
        binding.fullScreenVideoTitle.text = detail.title
        renderEpisodeSelection()
        // 概览行只写会变的信息：更新进度。类型、地区与集数交给标签行和资料表，避免三处重复。
        binding.meta.text = detail.updateMsg
            ?.takeIf(String::isNotBlank)
            ?: getString(R.string.video_play_count, detail.playCount)
        if (detail.mediaKey.isAnimeKey() && detail.episodes.isEmpty()) {
            binding.meta.setText(R.string.anime_empty_episodes)
        } else if (detail.mediaKey.isAnimeKey()) {
            binding.meta.text = detail.publishTime.orEmpty()
        }
        renderDetailTags(detail)
        renderDetailFacts(detail)
        binding.credits.isVisible = false
        binding.intro.setSynopsis(detail.introduce.orEmpty())
        binding.favoriteButton.setText(
            if (AppGraph.catalogRepository.isFavorite(detail.mediaKey)) R.string.video_favorited else R.string.video_favorite,
        )
        binding.favoriteButton.setOnClickListener {
            val isFavorite = AppGraph.catalogRepository.toggleFavorite(detail)
            binding.favoriteButton.setText(if (isFavorite) R.string.video_favorited else R.string.video_favorite)
            Toast.makeText(
                this,
                if (isFavorite) R.string.video_favorite_added else R.string.video_favorite_removed,
                Toast.LENGTH_SHORT,
            ).show()
        }
        binding.shareButton.setOnClickListener {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, detail.title)
            }, getString(R.string.video_share_chooser)))
        }

        val relatedAdapter = VideoListAdapter { video ->
            startActivity(intent(this, video.mediaKey))
        }
        binding.relatedRecycler.adapter = relatedAdapter
        relatedAdapter.submitList(if (playbackController.isOffline) emptyList() else detail.related)
        val anime = detail.mediaKey.isAnimeKey()
        binding.relatedRecycler.isVisible = !playbackController.isOffline && !anime
        binding.relatedTitle.isVisible = !playbackController.isOffline && !anime

        val commentAdapter = CommentAdapter()
        binding.commentRecycler.adapter = commentAdapter
        // 上游目前不返回评论，标题和列表都为空。空标题既没有信息也不好看，按实际内容隐藏。
        val comments = if (playbackController.isOffline) emptyList() else AppGraph.catalogRepository.getComments(detail.mediaKey)
        val showComments = !playbackController.isOffline && !anime && comments.isNotEmpty()
        binding.commentRecycler.isVisible = showComments
        binding.commentTitle.isVisible = showComments
        commentAdapter.submitList(comments)
        binding.downloadButton.isVisible = !playbackController.isOffline
        binding.favoriteButton.isVisible = !playbackController.isOffline
    }

    /** 题材标签：类型 + cidMapper 解析出的题材，横向排布，超出宽度由父布局裁切。 */
    private fun renderDetailTags(detail: VideoDetail) {
        val container = binding.detailTags
        container.removeAllViews()
        val labels = buildList {
            detail.typeName?.takeIf(String::isNotBlank)?.let(::add)
            addAll(detail.genres.filterNot { it == detail.typeName })
        }
        labels.forEach { label ->
            val chip = layoutInflater.inflate(R.layout.item_detail_tag, container, false) as android.widget.TextView
            chip.text = label
            container.addView(chip)
        }
        container.isVisible = labels.isNotEmpty()
    }

    /**
     * 资料表：逐行渲染「字段—取值」，值为空的行不创建。
     *
     * 字段会随上游变化增长，因此这里按数据驱动，而不是在布局里写死一组 TextView。
     */
    private fun renderDetailFacts(detail: VideoDetail) {
        val container = binding.detailFacts
        container.removeAllViews()
        val facts = buildList {
            detail.score?.takeIf(String::isNotBlank)?.let { add(getString(R.string.video_fact_score) to it) }
            detail.region?.takeIf(String::isNotBlank)?.let { add(getString(R.string.video_fact_region) to it) }
            detail.language?.takeIf(String::isNotBlank)?.let { add(getString(R.string.video_fact_language) to it) }
            val total = detail.totalEpisodes.takeIf { it > 0 } ?: detail.episodes.size
            if (total > 0) add(getString(R.string.video_fact_episodes) to getString(R.string.video_episode_total, total))
            if (detail.playCount > 0) add(getString(R.string.video_fact_plays) to "%,d".format(detail.playCount))
            detail.publishTime?.takeIf(String::isNotBlank)?.let {
                add(getString(R.string.video_fact_published) to it.take(10))
            }
            detail.director?.takeIf(String::isNotBlank)?.let { add(getString(R.string.video_fact_director) to it) }
            detail.actor?.takeIf(String::isNotBlank)?.let { add(getString(R.string.video_fact_cast) to it) }
        }
        facts.forEach { (label, value) ->
            val row = layoutInflater.inflate(R.layout.item_detail_fact, container, false)
            row.findViewById<android.widget.TextView>(R.id.factLabel).text = label
            row.findViewById<android.widget.TextView>(R.id.factValue).text = value
            container.addView(row)
        }
        container.isVisible = facts.isNotEmpty()
    }

    /**
     * 进入详情页时先显示与真实版式同构的骨架，而不是空标题 + 转圈。
     *
     * 骨架占住标题、简介、标签和选集格的位置，内容到位后整体淡出；
     * 这样加载中和加载完成的版式一致，不会出现「先看到一堆空标题再跳一下」。
     */
    private fun showDetailSkeleton() {
        val skeleton = binding.detailSkeleton
        if (skeleton.isVisible) return
        skeleton.alpha = 0f
        skeleton.isVisible = true
        skeleton.animate().alpha(1f).setDuration(SKELETON_FADE_MS).start()
        // 占位块本身不冒泡点击，避免用户在骨架期误触下方的空区块。
        skeleton.setOnClickListener(null)
    }

    /** 内容到位后淡出骨架；动画结束后再隐藏，避免淡出过程中遮挡刚渲染好的内容。 */
    private fun hideDetailSkeleton() {
        val skeleton = binding.detailSkeleton
        if (!skeleton.isVisible) return
        skeleton.animate().alpha(0f).setDuration(SKELETON_FADE_MS).withEndAction {
            skeleton.isVisible = false
        }.start()
    }

    private fun loadEpisodePlayback(
        detail: VideoDetail,
        episode: Episode,
        resumePositionMs: Long = 0L,
        line: AnimePlaybackLine? = null,
        replacePending: Boolean = false,
        startPlaying: Boolean = false,
    ) {
        if (playbackController.isLoading && !replacePending) return
        val previousJob = playbackJob
        val previousAdvance = automaticAdvanceJob
        binding.meta.text = listOfNotNull(
            detail.typeName,
            detail.publishTime,
            detail.updateMsg,
            if (!detail.mediaKey.isAnimeKey()) getString(R.string.video_play_count, detail.playCount) else null,
            getString(R.string.video_stream_loading),
        ).joinToString(" / ")
        playbackJob = lifecycleScope.launch {
            if (replacePending) {
                previousJob?.cancelAndJoin()
                previousAdvance?.cancelAndJoin()
            }
            if (!ownsPlaybackSelection() || detail.mediaKey != playbackController.requestedMediaKey) return@launch
            val result = if (line == null) {
                playbackController.loadEpisode(detail, episode, resumePositionMs, preferredAnimeSite,
                    startPlaying = startPlaying)
            } else {
                playbackController.switchAnimeLine(detail, episode, line, resumePositionMs)
            }
            if (line != null && result == EpisodeSwitchResult.Failed &&
                playbackController.animePlaybackFailure?.sourceId != null
            ) {
                Toast.makeText(this@VideoPlayerActivity, R.string.anime_source_line_failed, Toast.LENGTH_SHORT).show()
            }
            handleEpisodeResult(result)
            binding.meta.text = listOfNotNull(
                detail.typeName, detail.publishTime, detail.updateMsg,
                if (!detail.mediaKey.isAnimeKey()) getString(R.string.video_play_count, detail.playCount) else null,
            ).joinToString(" / ")
        }
    }

    private fun switchEpisode(offset: Int) {
        if (playbackController.isLoading) return
        playbackJob = lifecycleScope.launch { handleEpisodeResult(playbackController.switchEpisode(offset)) }
    }

    private fun handleEpisodeResult(result: EpisodeSwitchResult) {
        when (result) {
            is EpisodeSwitchResult.Switched -> {
                syncFromActivePlaybackSession()
                // 切集后副标题要跟着换：跳过时间是按 mediaKey 存的，
                // 不同剧的值不同，不重绘会一直显示上一部的「片头 / 片尾」。
                renderSkipRow(detail)
                if (!playbackController.hasOverlayOwner) attachPlayerToCurrentSurface()
            }
            EpisodeSwitchResult.Failed -> {
                resetFullscreenLock()
                if (playbackController.hasOfflinePlaybackError) showOfflinePlaybackError()
                else if (playbackController.requestedMediaKey?.isAnimeKey() == true) renderAnimePlaybackRetry()
                else Toast.makeText(this, R.string.video_stream_load_failed, Toast.LENGTH_SHORT).show()
            }
            EpisodeSwitchResult.Unavailable -> Unit
        }
        updateEpisodeButtons()
    }

    private fun renderAnimePlaybackRetry() {
        val mediaKey = intent.getStringExtra(EXTRA_MEDIA_KEY).orEmpty()
        val failure = playbackController.animePlaybackFailure
        val activeError = playbackController.activeSession?.detail?.mediaKey == mediaKey &&
            playbackController.hasPlaybackError
        if (binding.animePlaybackSource.isVisible && ownsPlaybackSelection()) {
            val line = playbackController.activeAnimeLine
            if (shownAnimeLine != line) {
                shownAnimeLine = line
                shownAnimeLineText = null
                sourceLabelJob?.cancel()
                if (line != null) sourceLabelJob = lifecycleScope.launch {
                    val name = AppGraph.animeSources.available().firstOrNull { it.id == line.siteId }?.name ?: line.siteId
                    if (ownsPlaybackSelection() && shownAnimeLine == line) {
                        shownAnimeLineText = getString(R.string.anime_source_active_line, name,
                            line.channel ?: getString(R.string.anime_source_default_line))
                        renderAnimePlaybackRetry()
                    }
                }
            }
            binding.animePlaybackSource.text = when {
                playbackController.isLoading -> getString(if (playbackController.isManualAnimeSwitch) {
                    R.string.anime_source_switching
                } else R.string.anime_source_matching)
                else -> shownAnimeLineText ?: getString(R.string.anime_source_picker)
            }
            sourceSheet?.highlight(line)
            val target = sourceSelectionEpisode()
            if (sourceSheet != null && sourceSheetEpisodeKey != target?.episodeKey) {
                sourceSheetEpisodeKey = target?.episodeKey
                sourceSheet?.load(detail, target)
            }
        }
        val message = when {
            !mediaKey.isAnimeKey() || !ownsPlaybackSelection() ||
                playbackController.isLoading || restorePipLayout != null -> null
            animeDetailConfigMissing || failure?.configMissing == true -> R.string.anime_source_missing
            animeDetailFailed -> R.string.anime_detail_retry
            failure?.noSource == true && failure.sourceId == null -> R.string.anime_no_playable_sources
            failure?.sourceId != null && !activeError && playbackController.activeSession?.episode?.episodeKey ==
                failure.episode.episodeKey -> null
            failure != null || activeError -> R.string.anime_play_retry
            else -> null
        }
        binding.animePlaybackRetry.isVisible = message != null
        if (message != null) binding.animePlaybackRetry.setText(message)
    }

    private fun retryAnimePlayback() {
        if (!ownsPlaybackSelection() || playbackController.isLoading) return
        val mediaKey = intent.getStringExtra(EXTRA_MEDIA_KEY).orEmpty()
        if (!mediaKey.isAnimeKey()) return
        val failure = playbackController.animePlaybackFailure
        if (animeDetailConfigMissing || failure?.configMissing == true ||
            (failure?.noSource == true && failure.sourceId == null)
        ) {
            selectAnimeSource()
            return
        }
        if (animeDetailFailed) {
            loadDetail(mediaKey)
            return
        }
        val currentDetail = detail ?: return
        val active = playbackController.activeSession?.takeIf { it.detail.mediaKey == mediaKey }
        val episode = failure?.episode ?: active?.episode ?: return
        val resume = failure?.resumePositionMs ?: playbackController.currentPositionMs
        loadEpisodePlayback(currentDetail, episode, resume)
    }

    private fun selectAnimeSource() {
        if (!ownsPlaybackSelection() || sourceSheet != null) return
        val mediaKey = intent.getStringExtra(EXTRA_MEDIA_KEY).orEmpty()
        if (!mediaKey.isAnimeKey() || offlineDownloadId != null) return
        val episode = sourceSelectionEpisode()
        sourceSheetEpisodeKey = episode?.episodeKey
        sourceSheet = AnimePlaybackSourceSheet(
            activity = this,
            sources = AppGraph.animeCatalog,
            onAutomatic = ::selectAutomaticAnimeSource,
            onLine = { target, line ->
                val currentDetail = detail
                if (currentDetail != null && currentDetail.mediaKey == mediaKey && ownsPlaybackSelection() &&
                    sourceSelectionEpisode()?.episodeKey == target.episodeKey
                ) {
                    val active = playbackController.activeSession?.episode
                    if (line.key != playbackController.activeAnimeLine || active?.episodeKey != target.episodeKey ||
                        playbackController.hasPlaybackError || playbackController.isLoading
                    ) {
                        loadEpisodePlayback(currentDetail, target, animeResumePosition(target), line, replacePending = true)
                    } else {
                        playbackController.preferActiveAnimeLine()
                    }
                }
            },
            onUpdated = {
                if (!ownsPlaybackSelection() || intent.getStringExtra(EXTRA_MEDIA_KEY) != mediaKey) return@AnimePlaybackSourceSheet
                if (animeDetailConfigMissing) loadDetail(mediaKey) else renderAnimePlaybackRetry()
                sourceSheet?.load(detail, sourceSelectionEpisode())
            },
            onDismissed = { sourceSheet = null },
        ).also {
            it.highlight(playbackController.activeAnimeLine)
            it.show()
            it.load(detail, episode)
        }
    }

    private fun sourceSelectionEpisode(): Episode? =
        playbackController.pendingEpisode ?: playbackController.animePlaybackFailure?.episode
            ?: playbackController.activeSession?.episode ?: selectedEpisode ?: detail?.episodes?.firstOrNull()

    private fun animeResumePosition(episode: Episode): Long =
        playbackController.animePlaybackFailure?.takeIf { it.episode.episodeKey == episode.episodeKey }?.resumePositionMs
            ?: playbackController.currentPositionMs.takeIf {
                playbackController.activeSession?.episode?.episodeKey == episode.episodeKey
            } ?: 0L

    private fun selectAutomaticAnimeSource() {
        if (!ownsPlaybackSelection()) return
        playbackController.clearManualAnimeLine()
        val currentDetail = detail ?: return
        val episode = sourceSelectionEpisode() ?: return
        val healthy = playbackController.activeSession?.episode?.episodeKey == episode.episodeKey &&
            !playbackController.hasPlaybackError && !playbackController.isPlaybackEnded && !playbackController.isLoading
        if (!healthy) loadEpisodePlayback(currentDetail, episode, animeResumePosition(episode), replacePending = true)
    }

    private fun updateEpisodeButtons() {
        val session = playbackController.activeSession?.takeIf { it.detail.mediaKey == intent.getStringExtra(EXTRA_MEDIA_KEY) }
        val index = session?.detail?.episodes?.indexOfFirst { it.episodeKey == session.episode.episodeKey } ?: -1
        val count = session?.detail?.episodes?.size ?: 0
        for ((id, offset) in listOf(R.id.playerPreviousEpisodeButton to -1, R.id.playerNextEpisodeButton to 1)) {
            binding.playerView.findViewById<ImageButton>(id).apply {
                isEnabled = !playbackController.isLoading && index >= 0 && index + offset in 0 until count
                alpha = if (isEnabled) 1f else 0.4f
            }
        }
    }

    private fun showSeriesSkipSheet() {
        val series = detail?.takeIf { it.episodes.size > 1 } ?: return
        if (!ownsPlaybackSelection() || series.mediaKey != playbackController.requestedMediaKey) return
        // 标记能力只取决于「同一集 + 有真实时长与进度」，不复用 canSeek。
        // canSeek 为进度条拖拽设计，额外包含 !isLoading 与 engine.isReady；
        // 播放中短暂加载时它为 false，但时长与位置都已有效。
        val canMark = SeriesSkipMarkers.canMark(
            sameEpisode = playbackController.activeSession?.detail?.mediaKey == series.mediaKey,
            hasPlaybackError = playbackController.hasPlaybackError,
            positionMs = playbackController.currentPositionMs,
            durationMs = playbackController.durationMs,
        )
        val markers = if (canMark) {
            SeriesSkipMarkers.fromPlayback(playbackController.currentPositionMs, playbackController.durationMs)
        } else SeriesSkipMarkers()
        seriesSkipSheet?.dismiss()
        seriesSkipSheet = SeriesAutoSkipSheet.show(
            this, autoSkipPreferenceStore.getSeriesTimes(series.mediaKey), markers,
            // 时间轴比例要真实总时长；拿不到（未就绪 / 离线）时传 0，弹窗会切到空态提示。
            totalSeconds = playbackController.durationMs / 1_000L,
        ) { autoSkipPreferenceStore.setSeriesTimes(series.mediaKey, it) }
        // 保存后立刻回写副标题：弹窗里刚改的值要在播放页看得见，
        // 否则用户会以为没保存。时间轴本身属于弹窗，由 SeriesAutoSkipSheet 自己渲染。
        renderSkipRow(series)
    }

    private fun showSleepTimer() {
        sleepTimerDialog?.dismiss()
        sleepTimerDialog = SleepTimerDialog.show(this, playbackController)
    }

    private fun handlePlaybackPosition(positionMs: Long) {
        renderNextEpisodeHint()
        advanceEpisodeAutomatically(positionMs)
    }

    private fun advanceEpisodeAutomatically(positionMs: Long? = null) {
        if (automaticAdvanceJob?.isActive == true || playbackController.isLoading) return
        automaticAdvanceJob = lifecycleScope.launch {
            handleEpisodeResult(playbackController.advanceAutomatically(positionMs))
        }
    }

    private fun renderNextEpisodeHint() {
        val show = playbackController.showNextEpisodeHint
        binding.nextEpisodeHint.isVisible = show
        binding.miniNextEpisodeHint.isVisible = show
    }

    /**
     * 「自动跳过片头片尾」那一行：开关状态与副标题都要跟当前剧集同步。
     *
     * 副标题必须显示真实数值，而不是固定提示——用户调完跳过时间回到播放页，
     * 要看得到「片头 01:30 · 片尾 01:30」。单集没有「本剧」可设，
     * 该行由 [renderDetail] 里 `episodes.size > 1` 整体隐藏，这里只管有值的剧集。
     */
    private fun renderSkipRow(detail: VideoDetail?) {
        binding.seriesSkipSettingsButton.isVisible = (detail?.episodes?.size ?: 0) > 1
        binding.autoSkipIntroOutroSwitch.isChecked = autoSkipPreferenceStore.isEnabled()
        binding.autoSkipIntroOutroHint.text = detail
            ?.takeIf { it.episodes.size > 1 }
            ?.let { SeriesSkipLabels.summary(this, autoSkipPreferenceStore.getSeriesTimes(it.mediaKey)) }
            ?: getString(R.string.auto_skip_intro_outro_hint)
    }

    private fun attachPlayerToCurrentSurface() {
        if (isInAppMiniPlayerVisible && restorePipLayout == null) {
            playbackController.attach(binding.inAppMiniPlayerView)
        } else {
            playbackController.attach(binding.playerView)
        }
    }

    private fun handleBack() {
        when (
            VideoPlayerBackBehavior.action(
                isFullScreen = isFullScreen,
                canMinimizeInApp = currentDestination() == PlaybackDestination.IN_APP_MINI_PLAYER,
            )
        ) {
            VideoPlayerBackAction.EXIT_FULL_SCREEN -> setFullScreen(false)
            VideoPlayerBackAction.MINIMIZE_TO_IN_APP_PLAYER -> showInAppMiniPlayer()
            VideoPlayerBackAction.NAVIGATE_UP -> closePlayback()
        }
    }

    private fun setFullScreen(enabled: Boolean) {
        isFullScreen = enabled
        if (!enabled) resetFullscreenLock()
        // 平板等大屏不强制竖屏，否则退出全屏会把用户按回竖屏
        requestedOrientation = when {
            !enabled && isLargeScreen() -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            enabled -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        binding.fullScreenButton.setImageResource(
            if (enabled) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen,
        )
        binding.fullScreenButton.contentDescription = if (enabled) "退出全屏" else "全屏播放"
        WindowCompat.getInsetsController(window, binding.root).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (enabled) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
        binding.playerTopBar.isVisible = !enabled
        ViewCompat.requestApplyInsets(binding.pageContent)
        updateFullScreenTitleBar()
        binding.contentScroll.isVisible = !enabled && !isInAppMiniPlayerVisible
        (binding.playerContainer.layoutParams as LinearLayout.LayoutParams).apply {
            height = if (enabled) 0 else normalPlayerHeight()
            weight = if (enabled) 1f else 0f
            binding.playerContainer.layoutParams = this
        }
        renderFullscreenLock()
    }

    /**
     * 普通播放态的高度：按 16:9 跟随宽度，并限制在窗口高度的一半以内。
     *
     * 固定 211dp 在平板上会明显偏小，而纯按比例又会在横屏矮窗口里挤掉内容区。
     */
    private fun normalPlayerHeight(): Int {
        // On wide screens the video follows the capped detail column instead of the whole window.
        val liquidWidth = contentColumnWidthPx(binding.root.width)
        val width = binding.playerContainer.width.takeIf { it > 0 } ?: liquidWidth
        val byRatio = (width.toLong() * 9 / 16).toInt()
        val maxByWindow = (resources.displayMetrics.heightPixels * 0.5f).toInt()
        // 下限同样受窗口上限约束，否则极矮的窗口里下限会反过来超过上限
        val minHeight = minOf(dpToPx(NORMAL_PLAYER_HEIGHT_DP / 2), maxByWindow)
        return byRatio.coerceAtMost(maxByWindow).coerceAtLeast(minHeight)
    }

    private fun resetFullscreenLock() {
        binding.root.removeCallbacks(unlockPromptHideRunnable)
        if (fullscreenLockState.value == FullscreenLockState.Value.UNLOCKED) return
        fullscreenLockState.reset()
        renderFullscreenLock()
    }

    private fun renderFullscreenLock() {
        val locked = fullscreenLockState.value != FullscreenLockState.Value.UNLOCKED
        val unlockPromptVisible = fullscreenLockState.value == FullscreenLockState.Value.UNLOCK_PROMPT
        binding.fullScreenLockOverlay.isVisible = isFullScreen && restorePipLayout == null && locked
        binding.fullScreenUnlockButton.isVisible = isFullScreen && restorePipLayout == null && unlockPromptVisible
        if (!binding.fullScreenUnlockButton.isVisible) binding.root.removeCallbacks(unlockPromptHideRunnable)
        val useController = !locked && restorePipLayout == null
        if (binding.playerView.useController != useController) binding.playerView.useController = useController
        binding.playerView.importantForAccessibility = if (locked) {
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        } else {
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        if (locked) {
            binding.playerGestureFeedback.isVisible = false
            binding.root.removeCallbacks(gestureFeedbackHideRunnable)
        }
        updateFullScreenTitleBar()
    }

    private fun updateFullScreenTitleBar() {
        binding.fullScreenTitleBar.isVisible = FullScreenControlVisibility.shouldShowTitleBar(
            isFullScreen = isFullScreen,
            controllerVisibility = controllerVisibility,
        ) && restorePipLayout == null && fullscreenLockState.value == FullscreenLockState.Value.UNLOCKED
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (openingOverlaySettings || overlayHandoffPending || playbackController.hasOverlayOwner) return
        if (!ScreenOffPlaybackObserver.canPlay(this)) return
        when (currentDestination()) {
            PlaybackDestination.PICTURE_IN_PICTURE -> {
                if (!enterSystemPictureInPicture() && !isFullScreen) {
                    showInAppMiniPlayer()
                }
            }

            PlaybackDestination.OVERLAY,
            PlaybackDestination.IN_APP_MINI_PLAYER,
            PlaybackDestination.NONE,
            -> Unit
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode)
        if (isInPictureInPictureMode) preparePictureInPictureLayout() else restorePictureInPictureLayout()
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun preparePictureInPictureLayout() {
        if (restorePipLayout != null) return
        sourceSheet?.dismiss()
        resetFullscreenLock()
        val hiddenViews = listOf(
            binding.playerTopBar,
            binding.contentScroll,
            binding.fullScreenTitleBar,
            binding.inAppMiniPlayer,
        )
        val visibility = hiddenViews.map { it.visibility }
        val playerVisibility = binding.playerContainer.visibility
        val params = LinearLayout.LayoutParams(binding.playerContainer.layoutParams as LinearLayout.LayoutParams)
        val page = binding.pageContent
        val padding = intArrayOf(page.paddingLeft, page.paddingTop, page.paddingRight, page.paddingBottom)
        val background = binding.root.background
        val playerBackground = binding.playerView.background
        val useController = binding.playerView.useController
        val controllerWasVisible = controllerVisibility == View.VISIBLE
        restorePipLayout = {
            hiddenViews.forEachIndexed { index, view -> view.visibility = visibility[index] }
            binding.playerContainer.visibility = playerVisibility
            binding.playerContainer.layoutParams = params
            page.setPadding(padding[0], padding[1], padding[2], padding[3])
            binding.root.background = background
            binding.playerView.background = playerBackground
            binding.playerView.useController = useController
            if (controllerWasVisible && useController) binding.playerView.showController()
            attachPlayerToCurrentSurface()
            updateFullScreenTitleBar()
            ViewCompat.requestApplyInsets(page)
        }
        hiddenViews.forEach { it.isVisible = false }
        renderAnimePlaybackRetry()
        binding.playerGestureFeedback.isVisible = false
        binding.root.removeCallbacks(gestureFeedbackHideRunnable)
        sleepTimerDialog?.dismiss()
        binding.playerView.hideController()
        binding.playerView.useController = false
        binding.root.setBackgroundColor(android.graphics.Color.BLACK)
        binding.playerView.setBackgroundColor(android.graphics.Color.BLACK)
        page.setPadding(0, 0, 0, 0)
        binding.playerContainer.isVisible = true
        binding.playerContainer.layoutParams = binding.playerContainer.layoutParams.apply {
            height = android.view.ViewGroup.LayoutParams.MATCH_PARENT
            (this as LinearLayout.LayoutParams).weight = 0f
        }
        attachPlayerToCurrentSurface()
        ViewCompat.requestApplyInsets(page)
    }

    private fun restorePictureInPictureLayout() {
        val restore = restorePipLayout ?: return
        restorePipLayout = null
        restore()
        renderAnimePlaybackRetry()
    }

    private fun enterSystemPictureInPicture(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        preparePictureInPictureLayout()
        val entered = runCatching {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build(),
            )
        }.getOrDefault(false)
        if (!entered) restorePictureInPictureLayout()
        return entered
    }

    private fun showFloatingPresentation() {
        if (overlayHandoffPending || openingOverlaySettings) return
        if (!ownsPlaybackSelection() || !playbackController.isPrepared || playbackController.hasPlaybackError) {
            Toast.makeText(this, R.string.floating_player_not_ready, Toast.LENGTH_SHORT).show()
            return
        }
        if (Settings.canDrawOverlays(this)) {
            startOverlayPlayer()
        } else {
            openingOverlaySettings = true
            try {
                overlayPermissionLauncher.launch(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                )
            } catch (_: RuntimeException) {
                openingOverlaySettings = false
                Toast.makeText(this, R.string.floating_player_permission_unavailable, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startOverlayPlayer() {
        if (!Settings.canDrawOverlays(this)) return
        resetFullscreenLock()
        overlayHandoffPending = true
        val requestId = ++overlayRequestId
        val requestedController = playbackController
        val token = playbackSelectionToken
        val handler = Handler(Looper.getMainLooper())
        lateinit var request: Intent
        fun complete(success: Boolean) {
            if (requestId != overlayRequestId || !overlayHandoffPending) return
            overlayHandoffPending = false
            pendingOverlayStart = null
            if (!FloatingPlayerService.clearStartRequest(request)) return
            if (requestedController !== playbackController || token != playbackController.selectionToken) return
            if (success && !isFinishing && !isDestroyed && playbackController.hasOverlayOwner) {
                // Only leave after the window has actually acquired the existing player.
                moveTaskToBack(true)
            } else {
                playbackController.hasOverlayOwner = false
                stopService(FloatingPlayerService.intent(this))
                if (!isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                    attachPlayerToCurrentSurface()
                    Toast.makeText(this, R.string.floating_player_start_failed, Toast.LENGTH_LONG).show()
                } else {
                    playbackController.pause()
                }
            }
        }
        val timeout = Runnable { complete(false) }
        val receiver = object : ResultReceiver(handler) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                handler.removeCallbacks(timeout)
                complete(resultCode == FloatingPlayerService.RESULT_STARTED)
            }
        }
        request = FloatingPlayerService.startIntent(this, token, receiver)
        pendingOverlayStart = request
        handler.postDelayed(timeout, 5_000L)
        try {
            ContextCompat.startForegroundService(this, request)
        } catch (_: RuntimeException) {
            handler.removeCallbacks(timeout)
            complete(false)
        }
    }

    private fun cancelPendingOverlayStart() {
        val request = pendingOverlayStart ?: return
        pendingOverlayStart = null
        overlayHandoffPending = false
        overlayRequestId++
        if (FloatingPlayerService.clearStartRequest(request)) {
            playbackController.hasOverlayOwner = false
            stopService(FloatingPlayerService.intent(this))
        }
    }

    private fun showInAppMiniPlayer() {
        if (!playbackController.isPrepared) return
        resetFullscreenLock()
        isInAppMiniPlayerVisible = true
        binding.inAppMiniPlayer.isVisible = true
        binding.contentScroll.isVisible = false
        binding.playerContainer.isVisible = false
        playbackController.attach(binding.inAppMiniPlayerView)
        updateInAppMiniPlayPauseButton()
        binding.inAppMiniPlayer.post {
            if (isInAppMiniPlayerVisible) resizeInAppMiniPlayer(binding.inAppMiniPlayer.layoutParams.width)
        }
    }

    private fun updateInAppMiniPlayPauseButton() {
        binding.inAppMiniPlayPauseButton.setImageResource(
            if (playbackController.playWhenReady) R.drawable.ic_pause else R.drawable.ic_play,
        )
        binding.inAppMiniPlayPauseButton.contentDescription = if (playbackController.playWhenReady) "暂停播放" else "继续播放"
        for (button in listOf(binding.inAppMiniRewindButton, binding.inAppMiniForwardButton)) {
            button.isEnabled = playbackController.canSeek
            button.alpha = if (button.isEnabled) 1f else 0.4f
        }
    }

    private fun syncFromActivePlaybackSession() {
        if (playbackSelectionToken != playbackController.selectionToken) return
        val session = playbackController.activeSession?.takeIf {
            it.detail.mediaKey == intent.getStringExtra(EXTRA_MEDIA_KEY)
        }
        if (session != null) {
            val sessionDetail = session.detail
            if (session.offlineDownloadId != null) intent.putExtra(EXTRA_DOWNLOAD_ID, session.offlineDownloadId)
            if (detail != sessionDetail) {
                detail = sessionDetail
                renderDetail(sessionDetail)
            }
            playingEpisode = session.episode
        }
        renderEpisodeSelection()
    }

    private fun renderEpisodeSelection() {
        val currentDetail = detail ?: return
        val session = playbackController.activeSession?.takeIf { it.detail.mediaKey == currentDetail.mediaKey }
        val ownsEpisodeSelection = playbackController.requestedMediaKey == currentDetail.mediaKey
        selectedEpisode = playbackController.pendingEpisode
            ?.takeIf { ownsEpisodeSelection }
            ?: session?.episode
            ?: playbackController.animePlaybackFailure?.episode?.takeIf { ownsEpisodeSelection }
        val downloadedEpisodeKeys = if (playbackController.isOffline) {
            AppGraph.downloadRepository.completed(currentDetail.mediaKey).mapTo(mutableSetOf()) { it.metadata!!.episode.episodeKey }
        } else null
        applyEpisodeLayout(currentDetail)
        episodeAdapter.submitList(
            currentDetail.episodes,
            selectedEpisode,
            enabled = !playbackController.isLoading,
            downloadedEpisodeKeys = downloadedEpisodeKeys,
        )
        renderEpisodeStatus(currentDetail, downloadedEpisodeKeys)
        centerEpisodeRail()
        val title = PlayerEpisodePresentation.title(currentDetail, selectedEpisode, getString(R.string.player_episode_title))
        binding.videoTitle.text = title
        binding.fullScreenVideoTitle.text = title
    }

    /**
     * 选集标题行右侧的状态。
     *
     * 只放选集自己的信息（已下载几集）：更新进度已经在标题下的概览行写过，
     * 这里再写一遍就是同一事实说两次。
     */
    private fun renderEpisodeStatus(currentDetail: VideoDetail, downloadedKeys: Set<String>?) {
        val downloaded = downloadedKeys?.count { key -> currentDetail.episodes.any { it.episodeKey == key } } ?: 0
        binding.episodeDownloadSummary.text = getString(
            R.string.episode_download_summary,
            downloaded,
            currentDetail.episodes.size,
        )
        binding.episodeAllButton.contentDescription = getString(
            R.string.episode_all_episodes,
            currentDetail.episodes.size,
        )
    }

    private fun showEpisodePicker() {
        val currentDetail = detail ?: return
        if (currentDetail.episodes.isEmpty()) return
        val downloaded = if (playbackController.isOffline) {
            AppGraph.downloadRepository.completed(currentDetail.mediaKey)
                .mapNotNullTo(mutableSetOf()) { it.metadata?.episode?.episodeKey }
        } else {
            emptySet()
        }
        EpisodePickerSheet.show(this, currentDetail, selectedEpisode, downloaded) { episode ->
            loadEpisodePlayback(currentDetail, episode)
        }
    }

    private fun currentDestination(): PlaybackDestination = PlaybackPresentationPolicy.destinationWhenLeaving(
        PlaybackCapabilities(
            hasPlayableMedia = playingEpisode?.mediaUrl?.isNotBlank() == true,
            isPrepared = playbackController.isPrepared,
            isPlaying = playbackController.isPlaying,
            supportsPictureInPicture = supportsSystemPictureInPicture(),
            pictureInPictureEnabled = supportsSystemPictureInPicture(),
            hasOverlayPermission = Settings.canDrawOverlays(this),
        ),
    )

    private fun supportsSystemPictureInPicture(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    override fun onStop() {
        cancelPendingOverlayStart()
        if (!::binding.isInitialized) {
            super.onStop()
            return
        }
        resetFullscreenLock()
        sleepTimerDialog?.dismiss()
        sleepTimerDialog = null
        sourceSheet?.dismiss()
        seriesSkipSheet?.dismiss()
        seriesSkipSheet = null
        unregisterPositionListener()
        removeStateListener?.invoke()
        removeStateListener = null
        window.attributes = window.attributes.apply { screenBrightness = -1f }
        super.onStop()
        if (!isInPictureInPictureMode && isInAppMiniPlayerVisible && !isChangingConfigurations) {
            restoreMiniPlayerOnStart = true
            isInAppMiniPlayerVisible = false
            binding.inAppMiniPlayer.isVisible = false
        }
        if (ownsPlaybackSelection() &&
            (!ScreenOffPlaybackObserver.canPlay(this) ||
            (!overlayHandoffPending && !playbackController.hasOverlayOwner && !isChangingConfigurations)
            )
        ) playbackController.pause()
        playbackController.saveHistory()
    }

    override fun onDestroy() {
        cancelPendingOverlayStart()
        if (!::binding.isInitialized) {
            super.onDestroy()
            return
        }
        playbackJob?.cancel()
        automaticAdvanceJob?.cancel()
        detailJob?.cancel()
        sourceSheet?.dismiss()
        seriesSkipSheet?.dismiss()
        resetFullscreenLock()
        unregisterPositionListener()
        removeStateListener?.invoke()
        binding.root.removeCallbacks(gestureFeedbackHideRunnable)
        binding.playerView.player = null
        binding.inAppMiniPlayerView.player = null
        if (isFinishing && !playbackController.hasOverlayOwner &&
            ownsPlaybackSelection()
        ) {
            playbackController.saveHistory()
            playbackController.release()
        }
        super.onDestroy()
    }

    private fun registerPositionListener() {
        if (removePositionListener == null) {
            removePositionListener = playbackController.addPositionListener(::handlePlaybackPosition)
        }
    }

    private fun unregisterPositionListener() {
        removePositionListener?.invoke()
        removePositionListener = null
    }

    private fun closePlayback() {
        playbackController.saveHistory()
        playbackController.release()
        finish()
    }

    private fun showGestureFeedback(text: String) {
        binding.playerGestureFeedback.text = text
        binding.playerGestureFeedback.isVisible = true
        binding.root.removeCallbacks(gestureFeedbackHideRunnable)
        binding.root.postDelayed(gestureFeedbackHideRunnable, GESTURE_FEEDBACK_HIDE_DELAY_MS)
    }

    private fun formatPosition(positionMs: Long): String {
        val seconds = positionMs.coerceAtLeast(0L) / 1_000L
        return "%02d:%02d".format(seconds / 60L, seconds % 60L)
    }

    private fun dpToPx(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun isLargeScreen(): Boolean =
        resources.configuration.smallestScreenWidthDp >= 600

    /** Wide screens stay readable instead of stretching the synopsis to the full window. */
    private fun applyDetailContentWidth() {
        if (!isLargeScreen()) return
        val column = binding.contentColumn
        val target = contentColumnWidthPx(binding.root.width)
        // The column is the ScrollView's direct child, so its params are FrameLayout's.
        (column.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
            if (width != target) {
                width = target
                column.layoutParams = this
            }
            if (gravity != android.view.Gravity.CENTER_HORIZONTAL) {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                column.layoutParams = this
            }
        }
    }

    /** Width of the detail column itself: capped on wide screens, full window otherwise. */
    private fun contentColumnWidthPx(windowWidth: Int): Int {
        val base = windowWidth.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        if (!isLargeScreen()) return base
        val available = (base - dpToPx(32)).coerceAtLeast(1)
        return resources.getDimensionPixelSize(R.dimen.content_max_width).coerceAtMost(available)
    }

    /** Episode cells keep room for the user's font scale without shrinking below the touch floor. */
    private fun episodeSpans(): Int {
        val fontScale = resources.configuration.fontScale.coerceIn(1f, 1.5f)
        // The column carries 16dp horizontal padding on each side; measure the inner content width.
        val available = contentColumnWidthPx(binding.root.width) - dpToPx(32)
        val minCellWidth = (resources.getDimensionPixelSize(R.dimen.episode_cell_min_width) * fontScale).toInt()
        return gridSpansFor(available, minCellWidth, minSpans = 2, maxSpans = 6)
    }

    private fun resizeInAppMiniPlayer(requestedWidth: Int): Int {
        val mini = binding.inAppMiniPlayer
        if (mini.width == 0 || binding.root.width == 0) return requestedWidth
        val insets = ViewCompat.getRootWindowInsets(binding.root)
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val margin = dpToPx(IN_APP_MINI_MARGIN_DP)
        val safeLeft = (insets?.left ?: 0) + margin
        val safeTop = (insets?.top ?: 0) + margin
        val availableWidth = (binding.root.width - safeLeft - (insets?.right ?: 0) - margin).coerceAtLeast(1)
        val availableHeight = (binding.root.height - safeTop - (insets?.bottom ?: 0) - margin).coerceAtLeast(1)
        val size = FloatingWindowSizePolicy.fit(
            requestedWidth, dpToPx(IN_APP_MINI_MIN_WIDTH_DP), availableWidth, availableWidth, availableHeight,
        )
        val params = mini.layoutParams as FrameLayout.LayoutParams
        val x = mini.left.coerceIn(safeLeft, safeLeft + availableWidth - size.width)
        val y = mini.top.coerceIn(safeTop, safeTop + availableHeight - size.height)
        if (params.gravity == (Gravity.TOP or Gravity.LEFT) && params.leftMargin == x && params.topMargin == y &&
            params.width == size.width && params.height == size.height
        ) return size.width
        params.gravity = Gravity.TOP or Gravity.LEFT
        params.setMargins(x, y, 0, 0)
        val rtl = mini.layoutDirection == View.LAYOUT_DIRECTION_RTL
        params.marginStart = if (rtl) 0 else x
        params.marginEnd = if (rtl) x else 0
        params.width = size.width
        params.height = size.height
        mini.layoutParams = params
        return size.width
    }

    private inner class PlayerGestureTouchListener : View.OnTouchListener {
        private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
        private var downX = 0f
        private var downY = 0f
        private var downAtMs = 0L
        private var startBrightness = 0
        private var startVolume = 0
        private var startPositionMs = 0L
        private var previewPositionMs = 0L
        private var isVerticalGesture = false
        private var isSeekGesture = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downAtMs = SystemClock.elapsedRealtime()
                    startBrightness = PlayerGesturePolicy.brightnessPercent(
                        window.attributes.screenBrightness,
                        Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, DEFAULT_SYSTEM_BRIGHTNESS),
                    )
                    startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    startPositionMs = playbackController.currentPositionMs
                    previewPositionMs = startPositionMs
                    isVerticalGesture = false
                    isSeekGesture = false
                    return false
                }

                MotionEvent.ACTION_MOVE -> {
                    val deltaX = event.x - downX
                    val deltaY = event.y - downY
                    val movedDistance = maxOf(abs(deltaX), abs(deltaY))
                    val touchSlop = ViewConfiguration.get(this@VideoPlayerActivity).scaledTouchSlop
                    if (!isVerticalGesture && !isSeekGesture && PlayerGesturePolicy.isSeekLongPress(
                            elapsedMs = SystemClock.elapsedRealtime() - downAtMs,
                            movedPx = movedDistance,
                            touchSlopPx = touchSlop,
                        )
                    ) {
                        isSeekGesture = true
                    }
                    if (isSeekGesture) {
                        val durationMs = playbackController.durationMs
                        previewPositionMs = PlayerGesturePolicy.seekPreview(startPositionMs, deltaX, view.width, durationMs)
                        showGestureFeedback(getString(R.string.player_gesture_seek, formatPosition(previewPositionMs)))
                        return true
                    }
                    if (abs(deltaY) <= touchSlop || abs(deltaY) < abs(deltaX)) return isVerticalGesture

                    isVerticalGesture = true
                    when (PlayerGesturePolicy.kindFor(downX, view.width)) {
                        PlayerGestureKind.BRIGHTNESS -> updateWindowBrightness(deltaY, view.height)
                        PlayerGestureKind.VOLUME -> updateMediaVolume(deltaY, view.height)
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isSeekGesture && event.actionMasked == MotionEvent.ACTION_UP) {
                        playbackController.seekTo(previewPositionMs)
                    }
                    val handled = isVerticalGesture || isSeekGesture
                    if (handled) binding.root.postDelayed(gestureFeedbackHideRunnable, GESTURE_FEEDBACK_HIDE_DELAY_MS)
                    return handled
                }
            }
            return false
        }

        private fun updateWindowBrightness(deltaY: Float, height: Int) {
            val brightness = PlayerGesturePolicy.adjustVertical(startBrightness, deltaY, height, 1, 100)
            playerBrightness = brightness / 100f
            window.attributes = window.attributes.apply { screenBrightness = playerBrightness }
            showGestureFeedback(getString(R.string.player_gesture_brightness, brightness))
        }

        private fun updateMediaVolume(deltaY: Float, height: Int) {
            val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val volume = PlayerGesturePolicy.adjustVertical(startVolume, deltaY, height, 0, maxVolume)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
            showGestureFeedback(getString(R.string.player_gesture_volume, volume * 100 / maxVolume.coerceAtLeast(1)))
        }
    }

    companion object {
        private const val EXTRA_MEDIA_KEY = "mediaKey"
        private const val EXTRA_DOWNLOAD_ID = "offlineDownloadId"
        private const val EXTRA_AUTO_PLAY_ANIME = "autoPlayAnime"
        private const val EXTRA_ANIME_SOURCE = "preferredAnimeSource"
        private const val NORMAL_PLAYER_HEIGHT_DP = 211
        private const val IN_APP_MINI_MIN_WIDTH_DP = 180
        private const val IN_APP_MINI_MARGIN_DP = 16
        private const val DEFAULT_SYSTEM_BRIGHTNESS = 128
        private const val GESTURE_FEEDBACK_HIDE_DELAY_MS = 1_500L

        /** 骨架淡入淡出时长：与 Material 的短过渡一致，不做循环闪烁。 */
        private const val SKELETON_FADE_MS = 180L
        fun offlineIntent(context: Context, taskId: String, mediaKey: String): Intent =
            intent(context, mediaKey).putExtra(EXTRA_DOWNLOAD_ID, taskId)

        fun intent(
            context: Context, mediaKey: String, autoPlayAnime: Boolean = false, preferredAnimeSource: String? = null,
        ): Intent =
            Intent(context, VideoPlayerActivity::class.java)
                .putExtra(EXTRA_MEDIA_KEY, mediaKey)
                .apply {
                    if (autoPlayAnime) putExtra(EXTRA_AUTO_PLAY_ANIME, true)
                    if (preferredAnimeSource != null) putExtra(EXTRA_ANIME_SOURCE, preferredAnimeSource)
                }
    }
}
