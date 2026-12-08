package com.aiyifan.app.feature.video

import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import android.view.LayoutInflater
import android.widget.RadioButton
import androidx.core.view.isVisible
import androidx.core.view.doOnLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTrackNameProvider
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import com.aiyifan.app.R
import com.aiyifan.app.core.ui.AppBottomSheetDialog
import com.aiyifan.app.core.ui.OptionsSheetToggle
import com.aiyifan.app.databinding.ViewPlayerMenuOptionsBinding
import com.aiyifan.app.core.ui.setOptionsContent
import androidx.media3.ui.R as MediaR
import kotlin.math.abs

@androidx.annotation.OptIn(UnstableApi::class)
internal enum class PlayerPictureMode(val label: Int, val resizeMode: Int) {
    FIT(R.string.player_picture_fit, AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FILL(R.string.player_picture_fill, AspectRatioFrameLayout.RESIZE_MODE_FILL),
    CROP(R.string.player_picture_crop, AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
}

/** Routes Media3 control buttons to bottom sheets while keeping the player's selection rules. */
@UnstableApi
internal class PlayerSettingsSheet(
    private val activity: AppCompatActivity,
    private val playerView: PlayerView,
    private val toggleOption: () -> OptionsSheetToggle? = { null },
    private val autoAdvanceOption: (() -> OptionsSheetToggle)? = null,
    private val portraitTimer: (() -> Unit)? = null,
    private val sidePanel: () -> PlayerSidePanel? = { null },
    private val present: (Dialog) -> Unit = Dialog::show,
    private val extraOption: () -> Pair<Int, () -> Unit>? = { null },
    private val pictureMode: (() -> PlayerPictureMode)? = null,
    private val onPictureModeChanged: (PlayerPictureMode) -> Unit = {},
) : DefaultLifecycleObserver {
    private var dialog: Dialog? = null

    init {
        activity.lifecycle.addObserver(this)
        playerView.findViewById<View>(MediaR.id.exo_settings)?.setOnClickListener {
            showSettings()
        }
        playerView.findViewById<View>(MediaR.id.exo_subtitle)?.setOnClickListener {
            playerView.player?.let { player -> showTracks(player, C.TRACK_TYPE_TEXT) }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        when (val current = dialog) {
            is PlayerSidePanel -> current.dismissImmediately()
            is AppBottomSheetDialog -> current.dismissImmediately()
            else -> current?.dismiss()
        }
        dialog = null
    }

    fun showSpeed() = showSpeed(
        SPEEDS,
        activity.resources.getStringArray(MediaR.array.exo_controls_playback_speeds).toList(),
        MediaR.string.exo_controls_playback_speed,
    )

    fun showSettings() {
        val player = playerView.player
        val panel = sidePanel()
        val autoAdvance = autoAdvanceOption?.invoke()
        val inlineSpeed = panel == null && portraitTimer != null &&
            player?.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH) == true
        val entries = buildList<Pair<Int, () -> Unit>> {
            extraOption()?.let(::add)
            if (panel == null) portraitTimer?.let { add(R.string.sleep_timer_title to it) }
            pictureMode?.let { add(R.string.player_picture_mode to { showPictureMode(it()) }) }
            if (!inlineSpeed && panel == null && player?.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH) == true) {
                add(MediaR.string.exo_controls_playback_speed to ::showSpeed)
            }
            if (player != null && player.isCommandAvailable(Player.COMMAND_GET_TRACKS) &&
                player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)
            ) {
                add(MediaR.string.exo_track_selection_title_audio to { showTracks(player, C.TRACK_TYPE_AUDIO) })
            }
        }
        val toggle = toggleOption()
        if (entries.isEmpty() && toggle == null && autoAdvance == null && !inlineSpeed) return
        showOptions(
            activity.getString(if (portraitTimer == null) MediaR.string.exo_controls_settings_description else R.string.player_menu),
            entries.map { activity.getString(it.first) },
            toggle = toggle,
            panel = panel,
            header = if (inlineSpeed || autoAdvance != null) {
                { parent -> createMenuOptions(parent, player.takeIf { inlineSpeed }, autoAdvance) }
            } else null,
        ) { entries[it].second() }
    }

