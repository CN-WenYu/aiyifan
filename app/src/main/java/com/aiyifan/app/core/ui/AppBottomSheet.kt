package com.aiyifan.app.core.ui

import android.app.Dialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.aiyifan.app.R
import com.aiyifan.app.databinding.SheetOptionsBinding

internal data class OptionsSheetToggle(
    @StringRes val label: Int,
    val checked: Boolean,
    val onChanged: (Boolean) -> Unit,
)

internal fun Context.createOptionsSheet(
    title: CharSequence,
    options: List<CharSequence>,
    selectedIndex: Int? = null,
    @StringRes closeLabel: Int? = null,
    toggle: OptionsSheetToggle? = null,
    onSelected: (Int) -> Unit,
): AppBottomSheetDialog =
    AppBottomSheetDialog(this).apply { setOptionsContent(title, options, selectedIndex, closeLabel, toggle, onSelected = onSelected) }

internal fun Dialog.setOptionsContent(
    title: CharSequence,
    options: List<CharSequence>,
    selectedIndex: Int? = null,
    @StringRes closeLabel: Int? = null,
    toggle: OptionsSheetToggle? = null,
    onChoose: ((() -> Unit) -> Unit)? = null,
    header: ((ViewGroup) -> View)? = null,
    compact: Boolean = false,
    onSelected: (Int) -> Unit,
) {
    val inflater = LayoutInflater.from(context)
    val binding = SheetOptionsBinding.inflate(inflater)
    binding.title.text = title
    ViewCompat.setAccessibilityHeading(binding.title, true)
    if (toggle != null) {
        binding.optionSwitch.apply {
            setText(toggle.label)
            isChecked = toggle.checked
            isVisible = true
            setOnCheckedChangeListener { _, checked -> toggle.onChanged(checked) }
        }
        val params = binding.choices.layoutParams as android.view.ViewGroup.MarginLayoutParams
        params.topMargin = 0
        binding.choices.layoutParams = params
    }
    if (header != null) {
        val container = binding.optionSwitch.parent as ViewGroup
        container.addView(header(container), container.indexOfChild(binding.optionSwitch))
    }
    if (compact) {
        val padding = context.resources.getDimensionPixelSize(R.dimen.dp_16)
        binding.optionsContent.updatePadding(padding, padding, padding, padding)
        binding.title.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            bottomMargin = context.resources.getDimensionPixelSize(R.dimen.dp_8)
        }
        binding.optionSwitch.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        binding.choices.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
    }
    options.forEachIndexed { index, label ->
        val layout = if (selectedIndex == null) R.layout.item_sheet_action else R.layout.item_sheet_choice
        val row = inflater.inflate(layout, binding.choices, false) as TextView
        row.id = View.generateViewId()
        row.text = label
        binding.choices.addView(row)
        if (row is RadioButton && index == selectedIndex) binding.choices.check(row.id)
        row.setOnClickListener {
            if (onChoose != null) {
                onChoose { onSelected(index) }
            } else if (this is AppBottomSheetDialog) {
                dismissAfter { onSelected(index) }
            } else {
                dismiss()
                onSelected(index)
            }
        }
    }
    binding.closeButton.isVisible = closeLabel != null
    closeLabel?.let(binding.closeButton::setText)
    binding.closeButton.setOnClickListener { dismiss() }
    if (this is AppBottomSheetDialog) setAppSheetContent(binding.root) else setContentView(binding.root)
}
