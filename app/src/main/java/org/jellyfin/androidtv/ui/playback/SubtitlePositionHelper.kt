package org.jellyfin.androidtv.ui.playback

import android.graphics.Bitmap
import android.graphics.Color
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import java.util.WeakHashMap

/**
 * 全格式字幕垂直位置调节辅助工具。
 *
 * ExoPlayer 原生 `SubtitleView.setBottomPaddingFraction()` 仅对未自带纵坐标的纯文本字幕（如 SRT）生效；
 * 本工具补齐以下字幕类型的底部位置调节能力：
 * 1. PGS / VobSub / DVBSUB 等位图图形字幕（含多行双语、含透明边距的全帧位图，自动保留顶部注释不动）；
 * 2. 自带定位坐标的 WebVTT / TTML / 文本字幕（`LINE_TYPE_FRACTION` 下半屏与 `LINE_TYPE_NUMBER` 负行号）；
 * 3. 开启 libass 直接播放的 ASS / SSA 字幕视图垂直平移计算。
 */
@OptIn(UnstableApi::class)
object SubtitlePositionHelper {
	private const val MAX_OFFSET_FRACTION = 0.80f
	private const val MIN_TARGET_BOTTOM = 0.20f
	private const val LOWER_HALF_THRESHOLD = 0.50f
	private const val FULL_FRAME_HEIGHT_THRESHOLD = 0.50f
	private const val MIN_TEXT_TOP_FRACTION = 0.05f
	private const val LINE_NUMBER_STEP_FRACTION = 0.06f
	private const val DEFAULT_ASPECT_RATIO = 16f / 9f
	private const val ALPHA_VISIBLE_THRESHOLD = 16
	private const val LARGE_BITMAP_DIMENSION = 400
	private const val LARGE_BITMAP_SAMPLE_STEP = 2

	data class VisibleVerticalBounds(
		val topRatio: Float,
		val bottomRatio: Float,
	)

	private val bitmapBoundsCache = WeakHashMap<Bitmap, VisibleVerticalBounds>()

	private data class BitmapCueMetrics(
		val index: Int,
		val cue: Cue,
		val visibleTop: Float,
		val visibleBottom: Float,
	)

	@JvmStatic
	@JvmOverloads
	fun adjustCuesForBottomOffset(
		cues: List<Cue>,
		bottomOffsetFraction: Float,
		viewAspectRatio: Float = DEFAULT_ASPECT_RATIO,
		bitmapBoundsProvider: (Bitmap) -> VisibleVerticalBounds = ::measureVisibleVerticalBounds,
	): List<Cue> {
		if (cues.isEmpty()) return cues

		val clampedOffset = bottomOffsetFraction.coerceIn(0f, MAX_OFFSET_FRACTION)
		val targetBottom = (1f - clampedOffset).coerceIn(MIN_TARGET_BOTTOM, 1f)
		val safeAspectRatio = if (viewAspectRatio > 0f) viewAspectRatio else DEFAULT_ASPECT_RATIO

		val result = cues.toMutableList()
		adjustBitmapCues(cues, result, targetBottom, safeAspectRatio, bitmapBoundsProvider)
		adjustPositionedFractionTextCues(cues, result, targetBottom)
		adjustNegativeNumberTextCues(cues, result, targetBottom)
		return result
	}

	/**
	 * 计算 libass (`AssSubtitleView`) 相对视频内容框底部的垂直平移量（像素）。
	 * 正值向下移入宽银幕底部黑边，负值向上抬高字幕。
	 */
	@JvmStatic
	fun computeAssTranslationY(
		containerHeight: Int,
		contentFrameBottom: Int,
		bottomOffsetFraction: Float,
	): Float {
		if (containerHeight <= 0 || contentFrameBottom <= 0) return 0f
		val clampedOffset = bottomOffsetFraction.coerceIn(0f, MAX_OFFSET_FRACTION)
		val targetBottom = containerHeight * (1f - clampedOffset)
		return targetBottom - contentFrameBottom
	}

