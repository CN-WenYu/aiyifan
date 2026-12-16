package com.aiyifan.app.feature.home

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import com.aiyifan.app.R
import com.aiyifan.app.core.model.VideoSummary
import com.bumptech.glide.Priority
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import kotlin.math.abs

internal data class HomeBannerHudText(
    val badge: String,
    val score: String?,
    val title: String,
    val subtitle: String,
    val extraSummary: String?,
)

internal fun VideoSummary.toBannerHudText(
    defaultBadge: String,
    showExtraSummary: Boolean,
): HomeBannerHudText {
    val status = updateStatus?.trim()?.takeIf { it.isNotEmpty() }
    val primaryCategory = contentType
        ?.substringBefore('·')
        ?.substringBefore('/')
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
    val badge = status ?: primaryCategory ?: defaultBadge
    val cleanScore = score?.trim()?.takeIf { it.isNotEmpty() && it != "0" && it != "0.0" }?.let { "★ $it" }
    val subtitle = listOfNotNull(
        year?.trim()?.takeIf { it.isNotEmpty() },
        area?.trim()?.takeIf { it.isNotEmpty() },
        primaryCategory?.takeIf { it != badge },
        mediaType?.trim()?.takeIf { it.isNotEmpty() && it != badge && primaryCategory == null },
    ).joinToString(" · ")
    val extra = if (showExtraSummary) {
        actor?.trim()?.takeIf { it.isNotEmpty() }?.let { "主演：$it" }
            ?: director?.trim()?.takeIf { it.isNotEmpty() }?.let { "导演：$it" }
    } else null
    return HomeBannerHudText(
        badge = badge,
        score = cleanScore,
        title = title,
        subtitle = subtitle,
        extraSummary = extra,
    )
}

// View.setCameraDistance 会把入参除以 densityDpi 传给 RenderNode，而 Skia Sk3DView 再乘 72 px/inch；
// 反向换算后可使 Skia 真实 3D 透视焦距恒等于 focalPx（3 * cardWidthPx），与密度无关且对齐策略投影基线。
internal fun skiaCameraDistance(focalPx: Float, densityDpi: Int): Float =
    (focalPx / 72f) * densityDpi

internal fun applyBannerPageTransform(
    page: View,
    position: Float,
    spec: HomeBannerLayoutSpec,
) {
    val density = page.resources.displayMetrics.density
    val absRaw = abs(position)
    val clamped = position.coerceIn(-1f, 1f)
    val absClamped = abs(clamped)
    val scale = (1f - (1f - spec.sideScale) * absClamped - (absRaw - absClamped) * 0.08f).coerceAtLeast(0.72f)
    page.scaleX = scale
    page.scaleY = scale
    val pageAlpha = if (absRaw <= 1f) {
        1f - 0.28f * absRaw
    } else {
        (0.72f * (1f - (absRaw - 1f) / 0.32f)).coerceIn(0f, 0.72f)
    }
    page.alpha = pageAlpha
    page.isClickable = absRaw < 1.2f
    page.rotationY = -clamped * spec.maxRotationDeg
    val focalPx = (page.width.takeIf { it > 0 } ?: spec.cardWidthPx) * HomePosterSizePolicy.CAMERA_FOCAL_CARD_MULTIPLIER
    page.cameraDistance = skiaCameraDistance(focalPx, page.resources.displayMetrics.densityDpi)
    page.translationX = if (absRaw <= 1f) {
        -position * page.width * spec.overlapFactor
    } else {
        val sign = if (position >= 0f) 1f else -1f
        val sideCenter = sign * page.width * (1f - spec.overlapFactor) * (1f - 0.28f * (absRaw - 1f)).coerceAtLeast(0f)
        sideCenter - position * page.width
    }
    val centerWeight = (1f - absRaw * 1.85f).coerceIn(0f, 1f)
    page.elevation = centerWeight * 5f * density
    page.translationZ = (1f - absRaw.coerceAtMost(1.5f)) * 0.5f
    page.findViewById<View>(R.id.bannerPageTopRow)?.apply {
        alpha = centerWeight
        translationY = -(1f - centerWeight) * 5f * density
    }
    page.findViewById<View>(R.id.bannerPageHud)?.apply {
        alpha = centerWeight
        translationY = (1f - centerWeight) * 6f * density
    }
    page.findViewById<View>(R.id.bannerPagePlay)?.apply {
        val playScale = 0.84f + 0.16f * centerWeight
        scaleX = playScale
        scaleY = playScale
    }
}

