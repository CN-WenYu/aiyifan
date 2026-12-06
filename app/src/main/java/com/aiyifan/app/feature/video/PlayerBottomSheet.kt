package com.aiyifan.app.feature.video

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.WindowManager
import androidx.core.view.doOnPreDraw
import com.aiyifan.app.R
import com.aiyifan.app.core.ui.configureAppSheet
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.R as MaterialR

internal class PlayerBottomSheet(context: Context) :
    BottomSheetDialog(context, R.style.ThemeOverlay_Aiyifan_PlayerBottomSheet) {
    private var motion: PlayerPanelMotion? = null
    private var closing = false

    init {
        configureAppSheet()
    }

    override fun onStart() {
        super.onStart()
        window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        val surface = findViewById<View>(MaterialR.id.design_bottom_sheet) ?: return
        val scrim = findViewById<View>(MaterialR.id.touch_outside) ?: return
        scrim.setBackgroundColor(Color.BLACK)
        val transition = PlayerPanelMotion(surface, scrim, sideways = false, scrimOpacity = 0.32f)
        motion = transition
        // The Material outside view also handles tap-to-dismiss.
        scrim.alpha = 0f
        surface.doOnPreDraw { if (isShowing && !closing) transition.enter() }
        behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) = Unit
            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                if (!closing) scrim.alpha = 0.32f * (1f + slideOffset).coerceIn(0f, 1f)
            }
        })
    }

    override fun dismiss() = dismissAfter {}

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