	private fun adjustBitmapCues(
		source: List<Cue>,
		result: MutableList<Cue>,
		targetBottom: Float,
		viewAspectRatio: Float,
		bitmapBoundsProvider: (Bitmap) -> VisibleVerticalBounds,
	) {
		val bottomBitmaps = mutableListOf<BitmapCueMetrics>()

		for (i in source.indices) {
			val cue = source[i]
			val bitmap = cue.bitmap ?: continue
			if (cue.line == Cue.DIMEN_UNSET) continue

			val heightFraction = resolveBitmapHeightFraction(cue, bitmap, viewAspectRatio) ?: continue
			val (rectTop, _) = resolveBitmapRectVertical(cue.line, cue.lineAnchor, heightFraction)
			val visibleBounds = bitmapBoundsProvider(bitmap)
			val visibleTop = rectTop + heightFraction * visibleBounds.topRatio
			val visibleBottom = rectTop + heightFraction * visibleBounds.bottomRatio
			val visibleHeight = visibleBottom - visibleTop

			// 跳过全屏覆层图像及上半屏注释字幕，仅重定位下半屏常规对白字幕
			if (visibleHeight <= 0f || visibleHeight >= FULL_FRAME_HEIGHT_THRESHOLD) continue
			val visibleCenter = (visibleTop + visibleBottom) / 2f
			if (visibleCenter < LOWER_HALF_THRESHOLD) continue

			bottomBitmaps.add(BitmapCueMetrics(i, cue, visibleTop, visibleBottom))
		}

		if (bottomBitmaps.isEmpty()) return

		val minVisibleTop = bottomBitmaps.minOf { it.visibleTop }
		val maxVisibleBottom = bottomBitmaps.maxOf { it.visibleBottom }
		// 统一对同帧所有下半屏图形字幕施加相同位移，保持双语/多行原始间距且不超出屏幕可见边界
		val rawDelta = targetBottom - maxVisibleBottom
		val clampedDelta = rawDelta.coerceIn(-minVisibleTop, 1f - maxVisibleBottom)

		for (metrics in bottomBitmaps) {
			val cue = metrics.cue
			val lineType = if (cue.lineType == Cue.TYPE_UNSET) Cue.LINE_TYPE_FRACTION else cue.lineType
			val newLine = cue.line + clampedDelta
			result[metrics.index] = cue.buildUpon()
				.setLine(newLine, lineType)
				.build()
		}
	}

	private fun adjustPositionedFractionTextCues(
		source: List<Cue>,
		result: MutableList<Cue>,
		targetBottom: Float,
	) {
		val bottomFractionIndices = mutableListOf<Int>()
		for (i in source.indices) {
			val cue = source[i]
			if (cue.bitmap != null) continue
			if (cue.line == Cue.DIMEN_UNSET || cue.lineType != Cue.LINE_TYPE_FRACTION) continue
			if (cue.line >= LOWER_HALF_THRESHOLD) bottomFractionIndices.add(i)
		}

		if (bottomFractionIndices.isEmpty()) return

		if (bottomFractionIndices.size == 1) {
			val idx = bottomFractionIndices[0]
			result[idx] = clearCueLine(source[idx])
			return
		}

		val maxLine = bottomFractionIndices.maxOf { source[it].line }
		val minLine = bottomFractionIndices.minOf { source[it].line }
		val rawDelta = targetBottom - maxLine
		val clampedDelta = rawDelta.coerceIn(MIN_TEXT_TOP_FRACTION - minLine, 1f - maxLine)

		for (idx in bottomFractionIndices) {
			val cue = source[idx]
			val newLine = (cue.line + clampedDelta).coerceIn(MIN_TEXT_TOP_FRACTION, 1f)
			result[idx] = cue.buildUpon()
				.setLine(newLine, Cue.LINE_TYPE_FRACTION)
				.setLineAnchor(Cue.ANCHOR_TYPE_END)
				.build()
		}
	}

	private fun adjustNegativeNumberTextCues(
		source: List<Cue>,
		result: MutableList<Cue>,
		targetBottom: Float,
	) {
		val bottomNumberIndices = mutableListOf<Int>()
		for (i in source.indices) {
			val cue = source[i]
			if (cue.bitmap != null) continue
			if (cue.line == Cue.DIMEN_UNSET || cue.lineType != Cue.LINE_TYPE_NUMBER) continue
			if (cue.line < 0f) bottomNumberIndices.add(i)
		}

		if (bottomNumberIndices.isEmpty()) return

		if (bottomNumberIndices.size == 1) {
			val idx = bottomNumberIndices[0]
			result[idx] = clearCueLine(source[idx])
			return
		}

		val maxNegLine = bottomNumberIndices.maxOf { source[it].line }
		for (idx in bottomNumberIndices) {
			val cue = source[idx]
			val relativeLinesAboveBottom = cue.line - maxNegLine
			val newLine = (targetBottom + relativeLinesAboveBottom * LINE_NUMBER_STEP_FRACTION)
				.coerceIn(MIN_TEXT_TOP_FRACTION, 1f)
			result[idx] = cue.buildUpon()
				.setLine(newLine, Cue.LINE_TYPE_FRACTION)
				.setLineAnchor(Cue.ANCHOR_TYPE_END)
				.build()
		}
	}

