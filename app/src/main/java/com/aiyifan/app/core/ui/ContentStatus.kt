package com.aiyifan.app.core.ui

import android.content.Context
import android.content.res.ColorStateList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import com.aiyifan.app.R
import com.aiyifan.app.databinding.ViewContentStatusBinding

internal enum class ContentStatusKind(@param:DrawableRes val icon: Int) {
    ERROR(R.drawable.ic_content_error),
    OFFLINE(R.drawable.ic_network_off),
    EMPTY(R.drawable.ic_content_empty),
}

internal fun Context.hasValidatedInternet(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

internal fun ViewContentStatusBinding.renderContentStatus(
    @StringRes message: Int?,
    @StringRes actionLabel: Int = R.string.home_status_retry,
    kind: ContentStatusKind? = null,
    compact: Boolean = false,
    detectOffline: Boolean = true,
    onAction: (() -> Unit)? = null,
) {
    val context = root.context
    val offline = message != null && kind == ContentStatusKind.ERROR && detectOffline && !context.hasValidatedInternet()
    val title = if (offline) R.string.home_status_offline else message
    val appearance = if (offline) ContentStatusKind.OFFLINE else kind
    root.isVisible = message != null || onAction != null
    statusMessage.isVisible = message != null
    title?.let(statusMessage::setText)
    statusIcon.isVisible = title != null && appearance != null && !compact
    if (statusIcon.isVisible && appearance != null) {
        val badgeColor = if (appearance == ContentStatusKind.ERROR) R.color.chip_selected else R.color.chip_bg
        val iconColor = if (appearance == ContentStatusKind.ERROR) R.color.accent_text else R.color.text_secondary
        statusIcon.setImageResource(appearance.icon)
        statusIcon.backgroundTintList = ColorStateList.valueOf(context.getColor(badgeColor))
        statusIcon.imageTintList = ColorStateList.valueOf(context.getColor(iconColor))
    }
    retryButton.isVisible = onAction != null
    retryButton.setText(actionLabel)
    val refresh = actionLabel == R.string.home_status_retry || actionLabel == R.string.navigation_retry ||
        actionLabel == R.string.content_refresh_action
    retryButton.setIconResource(if (refresh) R.drawable.ic_refresh else 0)
    retryButton.updateLayoutParams<ViewGroup.MarginLayoutParams> {
        topMargin = if (message == null) 0 else root.resources.getDimensionPixelSize(
            if (compact) R.dimen.dp_8 else R.dimen.dp_16,
        )
    }
    retryButton.setOnClickListener(onAction?.let { action -> View.OnClickListener { action() } })
}