internal fun applyBannerSkeletonSpec(
    stage: View,
    centerCard: View,
    leftWing: View,
    rightWing: View,
    spec: HomeBannerLayoutSpec,
) {
    if (stage.layoutParams.height != spec.stageHeightPx) {
        stage.layoutParams = stage.layoutParams.apply { height = spec.stageHeightPx }
    }
    listOf(centerCard, leftWing, rightWing).forEach { card ->
        (card.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            if (lp.marginStart != spec.sideInsetPx || lp.marginEnd != spec.sideInsetPx) {
                lp.marginStart = spec.sideInsetPx
                lp.marginEnd = spec.sideInsetPx
                card.layoutParams = lp
            }
        }
    }
    val focalPx = spec.cardWidthPx * HomePosterSizePolicy.CAMERA_FOCAL_CARD_MULTIPLIER
    val camDist = skiaCameraDistance(focalPx, stage.resources.displayMetrics.densityDpi)
    val sideOffsetPx = spec.cardWidthPx * (1f - spec.overlapFactor)
    leftWing.apply {
        cameraDistance = camDist
        scaleX = spec.sideScale
        scaleY = spec.sideScale
        rotationY = spec.maxRotationDeg
        translationX = -sideOffsetPx
    }
    rightWing.apply {
        cameraDistance = camDist
        scaleX = spec.sideScale
        scaleY = spec.sideScale
        rotationY = -spec.maxRotationDeg
        translationX = sideOffsetPx
    }
}

internal fun buildBannerAuraDrawable(
    accentColor: Int,
    nightMode: Boolean,
    widthPx: Int,
    heightPx: Int,
): GradientDrawable {
    val alpha = if (nightMode) 64 else 32
    val tint = Color.argb(alpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
    val radius = minOf(widthPx.coerceAtLeast(1) * 0.48f, heightPx.coerceAtLeast(1) * 0.48f)
    return GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        gradientType = GradientDrawable.RADIAL_GRADIENT
        setGradientCenter(0.5f, 0.48f)
        gradientRadius = radius
        colors = intArrayOf(tint, Color.TRANSPARENT)
    }
}

internal fun loadBannerPoster(
    view: ImageView,
    coverUrl: String,
    images: RequestManager,
) {
    if (!canLoadBannerPoster(view)) return
    view.tag = coverUrl
    if (coverUrl.isBlank()) {
        images.clear(view)
        return
    }
    view.post {
        if (view.tag != coverUrl || !canLoadBannerPoster(view)) return@post
        val size = HomePosterSizePolicy.banner(view.width)
        val targetHeight = view.height.takeIf { it > 0 } ?: size.height
        images
            .load(coverUrl)
            .placeholder(R.drawable.bg_poster)
            .error(R.drawable.bg_poster)
            .diskCacheStrategy(DiskCacheStrategy.ALL)
            .priority(Priority.HIGH)
            .override(size.width, targetHeight)
            .transition(DrawableTransitionOptions.withCrossFade(160))
            .centerCrop()
            .into(view)
    }
}

private fun canLoadBannerPoster(view: View): Boolean {
    var context = view.context
    while (context is ContextWrapper) {
        if (context is Activity) return !context.isDestroyed && !context.isFinishing
        val base = context.baseContext
        if (base === context) break
        context = base
    }
    return true
}

internal fun rebuildBannerIndicatorDots(
    container: LinearLayout,
    count: Int,
    currentPage: Int,
    dotSize: Int,
    selectedWidth: Int,
    dotMargin: Int,
    accentColor: Int,
    inactiveColor: Int,
    inactiveAlpha: Int,
    onSelect: (Int) -> Unit,
) {
    container.removeAllViews()
    for (index in 0 until count) {
        val isSelected = index == currentPage
        val params = LinearLayout.LayoutParams(
            if (isSelected) selectedWidth else dotSize,
            dotSize,
        ).apply {
            if (index < count - 1) marginEnd = dotMargin
        }
        container.addView(View(container.context).apply {
            layoutParams = params
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dotSize / 2f
                setColor(if (isSelected) accentColor else inactiveColor)
                alpha = if (isSelected) 255 else inactiveAlpha
            }
            setOnClickListener { onSelect(index) }
        })
    }
}