	private fun clearCueLine(cue: Cue): Cue = cue.buildUpon()
		.setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
		.setLineAnchor(Cue.TYPE_UNSET)
		.build()

	private fun resolveBitmapHeightFraction(
		cue: Cue,
		bitmap: Bitmap,
		viewAspectRatio: Float,
	): Float? {
		if (cue.bitmapHeight != Cue.DIMEN_UNSET && cue.bitmapHeight > 0f) {
			return cue.bitmapHeight
		}
		if (cue.size != Cue.DIMEN_UNSET && cue.size > 0f) {
			val width = bitmap.width
			val height = bitmap.height
			if (width > 0 && height > 0) {
				return cue.size * viewAspectRatio * (height.toFloat() / width.toFloat())
			}
		}
		return null
	}

	private fun resolveBitmapRectVertical(
		cueLine: Float,
		cueLineAnchor: Int,
		heightFraction: Float,
	): Pair<Float, Float> = when (cueLineAnchor) {
		Cue.ANCHOR_TYPE_END -> (cueLine - heightFraction) to cueLine
		Cue.ANCHOR_TYPE_MIDDLE -> (cueLine - heightFraction / 2f) to (cueLine + heightFraction / 2f)
		else -> cueLine to (cueLine + heightFraction)
	}

	private fun measureVisibleVerticalBounds(bitmap: Bitmap): VisibleVerticalBounds {
		synchronized(bitmapBoundsCache) {
			bitmapBoundsCache[bitmap]?.let { return it }
		}

		val computed = computeVisibleVerticalBounds(bitmap)
		synchronized(bitmapBoundsCache) {
			bitmapBoundsCache[bitmap] = computed
		}
		return computed
	}

	private fun computeVisibleVerticalBounds(bitmap: Bitmap): VisibleVerticalBounds {
		val fullBounds = VisibleVerticalBounds(0f, 1f)
		val width = bitmap.width
		val height = bitmap.height
		if (width <= 0 || height <= 0 || bitmap.isRecycled) return fullBounds

		return try {
			val rowStep = if (height >= LARGE_BITMAP_DIMENSION) LARGE_BITMAP_SAMPLE_STEP else 1
			val colStep = if (width >= LARGE_BITMAP_DIMENSION) LARGE_BITMAP_SAMPLE_STEP else 1
			val rowPixels = IntArray(width)

			val firstVisibleRow = findFirstVisibleRow(bitmap, width, height, rowStep, colStep, rowPixels)
				?: return fullBounds
			val lastVisibleRow = findLastVisibleRow(bitmap, width, height, firstVisibleRow, rowStep, colStep, rowPixels)
				?: return fullBounds

			VisibleVerticalBounds(
				topRatio = firstVisibleRow.toFloat() / height.toFloat(),
				bottomRatio = (lastVisibleRow + 1).toFloat() / height.toFloat(),
			)
		} catch (_: RuntimeException) {
			fullBounds
		}
	}

	private fun findFirstVisibleRow(
		bitmap: Bitmap,
		width: Int,
		height: Int,
		rowStep: Int,
		colStep: Int,
		rowPixels: IntArray,
	): Int? {
		var y = 0
		while (y < height) {
			bitmap.getPixels(rowPixels, 0, width, 0, y, width, 1)
			if (hasVisiblePixel(rowPixels, width, colStep)) return y
			y += rowStep
		}
		return null
	}

	private fun findLastVisibleRow(
		bitmap: Bitmap,
		width: Int,
		height: Int,
		minRow: Int,
		rowStep: Int,
		colStep: Int,
		rowPixels: IntArray,
	): Int? {
		var y = height - 1
		while (y >= minRow) {
			bitmap.getPixels(rowPixels, 0, width, 0, y, width, 1)
			if (hasVisiblePixel(rowPixels, width, colStep)) return y
			y -= rowStep
		}
		return minRow
	}

	private fun hasVisiblePixel(rowPixels: IntArray, width: Int, colStep: Int): Boolean {
		var x = 0
		while (x < width) {
			if (Color.alpha(rowPixels[x]) >= ALPHA_VISIBLE_THRESHOLD) return true
			x += colStep
		}
		return false
	}
}
