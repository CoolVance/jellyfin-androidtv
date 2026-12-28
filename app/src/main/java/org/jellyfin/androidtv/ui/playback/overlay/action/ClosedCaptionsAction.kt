package org.jellyfin.androidtv.ui.playback.overlay.action

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.ui.playback.setSubtitleIndex
import org.jellyfin.androidtv.util.displayTitleWithFlag
import org.jellyfin.sdk.model.api.MediaStreamType
import org.koin.java.KoinJavaComponent
import timber.log.Timber
import kotlin.math.roundToInt

class ClosedCaptionsAction(
	context: Context,
	customPlaybackTransportControlGlue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, customPlaybackTransportControlGlue) {
	private var popup: PopupMenu? = null
	private var positionDialog: AlertDialog? = null

	init {
		initializeWithIcon(R.drawable.ic_select_subtitle)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		if (playbackController.currentStreamInfo == null) {
			Timber.w("StreamInfo null trying to obtain subtitles")
			Toast.makeText(context, "Unable to obtain subtitle info", Toast.LENGTH_LONG).show()
			return
		}

		val userPreferences = KoinJavaComponent.get<UserPreferences>(UserPreferences::class.java)
		val currentPercent = (userPreferences[UserPreferences.subtitlesOffsetPosition] * PERCENT_SCALE).roundToInt()

		videoPlayerAdapter.leanbackOverlayFragment.setFading(false)
		removePopup()
		popup = PopupMenu(context, view, Gravity.END).apply {
			populateSubtitleMenu(this, playbackController, context, currentPercent)
			setOnDismissListener {
				if (positionDialog == null) videoPlayerAdapter.leanbackOverlayFragment.setFading(true)
				popup = null
			}
			setOnMenuItemClickListener { item ->
				if (item.itemId == MENU_ID_SUBTITLE_POSITION) {
					showPositionDialog(context, playbackController, videoPlayerAdapter, userPreferences)
				} else {
					playbackController.setSubtitleIndex(item.itemId)
				}
				true
			}
		}
		popup?.show()
	}

	private fun populateSubtitleMenu(
		menuPopup: PopupMenu,
		playbackController: PlaybackController,
		context: Context,
		currentPercent: Int,
	) = with(menuPopup.menu) {
		var order = 0
		add(0, -1, order++, context.getString(R.string.lbl_none)).apply {
			isChecked = playbackController.subtitleStreamIndex == -1
		}

		for (sub in playbackController.currentMediaSource.mediaStreams.orEmpty()) {
			if (sub.type != MediaStreamType.SUBTITLE) continue

			add(0, sub.index, order++, sub.displayTitleWithFlag()).apply {
				isChecked = sub.index == playbackController.subtitleStreamIndex
			}
		}

		setGroupCheckable(0, true, false)

		// 在字幕菜单底部提供实时调节相对底部位置的入口
		add(1, MENU_ID_SUBTITLE_POSITION, order, context.getString(R.string.lbl_subtitle_position_menu, currentPercent))
	}

	private fun showPositionDialog(
		context: Context,
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		userPreferences: UserPreferences,
	) {
		positionDialog?.dismiss()

		val initialPercent = (userPreferences[UserPreferences.subtitlesOffsetPosition] * PERCENT_SCALE)
			.roundToInt()
			.coerceIn(0, MAX_OFFSET_PERCENT)

		val valueText = TextView(context).apply {
			text = context.getString(R.string.lbl_subtitle_position_menu, initialPercent)
			textSize = VALUE_TEXT_SIZE_SP
		}
		val hintText = TextView(context).apply {
			text = if (playbackController.isBurningSubtitles) {
				context.getString(R.string.lbl_subtitle_position_burnin_hint)
			} else {
				context.getString(R.string.lbl_subtitle_position_hint)
			}
			textSize = HINT_TEXT_SIZE_SP
		}
		val seekBar = SeekBar(context).apply {
			max = MAX_OFFSET_PERCENT
			progress = initialPercent
			keyProgressIncrement = 1
		}

		fun applyPercent(percent: Int) {
			val clamped = percent.coerceIn(0, MAX_OFFSET_PERCENT)
			if (seekBar.progress != clamped) seekBar.progress = clamped
			val fraction = clamped / PERCENT_SCALE
			userPreferences[UserPreferences.subtitlesOffsetPosition] = fraction
			playbackController.setSubtitleOffsetPosition(fraction)
			valueText.text = context.getString(R.string.lbl_subtitle_position_menu, clamped)
		}

		seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
			override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
				if (fromUser) applyPercent(progress)
			}

			override fun onStartTrackingTouch(bar: SeekBar?) = Unit
			override fun onStopTrackingTouch(bar: SeekBar?) = Unit
		})

		val container = LinearLayout(context).apply {
			orientation = LinearLayout.VERTICAL
			val pad = (DIALOG_PADDING_DP * context.resources.displayMetrics.density).roundToInt()
			setPadding(pad, pad / 2, pad, pad / 2)
			addView(valueText)
			addView(seekBar)
			addView(hintText)
		}

		val dialog = AlertDialog.Builder(context)
			.setView(container)
			.setPositiveButton(android.R.string.ok, null)
			.create()

		dialog.setOnKeyListener { _, keyCode, event ->
			if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
			when (keyCode) {
				KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT -> {
					applyPercent(seekBar.progress + 1)
					true
				}

				KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT -> {
					applyPercent(seekBar.progress - 1)
					true
				}

				else -> false
			}
		}

		dialog.setOnDismissListener {
			positionDialog = null
			videoPlayerAdapter.leanbackOverlayFragment.setFading(true)
		}

		positionDialog = dialog
		dialog.show()

		// 将微调弹窗置于画面顶部并取消背景变暗，方便边看底部实时字幕边调高度
		dialog.window?.apply {
			setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
			clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
		}
		seekBar.requestFocus()
	}

	fun removePopup() {
		popup?.dismiss()
		positionDialog?.dismiss()
	}

	companion object {
		private const val MENU_ID_SUBTITLE_POSITION = -1001
		private const val MAX_OFFSET_PERCENT = 80
		private const val PERCENT_SCALE = 100f
		private const val VALUE_TEXT_SIZE_SP = 18f
		private const val HINT_TEXT_SIZE_SP = 13f
		private const val DIALOG_PADDING_DP = 20
	}
}
