package com.aiyifan.app.core.ui

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.updatePadding
import com.aiyifan.app.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.R as MaterialR
import kotlin.math.roundToInt

internal class AppBottomSheetDialog(context: Context) :
    BottomSheetDialog(context, R.style.ThemeOverlay_Aiyifan_BottomSheet) {
    private var motion: PanelMotion? = null
    private var slideCallback: BottomSheetBehavior.BottomSheetCallback? = null
    private var closing = false

    init {
        behavior.apply {
            maxWidth = (640 * context.resources.displayMetrics.density).roundToInt()
            skipCollapsed = true
            setShouldRemoveExpandedCorners(false)
        }
        dismissWithAnimation = true
    }

    fun setAppSheetContent(content: View) {
        setContentView(content)
        val left = content.paddingLeft
        val right = content.paddingRight
        val bottom = content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(left = left + bars.left, right = right + bars.right, bottom = bottom + maxOf(bars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(content)
    }

    @Suppress("DEPRECATION")
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val dialogWindow = window ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) dialogWindow.isNavigationBarContrastEnforced = false
        val lightSurface = ColorUtils.calculateLuminance(context.getColor(R.color.surface)) > 0.5
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O && lightSurface) {
            // Android 7 uses white navigation buttons even over a light surface.
            dialogWindow.navigationBarColor = 0x70000000
        }
        WindowCompat.getInsetsController(dialogWindow, dialogWindow.decorView).isAppearanceLightNavigationBars = lightSurface
    }

    override fun onStart() {
        super.onStart()
        closing = false
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        val surface = findViewById<View>(MaterialR.id.design_bottom_sheet) ?: return
        val scrim = findViewById<View>(MaterialR.id.touch_outside) ?: return
        scrim.setBackgroundColor(Color.BLACK)
        surface.translationY = 0f
        val transition = PanelMotion(surface, scrim, sideways = false, scrimOpacity = 0.32f)
        motion = transition
        scrim.alpha = 0f
        surface.doOnPreDraw { if (isShowing && !closing) transition.enter() }
        val callback = object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) = Unit
            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                if (!closing) scrim.alpha = 0.32f * (1f + slideOffset).coerceIn(0f, 1f)
            }
        }
        slideCallback = callback
        behavior.addBottomSheetCallback(callback)
    }

    override fun onStop() {
        slideCallback?.let(behavior::removeBottomSheetCallback)
        slideCallback = null
        motion?.cancel()
        motion = null
        super.onStop()
    }

    override fun dismiss() = dismissAfter {}

    override fun cancel() {
        if (!closing) super.cancel()
    }

    fun dismissAfter(after: () -> Unit) {
        if (!isShowing || closing) return
        closing = true
        val finish = {
            dismissImmediately()
            after()
        }
        val transition = motion
        if (transition == null || behavior.state == BottomSheetBehavior.STATE_HIDDEN) finish()
        else transition.exit(finish)
    }

    fun dismissImmediately() {
        closing = true
        motion?.cancel()
        super.dismiss()
    }
}
