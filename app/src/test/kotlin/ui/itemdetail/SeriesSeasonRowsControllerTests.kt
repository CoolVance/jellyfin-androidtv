package org.jellyfin.androidtv.ui.itemdetail

import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

class SeriesSeasonRowsControllerTests : FunSpec({
	fun createSeason(
		name: String?,
		indexNumber: Int?,
		childCount: Int? = null,
	) = BaseItemDto(
		id = UUID.randomUUID(),
		type = BaseItemKind.SEASON,
		name = name,
		indexNumber = indexNumber,
		childCount = childCount,
	)

	fun createEpisode(
		playbackPositionTicks: Long = 0L,
	): BaseItemDto {
		val id = UUID.randomUUID()
		return BaseItemDto(
			id = id,
			type = BaseItemKind.EPISODE,
			userData = UserItemDataDto(
				playbackPositionTicks = playbackPositionTicks,
				playCount = 0,
				isFavorite = false,
				played = false,
				key = "",
				itemId = id,
			),
		)
	}

	test("sorts regular seasons ascending and places specials after regular seasons") {
		val specials = createSeason("特别篇", 0, 4)
		val s3 = createSeason("第 3 季", 3, 26)
		val s1 = createSeason("第 1 季", 1, 26)
		val s2 = createSeason("第 2 季", 2, 26)
		val unknown = createSeason("番外", null, 2)

		val sorted = SeriesSeasonRowsController.sortSeasonsForDisplay(listOf(specials, s3, unknown, s1, s2))

		sorted.map { it.name } shouldBe listOf("第 1 季", "第 2 季", "第 3 季", "特别篇", "番外")
	}

	test("formats season row header with and without episode count") {
		val s2 = createSeason("第 2 季", 2, 26)
		val emptyCount = createSeason("第 3 季", 3, null)
		val blankName = createSeason("", 1, 12)

		val formatter: (String, Int) -> String = { name, count -> "$name（$count 集）" }

		SeriesSeasonRowsController.formatSeasonRowHeader(s2, "剧季", formatter) shouldBe "第 2 季（26 集）"
		SeriesSeasonRowsController.formatSeasonRowHeader(emptyCount, "剧季", formatter) shouldBe "第 3 季"
		SeriesSeasonRowsController.formatSeasonRowHeader(blankName, "剧季", formatter) shouldBe "剧季（12 集）"
	}

	test("formats single and multi-episode number labels") {
		val single: (Int) -> String = { n -> "第 $n 集" }
		val range: (Int, Int) -> String = { s, e -> "第 $s-$e 集" }

		SeasonEpisodeCardPresenter.formatEpisodeNumberLabel(1, null, single, range) shouldBe "第 1 集"
		SeasonEpisodeCardPresenter.formatEpisodeNumberLabel(1, 2, single, range) shouldBe "第 1-2 集"
		SeasonEpisodeCardPresenter.formatEpisodeNumberLabel(3, 3, single, range) shouldBe "第 3 集"
		SeasonEpisodeCardPresenter.formatEpisodeNumberLabel(null, null, single, range) shouldBe ""
	}

	test("computes insert index right after Next Up row or after overview row when Next Up is absent") {
		val overview = Any()
		val nextUpRow = ListRow(HeaderItem(0L, "接下来"), ArrayObjectAdapter())
		val castRow = ListRow(HeaderItem(3L, "演职员"), ArrayObjectAdapter())

		SeriesSeasonRowsController.computeSeasonInsertIndex(listOf(overview, nextUpRow, castRow), nextUpRow) shouldBe 2
		SeriesSeasonRowsController.computeSeasonInsertIndex(listOf(overview, castRow), nextUpRow) shouldBe 1
		SeriesSeasonRowsController.computeSeasonInsertIndex(emptyList(), null) shouldBe 0
	}

	test("computes episode resume start position with preroll clamping") {
		// 120 秒 = 1_200_000_000 ticks，减去 3000ms 回退 = 117000ms
		SeriesSeasonRowsController.computeEpisodeStartPositionMs(
			episode = createEpisode(playbackPositionTicks = 1_200_000_000L),
			resumePrerollMs = 3_000,
		) shouldBe 117_000

		// 回退时长大于已播进度时归零
		SeriesSeasonRowsController.computeEpisodeStartPositionMs(
			episode = createEpisode(playbackPositionTicks = 10_000_000L),
			resumePrerollMs = 5_000,
		) shouldBe 0

		// 未播放返回 0
		SeriesSeasonRowsController.computeEpisodeStartPositionMs(
			episode = createEpisode(playbackPositionTicks = 0L),
			resumePrerollMs = 3_000,
		) shouldBe 0
	}
})
