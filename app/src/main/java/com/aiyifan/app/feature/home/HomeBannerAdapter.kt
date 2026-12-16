package com.aiyifan.app.feature.home

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.aiyifan.app.R
import com.aiyifan.app.core.model.VideoSummary
import com.aiyifan.app.core.ui.calculateListDiff
import com.aiyifan.app.core.ui.clipToRoundedOutline
import com.aiyifan.app.core.ui.isMotionEnabled
import com.aiyifan.app.databinding.ItemHomeBannerBinding
import com.aiyifan.app.databinding.ItemHomeBannerPageBinding
import com.aiyifan.app.feature.home.HomeBannerCarouselPolicy.centerPosition
import com.aiyifan.app.feature.home.HomeBannerCarouselPolicy.videoIndex
import com.bumptech.glide.Priority
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import kotlin.math.abs

class HomeBannerAdapter(
    private val images: RequestManager,
    private val onClick: (VideoSummary) -> Unit,
) : RecyclerView.Adapter<HomeBannerAdapter.BannerViewHolder>() {
    private var videos = emptyList<VideoSummary>()
    private var isBannerVisible = true
    private var skeletonVisible = false
    private var currentBannerHolder: BannerViewHolder? = null

    fun submitList(videos: List<VideoSummary>) {
        if (this.videos == videos) return
        val previousCount = itemCount
        this.videos = videos
        notifyBannerChanged(previousCount)
    }

    fun setBannerVisible(isVisible: Boolean) {
        isBannerVisible = isVisible
        currentBannerHolder?.setFragmentVisible(isVisible)
    }

    fun updateViewport() {
        currentBannerHolder?.updateViewport()
    }

    fun showSkeleton(visible: Boolean) {
        if (skeletonVisible == visible) return
        val previousCount = itemCount
        skeletonVisible = visible
        notifyBannerChanged(previousCount)
    }

    private fun notifyBannerChanged(previousCount: Int) {
        when {
            previousCount == 0 && itemCount == 1 -> notifyItemInserted(0)
            previousCount == 1 && itemCount == 0 -> notifyItemRemoved(0)
            itemCount == 1 -> notifyItemChanged(0)
        }
    }

    override fun getItemCount(): Int = if (videos.isNotEmpty() || skeletonVisible) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BannerViewHolder = BannerViewHolder(
        images, ItemHomeBannerBinding.inflate(LayoutInflater.from(parent.context), parent, false), onClick,
    )

    override fun onBindViewHolder(holder: BannerViewHolder, position: Int) {
        currentBannerHolder?.takeIf { it !== holder }?.cancelAutoScroll()
        currentBannerHolder = holder
        holder.bind(videos, isBannerVisible)
        holder.showSkeleton(skeletonVisible && videos.isEmpty())
    }

    override fun onViewRecycled(holder: BannerViewHolder) {
        holder.setAttached(false, isBannerVisible)
        if (currentBannerHolder === holder) currentBannerHolder = null
        super.onViewRecycled(holder)
    }

    override fun onViewDetachedFromWindow(holder: BannerViewHolder) {
        holder.setAttached(false, isBannerVisible)
        if (currentBannerHolder === holder) currentBannerHolder = null
        super.onViewDetachedFromWindow(holder)
    }

    override fun onViewAttachedToWindow(holder: BannerViewHolder) {
        currentBannerHolder = holder
        holder.setAttached(true, isBannerVisible)
        super.onViewAttachedToWindow(holder)
    }

    class BannerViewHolder(
        private val images: RequestManager,
        private val binding: ItemHomeBannerBinding,
        private val onClick: (VideoSummary) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        private val pageAdapter = BannerPageAdapter(images, onClick)
        private var videos = emptyList<VideoSummary>()
        private var isAttached = false
        private var isFragmentVisible = true
        private val visibleRect = Rect()
        private var inViewport = false
        private var selectedIndex = -1
        private var currentAuraColor = AURA_PALETTE[0]
        private var auraAnimator: ValueAnimator? = null
        private val dotAnimators = mutableMapOf<View, ValueAnimator>()

        private val autoScroll = Runnable {
            if (canAutoScroll()) {
                binding.bannerPager.setCurrentItem(
                    HomeBannerCarouselPolicy.nextPage(binding.bannerPager.currentItem, videos.size),
                    true,
                )
            }
        }

        init {
            binding.root.onTouchChanged = ::scheduleAutoScroll
            binding.root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateViewport() }
            binding.bannerPager.adapter = pageAdapter
            binding.bannerPager.offscreenPageLimit = 3
            (binding.bannerPager.getChildAt(0) as? RecyclerView)?.apply {
                // 内层列表保留侧卡留白，整个轮播宽度都能接收原生滑动。
                val inset = resources.getDimensionPixelSize(R.dimen.dp_80)
                setPadding(inset, 0, inset, 0)
                clipToPadding = false
                clipChildren = false
                overScrollMode = View.OVER_SCROLL_NEVER
            }
            binding.bannerPager.setPageTransformer { page, position ->
                val clamped = position.coerceIn(-1.5f, 1.5f)
                val absPos = abs(clamped)
                val scale = (1f - 0.17f * absPos).coerceAtLeast(0.72f)
                page.scaleX = scale
                page.scaleY = scale
                page.alpha = (1f - 0.28f * absPos).coerceAtLeast(0.45f)
                page.rotationY = -clamped * 22f
                page.cameraDistance = page.resources.displayMetrics.density * 2200f
                page.translationX = -clamped * page.width * 0.28f
                page.translationZ = (1f - absPos) * 16f

                val centerWeight = (1f - absPos * 1.8f).coerceIn(0f, 1f)
                page.findViewById<View>(R.id.bannerPageBadge)?.apply {
                    alpha = centerWeight
                    translationY = -(1f - centerWeight) * 10f
                }
                page.findViewById<View>(R.id.bannerPagePlay)?.apply {
                    alpha = centerWeight
                    val playScale = 0.82f + 0.18f * centerWeight
                    scaleX = playScale
                    scaleY = playScale
                }
            }
            binding.bannerPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val index = videoIndex(position, videos.size)
                    if (index == selectedIndex) return
                    selectedIndex = index
                    updateIndicator(index)
                    updateFocusCaptionAndAura(index, animate = true)
                }

                override fun onPageScrollStateChanged(state: Int) {
                    val pager = binding.bannerPager
                    if (state == ViewPager2.SCROLL_STATE_IDLE && videos.size > 1) {
                        val center = centerPosition(pager.currentItem, videos.size)
                        if (center != pager.currentItem) pager.setCurrentItem(center, false)
                    }
                    scheduleAutoScroll()
                }
            })
        }

        fun bind(videos: List<VideoSummary>, isFragmentVisible: Boolean) {
            cancelAutoScroll()
            if (binding.bannerPager.isFakeDragging) binding.bannerPager.endFakeDrag()
            val currentKey = this.videos.getOrNull(selectedIndex)?.mediaKey
            this.videos = videos
            this.isFragmentVisible = isFragmentVisible
            pageAdapter.submitList(videos)
            val startIndex = videos.indexOfFirst { it.mediaKey == currentKey }.takeIf { it >= 0 }
                ?: if (videos.size >= 3) 1 else 0
            selectedIndex = startIndex
            binding.bannerPager.setCurrentItem(centerPosition(startIndex, videos.size), false)
            updateIndicator(startIndex)
            updateFocusCaptionAndAura(startIndex, animate = false)
            scheduleAutoScroll()
        }

        fun showSkeleton(visible: Boolean) {
            binding.homeBannerSkeleton.isVisible = visible
            binding.bannerPager.isVisible = !visible
            binding.bannerCaptionGroup.isVisible = !visible && videos.isNotEmpty()
        }

        fun setAttached(isAttached: Boolean, isFragmentVisible: Boolean) {
            this.isAttached = isAttached
            this.isFragmentVisible = isFragmentVisible
            if (isAttached) {
                updateViewport()
            } else {
                inViewport = false
                cancelAutoScroll()
            }
        }

        fun setFragmentVisible(isVisible: Boolean) {
            isFragmentVisible = isVisible
            if (isVisible) binding.root.post { updateViewport() }
            scheduleAutoScroll()
        }

        fun updateViewport() {
            val visible = isAttached && binding.root.getGlobalVisibleRect(visibleRect)
            if (visible == inViewport) return
            inViewport = visible
            scheduleAutoScroll()
        }

        fun cancelAutoScroll() {
            binding.root.removeCallbacks(autoScroll)
            auraAnimator?.cancel()
            dotAnimators.values.forEach { it.cancel() }
            dotAnimators.clear()
        }

        private fun scheduleAutoScroll() {
            binding.root.removeCallbacks(autoScroll)
            if (canAutoScroll()) {
                binding.root.postDelayed(autoScroll, AUTO_SCROLL_DELAY_MS)
            }
        }

        private fun canAutoScroll(): Boolean =
            HomeBannerCarouselPolicy.canAutoScroll(
                videos.size,
                isVisible = isAttached && isFragmentVisible && inViewport,
                isTouching = binding.root.isTouching,
                isIdle = binding.bannerPager.scrollState == ViewPager2.SCROLL_STATE_IDLE,
            )

        private fun updateFocusCaptionAndAura(position: Int, animate: Boolean) {
            val video = videos.getOrNull(position)
            binding.bannerCaptionGroup.isVisible = video != null
            if (video != null) {
                val subtitle = listOfNotNull(
                    video.score?.takeIf { it.isNotBlank() }?.let { "★ $it" },
                    video.year?.takeIf { it.isNotBlank() },
                    video.contentType?.substringBefore('·')?.takeIf { it.isNotBlank() },
                    video.updateStatus?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                val applyText = {
                    binding.bannerCaptionTitle.text = video.title
                    binding.bannerCaptionSubtitle.text = subtitle
                    binding.bannerCaptionSubtitle.isVisible = subtitle.isNotBlank()
                }
                if (animate && isMotionEnabled(binding.root.context)) {
                    binding.bannerCaptionGroup.animate().cancel()
                    binding.bannerCaptionGroup.alpha = 0f
                    binding.bannerCaptionGroup.translationY = 10f
                    applyText()
                    binding.bannerCaptionGroup.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(220L)
                        .start()
                } else {
                    binding.bannerCaptionGroup.alpha = 1f
                    binding.bannerCaptionGroup.translationY = 0f
                    applyText()
                }
            }

            val targetColor = AURA_PALETTE[position % AURA_PALETTE.size]
            if (animate && isMotionEnabled(binding.root.context)) {
                auraAnimator?.cancel()
                auraAnimator = ValueAnimator.ofObject(ArgbEvaluator(), currentAuraColor, targetColor).apply {
                    duration = 450L
                    interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
                    addUpdateListener { anim ->
                        currentAuraColor = anim.animatedValue as Int
                        applyAuraBackground(currentAuraColor)
                    }
                    start()
                }
            } else {
                currentAuraColor = targetColor
                applyAuraBackground(targetColor)
            }
        }

        private fun applyAuraBackground(accentColor: Int) {
            val radius = binding.root.resources.getDimension(R.dimen.radius_xl)
            val nightMode = (binding.root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val alpha = if (nightMode) 72 else 56
            val tint = Color.argb(alpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            val widthPx = binding.bannerFrame.width.takeIf { it > 0 }
                ?: binding.root.resources.displayMetrics.widthPixels
            binding.bannerFrame.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                gradientType = GradientDrawable.RADIAL_GRADIENT
                setGradientCenter(0.5f, 0.24f)
                gradientRadius = widthPx * 0.68f
                colors = intArrayOf(tint, Color.TRANSPARENT)
                cornerRadius = radius
            }
        }

        private fun updateIndicator(position: Int) {
            binding.bannerPageIndicator.visibility = if (videos.size > 1) View.VISIBLE else View.GONE
            if (videos.size > 1) renderIndicatorDots(position) else binding.bannerPageIndicator.removeAllViews()
        }

        private fun renderIndicatorDots(currentPage: Int) {
            val density = binding.root.resources.displayMetrics.density
            val dotSize = HomePosterSizePolicy.pxFromDp(INDICATOR_DOT_SIZE_DP, density)
            val selectedWidth = HomePosterSizePolicy.pxFromDp(INDICATOR_SELECTED_WIDTH_DP, density)
            val dotMargin = HomePosterSizePolicy.pxFromDp(INDICATOR_DOT_MARGIN_DP, density)
            val accentColor = binding.root.context.getColor(R.color.accent)
            val inactiveColor = binding.root.context.getColor(R.color.text_secondary)
            if (binding.bannerPageIndicator.childCount != videos.size) {
                dotAnimators.values.forEach { it.cancel() }
                dotAnimators.clear()
                binding.bannerPageIndicator.removeAllViews()
                videos.indices.forEach { index ->
                    val isSelected = index == currentPage
                    val params = LinearLayout.LayoutParams(
                        if (isSelected) selectedWidth else dotSize,
                        dotSize,
                    ).apply {
                        if (index < videos.lastIndex) marginEnd = dotMargin
                    }
                    binding.bannerPageIndicator.addView(View(binding.root.context).apply {
                        layoutParams = params
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dotSize / 2f
                            setColor(if (isSelected) accentColor else inactiveColor)
                            alpha = if (isSelected) 255 else INDICATOR_INACTIVE_ALPHA
                        }
                        setOnClickListener { binding.bannerPager.setCurrentItem(centerPosition(index, videos.size), true) }
                    })
                }
                return
            }
            val animate = isMotionEnabled(binding.root.context)
            videos.indices.forEach { index ->
                val dot = binding.bannerPageIndicator.getChildAt(index) ?: return@forEach
                val isSelected = index == currentPage
                val targetWidth = if (isSelected) selectedWidth else dotSize
                (dot.background as? GradientDrawable)?.apply {
                    setColor(if (isSelected) accentColor else inactiveColor)
                    alpha = if (isSelected) 255 else INDICATOR_INACTIVE_ALPHA
                }
                val startWidth = dot.layoutParams.width
                if (startWidth != targetWidth) {
                    dotAnimators.remove(dot)?.cancel()
                    if (animate) {
                        dotAnimators[dot] = ValueAnimator.ofInt(startWidth, targetWidth).apply {
                            duration = 240L
                            addUpdateListener { anim ->
                                dot.layoutParams = (dot.layoutParams as LinearLayout.LayoutParams).apply {
                                    width = anim.animatedValue as Int
                                }
                            }
                            start()
                        }
                    } else {
                        dot.layoutParams = (dot.layoutParams as LinearLayout.LayoutParams).apply {
                            width = targetWidth
                        }
                    }
                }
            }
        }

        private companion object {
            const val INDICATOR_DOT_SIZE_DP = 6
            const val INDICATOR_SELECTED_WIDTH_DP = 18
            const val INDICATOR_DOT_MARGIN_DP = 5
            const val INDICATOR_INACTIVE_ALPHA = 84
            val AURA_PALETTE = intArrayOf(
                0xFFFF7A1A.toInt(),
                0xFF3B82F6.toInt(),
                0xFF8B5CF6.toInt(),
                0xFF10B981.toInt(),
                0xFFF59E0B.toInt(),
            )
        }
    }

    private class BannerPageAdapter(
        private val images: RequestManager,
        private val onClick: (VideoSummary) -> Unit,
    ) : RecyclerView.Adapter<BannerPageViewHolder>() {
        private data class Page(val group: Int, val video: VideoSummary)

        private var pages = emptyList<Page>()

        fun submitList(videos: List<VideoSummary>) {
            val updated = List(HomeBannerCarouselPolicy.pagerSize(videos.size)) { position ->
                Page(position / videos.size, videos[videoIndex(position, videos.size)])
            }
            val diff = calculateListDiff(pages, updated, sameItem = { old, new ->
                old.group == new.group && old.video.mediaKey == new.video.mediaKey
            })
            pages = updated
            diff.dispatchUpdatesTo(this)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BannerPageViewHolder {
            val binding = ItemHomeBannerPageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            binding.bannerCardRoot.clipToRoundedOutline()
            binding.bannerPagePoster.clipToRoundedOutline()
            return BannerPageViewHolder(images, binding, onClick)
        }

        override fun onBindViewHolder(holder: BannerPageViewHolder, position: Int) {
            holder.bind(pages[position].video)
        }

        override fun onViewRecycled(holder: BannerPageViewHolder) {
            holder.recycle()
            super.onViewRecycled(holder)
        }

        override fun getItemCount(): Int = pages.size
    }

    private class BannerPageViewHolder(
        private val images: RequestManager,
        private val binding: ItemHomeBannerPageBinding,
        private val onClick: (VideoSummary) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(video: VideoSummary) {
            bindBannerPoster(binding.bannerPagePoster, video.coverUrl, images)
            binding.bannerPageTitle.text = video.title
            val badgeText = video.score?.takeIf { it.isNotBlank() }?.let { "★ $it" }
                ?: video.updateStatus?.takeIf { it.isNotBlank() }
                ?: binding.root.context.getString(R.string.home_featured_badge)
            binding.bannerPageBadge.text = badgeText
            binding.root.setOnClickListener { onClick(video) }
        }

        fun recycle() {
            binding.bannerPagePoster.tag = null
            images.clear(binding.bannerPagePoster)
        }
    }

    private companion object {
        const val AUTO_SCROLL_DELAY_MS = 5_000L

        fun bindBannerPoster(
            view: android.widget.ImageView,
            coverUrl: String,
            images: RequestManager,
        ) = bindPoster(view, coverUrl, images, isHighPriority = true, HomePosterSizePolicy::banner)

        private fun bindPoster(
            view: android.widget.ImageView,
            coverUrl: String,
            images: RequestManager,
            isHighPriority: Boolean,
            sizeForWidth: (Int) -> HomeImageSize,
        ) {
            if (!canLoadPoster(view)) return
            view.tag = coverUrl
            if (coverUrl.isBlank()) {
                images.clear(view)
            } else {
                view.post {
                    if (view.tag != coverUrl || !canLoadPoster(view)) return@post
                    val size = sizeForWidth(view.width)
                    images
                        .load(coverUrl)
                        .placeholder(R.drawable.bg_poster)
                        .error(R.drawable.bg_poster)
                        .diskCacheStrategy(DiskCacheStrategy.ALL)
                        .priority(if (isHighPriority) Priority.HIGH else Priority.NORMAL)
                        .override(size.width, size.height)
                        .transition(DrawableTransitionOptions.withCrossFade(160))
                        .centerCrop()
                        .into(view)
                }
            }
        }

        private fun canLoadPoster(view: View): Boolean {
            var context = view.context
            while (context is android.content.ContextWrapper) {
                if (context is android.app.Activity) return !context.isDestroyed && !context.isFinishing
                val base = context.baseContext
                if (base === context) break
                context = base
            }
            return true
        }
    }
}