    private fun createMenuOptions(parent: ViewGroup, player: Player?, autoAdvance: OptionsSheetToggle?): View {
        val inflater = LayoutInflater.from(parent.context)
        val binding = ViewPlayerMenuOptionsBinding.inflate(inflater, parent, false)
        binding.inlineSpeedRow.isVisible = player != null
        binding.autoAdvanceSwitch.isVisible = autoAdvance != null
        if (autoAdvance != null) binding.autoAdvanceSwitch.apply {
            setText(autoAdvance.label)
            isChecked = autoAdvance.checked
            setOnCheckedChangeListener { _, checked -> autoAdvance.onChanged(checked) }
        }
        if (player != null) {
            val selected = SPEEDS.indices.minBy { abs(SPEEDS[it] - player.playbackParameters.speed) }
            for ((index, speed) in SPEEDS.withIndex()) {
                val choice = inflater.inflate(R.layout.item_player_speed, binding.inlineSpeeds, false) as RadioButton
                choice.id = View.generateViewId()
                choice.text = activity.getString(R.string.player_speed_choice, speed.toString().removeSuffix(".0"))
                binding.inlineSpeeds.addView(choice)
                if (index == selected) binding.inlineSpeeds.check(choice.id)
            }
            binding.inlineSpeeds.setOnCheckedChangeListener { group, id ->
                val speed = SPEEDS[group.indexOfChild(group.findViewById(id))]
                if (playerView.player === player && player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
                    player.setPlaybackSpeed(speed)
                }
            }
            binding.inlineSpeedScroll.doOnLayout { scroll ->
                val choice = binding.inlineSpeeds.getChildAt(selected)
                binding.inlineSpeedScroll.scrollTo(choice.left - (scroll.width - choice.width) / 2, 0)
            }
        }
        return binding.root
    }

    fun showSpeed(speeds: List<Float>, labels: List<String>, title: Int) {
        val player = playerView.player ?: return
        val selected = speeds.indices.minBy { abs(speeds[it] - player.playbackParameters.speed) }
        showOptions(activity.getString(title), labels, selectedIndex = selected) { index ->
            if (playerView.player === player && player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
                player.setPlaybackSpeed(speeds[index])
            }
        }
    }

    private fun showPictureMode(selected: PlayerPictureMode) {
        val modes = PlayerPictureMode.entries
        showOptions(
            activity.getString(R.string.player_picture_mode),
            modes.map { activity.getString(it.label) },
            selectedIndex = selected.ordinal,
        ) { onPictureModeChanged(modes[it]) }
    }

    private fun showTracks(player: Player, type: Int) {
        if (!player.isCommandAvailable(Player.COMMAND_GET_TRACKS) ||
            !player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)
        ) return
        val subtitles = type == C.TRACK_TYPE_TEXT
        val nameProvider = DefaultTrackNameProvider(activity.resources)
        val choices = buildList {
            player.currentTracks.groups.filter { it.type == type }.forEach { group ->
                for (index in 0 until group.length) {
                    val format = group.getTrackFormat(index)
                    if (group.isTrackSupported(index) && format.selectionFlags and C.SELECTION_FLAG_FORCED == 0) {
                        add(TrackChoice(group, index, nameProvider.getTrackName(format)))
                    }
                }
            }
        }
        val parameters = player.trackSelectionParameters
        val selection = choices.indexOfFirst {
            it.group.isTrackSelected(it.index) && (subtitles || parameters.overrides.containsKey(it.group.mediaTrackGroup))
        } + 1
        val title = if (subtitles) R.string.player_subtitle_tracks else MediaR.string.exo_track_selection_title_audio
        val default = if (subtitles || choices.isEmpty()) MediaR.string.exo_track_selection_none else MediaR.string.exo_track_selection_auto
        showOptions(
            activity.getString(title),
            listOf(activity.getString(default)) + choices.map(TrackChoice::label),
            selectedIndex = selection,
        ) { index ->
            if (playerView.player !== player ||
                !player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)
            ) return@showOptions
            val builder = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
            val choice = choices.getOrNull(index - 1)
            if (choice != null) {
                builder.setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index))
                    .setTrackTypeDisabled(type, false)
            } else if (subtitles) {
                // Keep forced subtitles available when the user turns regular subtitles off.
                builder.setIgnoredTextSelectionFlags(C.SELECTION_FLAG_FORCED.inv())
            } else {
                builder.setTrackTypeDisabled(type, false)
            }
            player.trackSelectionParameters = builder.build()
        }
    }

    private fun showOptions(
        title: CharSequence,
        labels: List<CharSequence>,
        selectedIndex: Int? = null,
        toggle: OptionsSheetToggle? = null,
        panel: PlayerSidePanel? = sidePanel(),
        header: ((ViewGroup) -> View)? = null,
        onSelected: (Int) -> Unit,
    ) {
        val sheet = panel ?: AppBottomSheetDialog(activity)
        sheet.setOptionsContent(
            title,
            labels,
            selectedIndex,
            toggle = toggle,
            onChoose = panel?.let { it::dismissAfter },
            header = header,
            compact = portraitTimer != null || panel != null,
            onSelected = onSelected,
        )

        dialog?.dismiss()
        dialog = sheet
        val clear = { if (dialog === sheet) dialog = null }
        if (sheet is PlayerSidePanel) sheet.addOnClosed(clear) else sheet.setOnDismissListener { clear() }
        present(sheet)
    }

    private data class TrackChoice(val group: Tracks.Group, val index: Int, val label: String)

    private companion object {
        val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}
