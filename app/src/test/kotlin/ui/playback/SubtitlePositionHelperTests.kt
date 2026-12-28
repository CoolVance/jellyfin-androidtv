package org.jellyfin.androidtv.ui.playback

import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk

@OptIn(UnstableApi::class)
class SubtitlePositionHelperTests : FunSpec({
	fun mockBitmap(width: Int = 800, height: Int = 80): Bitmap = mockk(relaxed = true) {
		every { getWidth() } returns width
		every { getHeight() } returns height
		every { isRecycled } returns false
	}

	val fullBounds: (Bitmap) -> SubtitlePositionHelper.VisibleVerticalBounds = {
		SubtitlePositionHelper.VisibleVerticalBounds(0f, 1f)
	}

	test("leaves unpositioned SRT text cues untouched") {
		val srtCue = Cue.Builder()
			.setText("复仇者无法打败奥创")
			.build()

		val adjusted = SubtitlePositionHelper.adjustCuesForBottomOffset(listOf(srtCue), 0.02f)

		adjusted.size shouldBe 1
		adjusted[0].line shouldBe Cue.DIMEN_UNSET
		adjusted[0].text shouldBe "复仇者无法打败奥创"
	}

	test("moves single PGS bitmap cue into bottom black bar and up on higher offset") {
		val bitmap = mockBitmap()
		val pgsCue = Cue.Builder()
			.setBitmap(bitmap)
			.setPosition(0.1f)
			.setSize(0.8f)
			.setLine(0.80f, Cue.LINE_TYPE_FRACTION)
			.setLineAnchor(Cue.ANCHOR_TYPE_START)
			.setBitmapHeight(0.06f)
			.build()

		// offset = 2% -> targetBottom = 0.98 -> top = 0.92
		val lowAdjusted = SubtitlePositionHelper.adjustCuesForBottomOffset(
			cues = listOf(pgsCue),
			bottomOffsetFraction = 0.02f,
			bitmapBoundsProvider = fullBounds,
		)
		lowAdjusted[0].line shouldBe (0.92f plusOrMinus 0.0001f)

		// offset = 30% -> targetBottom = 0.70 -> top = 0.64
		val highAdjusted = SubtitlePositionHelper.adjustCuesForBottomOffset(
			cues = listOf(pgsCue),
			bottomOffsetFraction = 0.30f,
			bitmapBoundsProvider = fullBounds,
		)
		highAdjusted[0].line shouldBe (0.64f plusOrMinus 0.0001f)
	}

	test("preserves spacing of dual-line PGS bitmap cues and leaves top sign bitmap untouched") {
		val topSign = Cue.Builder()
			.setBitmap(mockBitmap())
			.setPosition(0.2f)
			.setSize(0.6f)
			.setLine(0.05f, Cue.LINE_TYPE_FRACTION)
			.setLineAnchor(Cue.ANCHOR_TYPE_START)
			.setBitmapHeight(0.05f)
			.build()
		val line1 = Cue.Builder()
			.setBitmap(mockBitmap())
			.setPosition(0.1f)
			.setSize(0.8f)
			.setLine(0.78f, Cue.LINE_TYPE_FRACTION)
			.setLineAnchor(Cue.ANCHOR_TYPE_START)
			.setBitmapHeight(0.05f)
			.build()
		val line2 = Cue.Builder()
			.setBitmap(mockBitmap())
			.setPosition(0.1f)
			.setSize(0.8f)
			.setLine(0.84f, Cue.LINE_TYPE_FRACTION)
			.setLineAnchor(Cue.ANCHOR_TYPE_START)
			.setBitmapHeight(0.05f)
			.build()

		val adjusted = SubtitlePositionHelper.adjustCuesForBottomOffset(
			cues = listOf(topSign, line1, line2),
			bottomOffsetFraction = 0.02f,
			bitmapBoundsProvider = fullBounds,
		)

		// 顶部注释保持原位
		adjusted[0].line shouldBe (0.05f plusOrMinus 0.0001f)
		// 下半屏双语位图整体平移 delta = 0.98 - 0.89 = +0.09
		adjusted[1].line shouldBe (0.87f plusOrMinus 0.0001f)
		adjusted[2].line shouldBe (0.93f plusOrMinus 0.0001f)
	}

	test("moves full-frame transparent bitmap subtitle using visible vertical bounds") {
		val fullFrameBitmap = mockBitmap(1920, 1080)
		val vobSubCue = Cue.Builder()
			.setBitmap(fullFrameBitmap)
			.setPosition(0f)
			.setSize(1f)
			.setLine(0f, Cue.LINE_TYPE_FRACTION)
			.setLineAnchor(Cue.ANCHOR_TYPE_START)
			.setBitmapHeight(1f)
			.build()

		val adjusted = SubtitlePositionHelper.adjustCuesForBottomOffset(
			cues = listOf(vobSubCue),
			bottomOffsetFraction = 0.02f,
			bitmapBoundsProvider = { SubtitlePositionHelper.VisibleVerticalBounds(0.80f, 0.88f) },
		)

		// 可见底边 0.88 -> 目标底边 0.98，整帧平移 +0.10
		adjusted[0].line shouldBe (0.10f plusOrMinus 0.0001f)
	}

	test("resolves bitmap height via size and aspect ratio when bitmapHeight is unset") {
		val bitmap = mockBitmap(width = 960, height = 108)
		val cue = Cue.Builder()
			.setBitmap(bitmap)
			.setPosition(0.25f)
			.setSize(0.5f)
			.setLine(0.80f, Cue.LINE_TYPE_FRACTION)
			.setLineAnchor(Cue.ANCHOR_TYPE_START)
			.build()

		// heightFraction = 0.5 * (16/9) * (108/960) = 0.10 -> bottom = 0.90 -> delta = +0.08
		val adjusted = SubtitlePositionHelper.adjustCuesForBottomOffset(
			cues = listOf(cue),
			bottomOffsetFraction = 0.02f,
			viewAspectRatio = 16f / 9f,
			bitmapBoundsProvider = fullBounds,
		)

		adjusted[0].line shouldBe (0.88f plusOrMinus 0.001f)
	}

	test("normalizes single positioned lower-half WebVTT fraction and negative-line cues") {
		val vttFraction = Cue.Builder()
			.setText("WebVTT 85%")
			.setLine(0.85f, Cue.LINE_TYPE_FRACTION)
			.setLineAnchor(Cue.ANCHOR_TYPE_END)
			.build()
		val vttNegativeLine = Cue.Builder()
			.setText("WebVTT -1")
			.setLine(-1f, Cue.LINE_TYPE_NUMBER)
			.build()
		val vttTopLine = Cue.Builder()
			.setText("Top caption")
			.setLine(0.08f, Cue.LINE_TYPE_FRACTION)
			.build()

		val adjustedFraction = SubtitlePositionHelper.adjustCuesForBottomOffset(listOf(vttTopLine, vttFraction), 0.02f)
		adjustedFraction[0].line shouldBe (0.08f plusOrMinus 0.0001f)
		adjustedFraction[1].line shouldBe Cue.DIMEN_UNSET

		val adjustedNumber = SubtitlePositionHelper.adjustCuesForBottomOffset(listOf(vttNegativeLine), 0.02f)
		adjustedNumber[0].line shouldBe Cue.DIMEN_UNSET
	}

	test("preserves relative spacing for multiple simultaneous lower-half text cues") {
		val upper = Cue.Builder()
			.setText("Chinese line")
			.setLine(0.82f, Cue.LINE_TYPE_FRACTION)
			.build()
		val lower = Cue.Builder()
			.setText("English line")
			.setLine(0.90f, Cue.LINE_TYPE_FRACTION)
			.build()

		val adjusted = SubtitlePositionHelper.adjustCuesForBottomOffset(listOf(upper, lower), 0.02f)
		adjusted[0].line shouldBe (0.90f plusOrMinus 0.0001f)
		adjusted[1].line shouldBe (0.98f plusOrMinus 0.0001f)
		adjusted[1].lineAnchor shouldBe Cue.ANCHOR_TYPE_END
	}

	test("computes AssSubtitleView vertical translation for letterboxed and fullscreen videos") {
		// 2.39:1 宽银幕视频在 1080p 屏幕上，视频区域底部在 940px
		SubtitlePositionHelper.computeAssTranslationY(
			containerHeight = 1080,
			contentFrameBottom = 940,
			bottomOffsetFraction = 0.02f,
		) shouldBe (118.4f plusOrMinus 0.1f)

		SubtitlePositionHelper.computeAssTranslationY(
			containerHeight = 1080,
			contentFrameBottom = 940,
			bottomOffsetFraction = 0.30f,
		) shouldBe (-184f plusOrMinus 0.1f)

		// 16:9 全屏视频在 1080p 屏幕上，视频区域底部在 1080px
		SubtitlePositionHelper.computeAssTranslationY(
			containerHeight = 1080,
			contentFrameBottom = 1080,
			bottomOffsetFraction = 0.0f,
		) shouldBe (0f plusOrMinus 0.1f)

		SubtitlePositionHelper.computeAssTranslationY(
			containerHeight = 1080,
			contentFrameBottom = 1080,
			bottomOffsetFraction = 0.25f,
		) shouldBe (-270f plusOrMinus 0.1f)
	}
})
