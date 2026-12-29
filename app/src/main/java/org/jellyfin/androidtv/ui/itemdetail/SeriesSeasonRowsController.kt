package org.jellyfin.androidtv.ui.itemdetail

import android.view.Gravity
import android.view.View
import android.widget.PopupMenu
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Row
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.koin.java.KoinJavaComponent
import timber.log.Timber
import java.time.Instant
import java.util.UUID

/**
 * 管理连续剧详情页中「按季展开为多行选集」的数据加载、懒加载、横向分页、快捷菜单及播后刷新。
 */
class SeriesSeasonRowsController(
	private val fragment: FullDetailsFragment,
) {
	private data class SeasonRowEntry(
		val row: ListRow,
		val adapter: ItemRowAdapter,
		var retrieved: Boolean = false,
	)

	private val api: ApiClient by lazy { KoinJavaComponent.get(ApiClient::class.java) }
	private val navigationRepository: NavigationRepository by lazy {
		KoinJavaComponent.get(NavigationRepository::class.java)
	}
	private val itemMutationRepository: ItemMutationRepository by lazy {
		KoinJavaComponent.get(ItemMutationRepository::class.java)
	}
	private val dataRefreshService: DataRefreshService by lazy {
		KoinJavaComponent.get(DataRefreshService::class.java)
	}

	private val seasonEntries = mutableListOf<SeasonRowEntry>()
	private var loadJob: Job? = null
	private var nextUpAdapter: ItemRowAdapter? = null

	fun loadSeasons(
		seriesId: UUID,
		rowsAdapter: MutableObjectAdapter<Row>,
		nextUpRow: ListRow?,
		nextUpRowAdapter: ItemRowAdapter?,
	) {
		loadJob?.cancel()
		seasonEntries.clear()
		nextUpAdapter = nextUpRowAdapter

		loadJob = fragment.lifecycleScope.launch {
			val seasons = try {
				withContext(Dispatchers.IO) {
					api.tvShowsApi.getSeasons(
						seriesId = seriesId,
						fields = ItemRepository.itemFields,
					).content.items
				}
			} catch (error: ApiClientException) {
				Timber.w(error, "Failed to load seasons for series %s", seriesId)
				return@launch
			}

			if (!fragment.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || seasons.isEmpty()) {
				return@launch
			}

			val context = fragment.context ?: return@launch
			val sortedSeasons = sortSeasonsForDisplay(seasons)
			var insertIndex = computeSeasonInsertIndex(rowsAdapter.toList(), nextUpRow)

			sortedSeasons.forEachIndexed { seasonIdx, season ->
				val entry = createSeasonRowEntry(context, season, seasonIdx, rowsAdapter)
				rowsAdapter.add(insertIndex, entry.row)
				insertIndex++
				seasonEntries.add(entry)

				if (seasonIdx < INITIAL_EAGER_SEASONS) {
					entry.retrieved = true
					entry.adapter.Retrieve()
				}
			}

			// 后台按小批次温和预加载剩余季的首批剧集，确保上下长按快速翻页时不会撞到空行
			prefetchRemainingSeasons()
		}
	}

	private suspend fun prefetchRemainingSeasons() {
		var loadedInBatch = 0
		for (index in INITIAL_EAGER_SEASONS until seasonEntries.size) {
			if (!fragment.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
			val entry = seasonEntries[index]
			if (entry.retrieved) continue

			if (loadedInBatch == 0) {
				delay(BACKGROUND_PREFETCH_DELAY_MS)
				if (!fragment.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
			}

			if (!entry.retrieved) {
				entry.retrieved = true
				entry.adapter.Retrieve()
				loadedInBatch++
				if (loadedInBatch >= BACKGROUND_PREFETCH_BATCH_SIZE) {
					loadedInBatch = 0
				}
			}
		}
	}

	private fun createSeasonRowEntry(
		context: android.content.Context,
		season: BaseItemDto,
		seasonIdx: Int,
		rowsAdapter: MutableObjectAdapter<Row>,
	): SeasonRowEntry {
		val headerText = formatSeasonRowHeader(
			season = season,
			fallbackName = context.getString(R.string.lbl_seasons),
			formatWithCount = { name, count ->
				context.getString(R.string.lbl_season_header_with_count, name, count)
			},
		)
		val episodesRequest = GetItemsRequest(
			fields = ItemRepository.itemFields,
			parentId = season.id,
			includeItemTypes = setOf(BaseItemKind.EPISODE),
			sortBy = setOf(
				ItemSortBy.PARENT_INDEX_NUMBER,
				ItemSortBy.INDEX_NUMBER,
				ItemSortBy.SORT_NAME,
			),
			sortOrder = setOf(SortOrder.ASCENDING),
		)
		val episodeAdapter = ItemRowAdapter(
			context,
			episodesRequest,
			EPISODE_CHUNK_SIZE,
			false,
			true,
			SeasonEpisodeCardPresenter(),
			rowsAdapter,
		)
		val header = HeaderItem((SEASON_HEADER_ID_BASE + seasonIdx).toLong(), headerText)
		val listRow = ListRow(header, episodeAdapter)
		episodeAdapter.setRow(listRow)
		return SeasonRowEntry(row = listRow, adapter = episodeAdapter)
	}

	fun isSeasonRow(row: Row?): Boolean = row != null && seasonEntries.any { it.row == row }

	fun onItemSelected(row: Row?, item: BaseRowItem?) {
		if (row == null) return
		val entryIndex = seasonEntries.indexOfFirst { it.row == row }
		if (entryIndex < 0) return

		val currentEntry = seasonEntries[entryIndex]
		if (item != null) {
			val itemIndex = currentEntry.adapter.indexOf(item)
			if (itemIndex >= 0) {
				currentEntry.adapter.loadMoreItemsIfNeeded(itemIndex)
			}
		}

		// 焦点移动到多季剧集时，优先确保前后相邻季均已触发加载
		val start = (entryIndex - LAZY_PREFETCH_RADIUS).coerceAtLeast(0)
		val end = (entryIndex + LAZY_PREFETCH_RADIUS).coerceAtMost(seasonEntries.lastIndex)
		for (i in start..end) {
			val target = seasonEntries[i]
			if (!target.retrieved) {
				target.retrieved = true
				target.adapter.Retrieve()
			}
		}
	}

	fun refreshLoadedRows() {
		nextUpAdapter?.Retrieve()
		for (entry in seasonEntries) {
			if (entry.retrieved) {
				entry.adapter.Retrieve()
			}
		}
	}

	fun showEpisodeContextMenu(
		anchor: View?,
		episode: BaseItemDto,
		row: Row?,
	): Boolean {
		val context = fragment.context ?: return false
		val anchorView = anchor ?: fragment.activity?.currentFocus ?: fragment.view ?: return false
		val rowAdapter = seasonEntries.firstOrNull { it.row == row }?.adapter

		val resumePosMs = computeEpisodeStartPositionMs(episode, fragment.resumePreroll)
		val isPlayed = episode.userData?.played == true
		val isFavorite = episode.userData?.isFavorite == true

		val menu = PopupMenu(context, anchorView, Gravity.END)
		var order = 0
		if (resumePosMs > 0) {
			menu.menu.add(
				0,
				MENU_RESUME,
				order++,
				context.getString(R.string.lbl_resume_from, TimeUtils.formatMillis(resumePosMs.toLong())),
			)
			menu.menu.add(0, MENU_PLAY_FROM_START, order++, context.getString(R.string.lbl_from_beginning))
		} else {
			menu.menu.add(0, MENU_PLAY_FROM_START, order++, context.getString(R.string.lbl_play))
		}

		menu.menu.add(0, MENU_VIEW_DETAILS, order++, context.getString(R.string.lbl_view_episode_details))
		menu.menu.add(
			0,
			MENU_TOGGLE_PLAYED,
			order++,
			context.getString(if (isPlayed) R.string.lbl_mark_unplayed else R.string.lbl_mark_played),
		)
		menu.menu.add(
			0,
			MENU_TOGGLE_FAVORITE,
			order,
			context.getString(if (isFavorite) R.string.lbl_remove_favorite else R.string.lbl_add_favorite),
		)

		menu.setOnMenuItemClickListener { menuItem ->
			handleEpisodeMenuClick(menuItem.itemId, episode, resumePosMs, rowAdapter)
		}
		menu.show()
		return true
	}

	private fun handleEpisodeMenuClick(
		menuItemId: Int,
		episode: BaseItemDto,
		resumePosMs: Int,
		rowAdapter: ItemRowAdapter?,
	): Boolean = when (menuItemId) {
		MENU_RESUME -> {
			fragment.play(episode, resumePosMs, false)
			true
		}

		MENU_PLAY_FROM_START -> {
			fragment.play(episode, 0, false)
			true
		}

		MENU_VIEW_DETAILS -> {
			navigationRepository.navigate(Destinations.itemDetails(episode.id))
			true
		}

		MENU_TOGGLE_PLAYED -> {
			mutateEpisodePlayed(episode.id, episode.userData?.played != true, rowAdapter)
			true
		}

		MENU_TOGGLE_FAVORITE -> {
			mutateEpisodeFavorite(episode.id, episode.userData?.isFavorite != true, rowAdapter)
			true
		}

		else -> false
	}

	private fun mutateEpisodePlayed(episodeId: UUID, played: Boolean, rowAdapter: ItemRowAdapter?) {
		fragment.lifecycleScope.launch {
			runCatching {
				itemMutationRepository.setPlayed(episodeId, played)
			}.onSuccess {
				val now = Instant.now()
				dataRefreshService.lastPlayback = now
				dataRefreshService.lastTvPlayback = now
				nextUpAdapter?.Retrieve()
				rowAdapter?.Retrieve()
			}.onFailure { error ->
				Timber.w(error, "Failed to update played state for episode %s", episodeId)
			}
		}
	}

	private fun mutateEpisodeFavorite(episodeId: UUID, favorite: Boolean, rowAdapter: ItemRowAdapter?) {
		fragment.lifecycleScope.launch {
			runCatching {
				itemMutationRepository.setFavorite(episodeId, favorite)
			}.onSuccess {
				dataRefreshService.lastFavoriteUpdate = Instant.now()
				rowAdapter?.Retrieve()
			}.onFailure { error ->
				Timber.w(error, "Failed to update favorite state for episode %s", episodeId)
			}
		}
	}

	companion object {
		private const val EPISODE_CHUNK_SIZE = 30
		private const val INITIAL_EAGER_SEASONS = 5
		private const val LAZY_PREFETCH_RADIUS = 3
		private const val BACKGROUND_PREFETCH_BATCH_SIZE = 3
		private const val BACKGROUND_PREFETCH_DELAY_MS = 120L
		private const val SEASON_HEADER_ID_BASE = 1000
		private const val TICKS_PER_MILLISECOND = 10_000L

		private const val MENU_RESUME = 1
		private const val MENU_PLAY_FROM_START = 2
		private const val MENU_VIEW_DETAILS = 3
		private const val MENU_TOGGLE_PLAYED = 4
		private const val MENU_TOGGLE_FAVORITE = 5

		/**
		 * 常规季（季号 > 0）按季号升序排列，特别篇（季号为 0 或空）排在常规季之后。
		 */
		@JvmStatic
		fun sortSeasonsForDisplay(seasons: List<BaseItemDto>): List<BaseItemDto> = seasons.sortedWith(
			compareBy<BaseItemDto>(
				{ season ->
					val index = season.indexNumber
					if (index != null && index > 0) 0 else 1
				},
				{ season -> season.indexNumber ?: Int.MAX_VALUE },
				{ season -> season.name.orEmpty() },
			),
		)

		@JvmStatic
		fun formatSeasonRowHeader(
			season: BaseItemDto,
			fallbackName: String,
			formatWithCount: (String, Int) -> String,
		): String {
			val baseName = season.name?.takeIf { it.isNotBlank() } ?: fallbackName
			val count = season.childCount
			return if (count != null && count > 0) formatWithCount(baseName, count) else baseName
		}

		@JvmStatic
		fun computeSeasonInsertIndex(
			existingRows: List<Any>,
			nextUpRow: ListRow?,
		): Int {
			if (nextUpRow != null) {
				val nextUpIndex = existingRows.indexOf(nextUpRow)
				if (nextUpIndex >= 0) return nextUpIndex + 1
			}
			return existingRows.size.coerceAtMost(1)
		}

		@JvmStatic
		fun computeEpisodeStartPositionMs(
			episode: BaseItemDto,
			resumePrerollMs: Int,
		): Int {
			val ticks = episode.userData?.playbackPositionTicks ?: 0L
			if (ticks <= 0L) return 0
			val rawMs = ticks / TICKS_PER_MILLISECOND
			return (rawMs - resumePrerollMs.coerceAtLeast(0)).coerceAtLeast(0L).toInt()
		}
	}
}
