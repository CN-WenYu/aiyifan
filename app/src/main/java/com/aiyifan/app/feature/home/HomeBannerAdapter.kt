package com.aiyifan.app.feature.home

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.ImageView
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
import com.bumptech.glide.RequestManager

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
        images = images,
        binding = ItemHomeBannerBinding.inflate(LayoutInflater.from(parent.context), parent, false),
        initialWidthPx = parent.width.takeIf { it > 0 } ?: parent.resources.displayMetrics.widthPixels,
        onClick = onClick,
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
        images: RequestManager,
        private val binding: ItemHomeBannerBinding,
        initialWidthPx: Int,
        private val onClick: (VideoSummary) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        private val pageAdapter = BannerPageAdapter(images) { pagePosition, video ->
            if (pagePosition != RecyclerView.NO_POSITION && pagePosition != binding.bannerPager.currentItem) {
                binding.bannerPager.setCurrentItem(pagePosition, true)
            } else {
                onClick(video)
            }
        }
        private var videos = emptyList<VideoSummary>()
        private var isAttached = false
        private var isFragmentVisible = true
        private val visibleRect = Rect()
        private var inViewport = false
        private var selectedIndex = -1
        private var currentAuraColor = AURA_PALETTE[0]
        private var auraAnimator: ValueAnimator? = null
        private val dotAnimators = mutableMapOf<View, ValueAnimator>()
        private var appliedWidthPx = -1
        private var appliedWindowHeightDp = -1
        private var layoutSpec: HomeBannerLayoutSpec = computeLayoutSpec(initialWidthPx)

        private val autoScroll = Runnable {
            if (canAutoScroll()) {
                binding.bannerPager.setCurrentItem(
                    HomeBannerCarouselPolicy.nextPage(binding.bannerPager.currentItem, videos.size),
                    true,
                )
            }
        }

        init {
            val cardRadius = binding.root.resources.getDimension(R.dimen.home_banner_card_radius)
            binding.bannerSkeletonCenterCard.clipToRoundedOutline(cardRadius)
            binding.bannerSkeletonLeftWing.clipToRoundedOutline(cardRadius)
            binding.bannerSkeletonRightWing.clipToRoundedOutline(cardRadius)
            binding.root.onTouchChanged = ::scheduleAutoScroll
            binding.root.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                val measuredWidth = right - left
                val winHeightDp = binding.root.resources.configuration.screenHeightDp
                if (measuredWidth > 0 && (measuredWidth != appliedWidthPx || winHeightDp != appliedWindowHeightDp)) {
                    binding.root.post { applyLayoutSpec(measuredWidth); applyAuraBackground(currentAuraColor) }
                } else if (bottom - top != oldBottom - oldTop || right - left != oldRight - oldLeft) {
                    applyAuraBackground(currentAuraColor)
                }
                updateViewport()
            }
            binding.bannerPager.adapter = pageAdapter
            binding.bannerPager.offscreenPageLimit = 3
            (binding.bannerPager.getChildAt(0) as? RecyclerView)?.apply {
                clipToPadding = false
                clipChildren = false
                overScrollMode = View.OVER_SCROLL_NEVER
            }
            applyLayoutSpec(initialWidthPx)
            binding.bannerPager.setPageTransformer { page, position ->
                applyBannerPageTransform(page, position, layoutSpec)
            }
            binding.bannerPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val index = videoIndex(position, videos.size)
                    if (index == selectedIndex) return
                    selectedIndex = index
                    updateIndicator(index)
                    updateFocusAura(index, animate = true)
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

        private fun computeLayoutSpec(containerWidthPx: Int): HomeBannerLayoutSpec {
            val res = binding.root.resources
            val widthPx = containerWidthPx.takeIf { it > 0 } ?: res.displayMetrics.widthPixels
            return HomePosterSizePolicy.bannerLayout(
                containerWidthPx = widthPx,
                windowHeightDp = res.configuration.screenHeightDp,
                pageInsetPx = res.getDimensionPixelSize(R.dimen.page_content_inset),
                density = res.displayMetrics.density,
            )
        }

        private fun applyLayoutSpec(containerWidthPx: Int) {
            val res = binding.root.resources
            val widthPx = containerWidthPx.takeIf { it > 0 } ?: res.displayMetrics.widthPixels
            val winHeightDp = res.configuration.screenHeightDp
            if (widthPx == appliedWidthPx && winHeightDp == appliedWindowHeightDp) return
            appliedWidthPx = widthPx
            appliedWindowHeightDp = winHeightDp
            val spec = computeLayoutSpec(widthPx)
            layoutSpec = spec
            if (binding.bannerStageContainer.layoutParams.height != spec.stageHeightPx) {
                binding.bannerStageContainer.layoutParams = binding.bannerStageContainer.layoutParams.apply {
                    height = spec.stageHeightPx
                }
            }
            (binding.bannerPager.getChildAt(0) as? RecyclerView)?.let { recycler ->
                if (recycler.paddingLeft != spec.sideInsetPx || recycler.paddingRight != spec.sideInsetPx) {
                    recycler.setPadding(spec.sideInsetPx, 0, spec.sideInsetPx, 0)
                }
            }
            applyBannerSkeletonSpec(
                stage = binding.bannerSkeletonStage,
                centerCard = binding.bannerSkeletonCenterCard,
                leftWing = binding.bannerSkeletonLeftWing,
                rightWing = binding.bannerSkeletonRightWing,
                spec = spec,
            )
            pageAdapter.setShowExtraSummary(spec.showExtraSummary)
            binding.bannerPager.requestTransform()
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
            updateFocusAura(startIndex, animate = false)
            scheduleAutoScroll()
        }

        fun showSkeleton(visible: Boolean) {
            binding.homeBannerSkeleton.isVisible = visible
            binding.bannerStageContainer.isVisible = !visible
            binding.bannerPager.isVisible = !visible
            binding.bannerPageIndicator.isVisible = !visible && videos.size > 1
            if (visible) binding.bannerFrame.background = null else if (videos.isNotEmpty()) applyAuraBackground(currentAuraColor)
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

        private fun canAutoScroll(): Boolean = HomeBannerCarouselPolicy.canAutoScroll(
            videos.size, isVisible = isAttached && isFragmentVisible && inViewport,
            isTouching = binding.root.isTouching, isIdle = binding.bannerPager.scrollState == ViewPager2.SCROLL_STATE_IDLE,
        )

        private fun updateFocusAura(position: Int, animate: Boolean) {
            val targetColor = AURA_PALETTE[position.coerceAtLeast(0) % AURA_PALETTE.size]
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
            if (binding.homeBannerSkeleton.isVisible || videos.isEmpty()) { binding.bannerFrame.background = null; return }
            val res = binding.root.resources
            val night = (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val w = binding.bannerFrame.width.takeIf { it > 0 } ?: appliedWidthPx.takeIf { it > 0 } ?: res.displayMetrics.widthPixels
            val h = binding.bannerFrame.height.takeIf { it > 0 } ?: (layoutSpec.stageHeightPx + 96)
            binding.bannerFrame.background = buildBannerAuraDrawable(accentColor, night, w, h)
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
                rebuildBannerIndicatorDots(
                    container = binding.bannerPageIndicator,
                    count = videos.size,
                    currentPage = currentPage,
                    dotSize = dotSize,
                    selectedWidth = selectedWidth,
                    dotMargin = dotMargin,
                    accentColor = accentColor,
                    inactiveColor = inactiveColor,
                    inactiveAlpha = INDICATOR_INACTIVE_ALPHA,
                ) { index ->
                    binding.bannerPager.setCurrentItem(centerPosition(index, videos.size), true)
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
        private val onPageTap: (Int, VideoSummary) -> Unit,
    ) : RecyclerView.Adapter<BannerPageViewHolder>() {
        private data class Page(val group: Int, val video: VideoSummary)

        private var pages = emptyList<Page>()
        private var showExtraSummary = false

        fun setShowExtraSummary(show: Boolean) {
            if (showExtraSummary == show) return
            showExtraSummary = show
            if (pages.isNotEmpty()) notifyItemRangeChanged(0, pages.size, EXTRA_SUMMARY_PAYLOAD)
        }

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
            val radiusPx = parent.resources.getDimension(R.dimen.home_banner_card_radius)
            binding.bannerCardRoot.clipToRoundedOutline(radiusPx)
            binding.bannerPagePoster.clipToRoundedOutline(radiusPx)
            return BannerPageViewHolder(images, binding, onPageTap)
        }

        override fun onBindViewHolder(holder: BannerPageViewHolder, position: Int) {
            holder.bind(pages[position].video, showExtraSummary)
        }

        override fun onBindViewHolder(holder: BannerPageViewHolder, position: Int, payloads: MutableList<Any>) {
            if (payloads.contains(EXTRA_SUMMARY_PAYLOAD)) {
                holder.bindExtraSummary(pages[position].video, showExtraSummary)
            } else {
                super.onBindViewHolder(holder, position, payloads)
            }
        }

        override fun onViewRecycled(holder: BannerPageViewHolder) {
            holder.recycle()
            super.onViewRecycled(holder)
        }

        override fun getItemCount(): Int = pages.size

        private companion object {
            const val EXTRA_SUMMARY_PAYLOAD = "extra_summary"
        }
    }

    private class BannerPageViewHolder(
        private val images: RequestManager,
        private val binding: ItemHomeBannerPageBinding,
        private val onPageTap: (Int, VideoSummary) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(video: VideoSummary, showExtraSummary: Boolean) {
            bindBannerPoster(binding.bannerPagePoster, video.coverUrl, images)
            val hud = video.toBannerHudText(
                defaultBadge = binding.root.context.getString(R.string.home_featured_badge),
                showExtraSummary = showExtraSummary,
            )
            binding.bannerPageBadge.text = hud.badge
            binding.bannerPageScore.text = hud.score.orEmpty()
            binding.bannerPageScore.isVisible = hud.score != null
            binding.bannerPageTitle.text = hud.title
            binding.bannerPageSubtitle.text = hud.subtitle
            binding.bannerPageSubtitle.isVisible = hud.subtitle.isNotEmpty()
            binding.bannerPageDesc.text = hud.extraSummary.orEmpty()
            binding.bannerPageDesc.isVisible = hud.extraSummary != null
            binding.root.setOnClickListener { onPageTap(bindingAdapterPosition, video) }
        }

        fun bindExtraSummary(video: VideoSummary, showExtraSummary: Boolean) {
            val extra = video.toBannerHudText("", showExtraSummary).extraSummary
            binding.bannerPageDesc.text = extra.orEmpty()
            binding.bannerPageDesc.isVisible = extra != null
        }

        fun recycle() {
            binding.bannerPagePoster.tag = null
            images.clear(binding.bannerPagePoster)
        }
    }

    private companion object {
        const val AUTO_SCROLL_DELAY_MS = 5_000L

        fun bindBannerPoster(
            view: ImageView,
            coverUrl: String,
            images: RequestManager,
        ) = loadBannerPoster(view, coverUrl, images)
    }
}
