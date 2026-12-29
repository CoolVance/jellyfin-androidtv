package org.jellyfin.androidtv.ui.itemdetail

import android.content.Context
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.findViewTreeCompositionContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.leanback.widget.Presenter
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.AsyncImage
import org.jellyfin.androidtv.ui.composable.item.ItemCardBaseItemOverlay
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.getActivity
import org.jellyfin.design.Tokens
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject

private val CARD_WIDTH = 168.dp
private val IMAGE_HEIGHT = 95.dp
private val INFO_BAR_HEIGHT = 48.dp
private val FOCUS_BORDER_WIDTH = 1.5.dp
private val INFO_HORIZONTAL_PADDING = 10.dp
private val INFO_VERTICAL_PADDING = 6.dp
private val TITLE_FONT_SIZE = 14.sp
private val SUBTITLE_FONT_SIZE = 12.sp
private const val UNFOCUSED_PANEL_ALPHA = 0.90f
private const val FOCUSED_SUBTITLE_ALPHA = 0.92f
private const val PLACEHOLDER_ICON_FRACTION = 0.4f

/**
 * 连续剧详情页「按季选集」专用的横向单集卡片渲染器：
 * 上方 16:9 单集剧照（保留已观看勾标与播放进度条），下方紧贴双行信息栏（剧集名 + 第 N 集），
 * 焦点选中时底栏切换为 Jellyfin 紫蓝品牌渐变高亮。
 */
class SeasonEpisodeCardPresenter : Presenter() {
	override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
		val view = ComposeView(parent.context).apply {
			setParentCompositionContext(parent.findViewTreeCompositionContext())
			setViewTreeLifecycleOwner(parent.findViewTreeLifecycleOwner())
			setViewTreeSavedStateRegistryOwner(parent.findViewTreeSavedStateRegistryOwner())
			isFocusable = true
			isFocusableInTouchMode = true

			setOnLongClickListener {
				context.getActivity()?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MENU)) ?: false
			}
		}

		return EpisodeCardViewHolder(view)
	}

	override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
		if (viewHolder !is EpisodeCardViewHolder) return
		if (item !is BaseRowItem) return

		viewHolder.bind(item)
	}

	override fun onUnbindViewHolder(viewHolder: ViewHolder) {
		if (viewHolder !is EpisodeCardViewHolder) return

		viewHolder.unbind()
	}

	private class EpisodeCardViewHolder(composeView: ComposeView) : ViewHolder(composeView) {
		private val _item = MutableStateFlow<BaseRowItem?>(null)
		private val _focused = MutableStateFlow(false)

		init {
			composeView.setContent {
				val item by _item.collectAsState()
				val focused by _focused.collectAsState()

				SeasonEpisodeCardContent(
					item = item,
					focused = focused,
				)
			}

			_focused.value = view.isFocused
			composeView.onFocusChangeListener = { _, focused -> _focused.value = focused }
		}

		fun bind(item: BaseRowItem) {
			_item.value = item
			_focused.value = view.isFocused
		}

		fun unbind() {
			_item.value = null
			_focused.value = false
		}
	}

	companion object {
		fun formatEpisodeNumberLabel(
			context: Context,
			episode: BaseItemDto,
		): String = formatEpisodeNumberLabel(
			indexNumber = episode.indexNumber,
			indexNumberEnd = episode.indexNumberEnd,
			singleFormat = { num -> context.getString(R.string.lbl_season_episode_number, num) },
			rangeFormat = { start, end -> context.getString(R.string.lbl_season_episode_range, start, end) },
		)

		fun formatEpisodeNumberLabel(
			indexNumber: Int?,
			indexNumberEnd: Int?,
			singleFormat: (Int) -> String,
			rangeFormat: (Int, Int) -> String,
		): String = when {
			indexNumber == null -> ""
			indexNumberEnd != null && indexNumberEnd > indexNumber -> rangeFormat(indexNumber, indexNumberEnd)
			else -> singleFormat(indexNumber)
		}
	}
}

@Composable
@Stable
private fun SeasonEpisodeCardContent(
	item: BaseRowItem?,
	focused: Boolean,
) {
	val episode = item?.baseItem ?: return
	val context = LocalContext.current

	val image = remember(item) { item.getImage(ImageType.THUMB) ?: item.getImage(ImageType.POSTER) }
	val title = remember(episode) { episode.name.orEmpty() }
	val episodeLabel = remember(episode, context) {
		SeasonEpisodeCardPresenter.formatEpisodeNumberLabel(context, episode)
	}

	val cardShape = JellyfinTheme.shapes.small
	val focusBorderBrush = remember {
		Brush.horizontalGradient(
			colors = listOf(Tokens.Color.colorPurple300, Tokens.Color.colorCyan400),
		)
	}
	val borderModifier = if (focused) {
		Modifier.border(width = FOCUS_BORDER_WIDTH, brush = focusBorderBrush, shape = cardShape)
	} else {
		Modifier
	}

	Column(
		modifier = Modifier
			.width(CARD_WIDTH)
			.clip(cardShape)
			.then(borderModifier),
	) {
		EpisodeThumbnailBox(episode = episode, image = image)
		EpisodeInfoPanel(title = title, episodeLabel = episodeLabel, focused = focused)
	}
}

@Composable
@Stable
private fun EpisodeThumbnailBox(
	episode: BaseItemDto,
	image: org.jellyfin.androidtv.util.apiclient.JellyfinImage?,
) {
	val localDensity = LocalDensity.current
	Box(
		modifier = Modifier
			.fillMaxWidth()
			.height(IMAGE_HEIGHT)
			.background(JellyfinTheme.colorScheme.surface),
	) {
		if (image != null) {
			val api = koinInject<ApiClient>()
			AsyncImage(
				url = image.getUrl(
					api = api,
					maxWidth = with(localDensity) { CARD_WIDTH.roundToPx() },
					maxHeight = with(localDensity) { IMAGE_HEIGHT.roundToPx() },
				),
				blurHash = image.blurHash,
				aspectRatio = ImageHelper.ASPECT_RATIO_16_9.toFloat(),
				scaleType = ImageView.ScaleType.CENTER_CROP,
				modifier = Modifier.fillMaxSize(),
			)
		} else {
			Image(
				painter = painterResource(R.drawable.ic_tv),
				contentDescription = null,
				modifier = Modifier
					.fillMaxSize(PLACEHOLDER_ICON_FRACTION)
					.align(Alignment.Center),
			)
		}

		ItemCardBaseItemOverlay(item = episode)
	}
}

@Composable
@Stable
private fun EpisodeInfoPanel(
	title: String,
	episodeLabel: String,
	focused: Boolean,
) {
	val focusedPanelBrush = remember {
		Brush.horizontalGradient(
			colors = listOf(Tokens.Color.colorPurple600, Tokens.Color.colorBlue500),
		)
	}
	val panelModifier = if (focused) {
		Modifier.background(focusedPanelBrush)
	} else {
		Modifier.background(Tokens.Color.colorBluegrey950.copy(alpha = UNFOCUSED_PANEL_ALPHA))
	}
	val marqueeModifier = if (focused) {
		Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 0)
	} else {
		Modifier
	}

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.height(INFO_BAR_HEIGHT)
			.then(panelModifier)
			.padding(horizontal = INFO_HORIZONTAL_PADDING, vertical = INFO_VERTICAL_PADDING),
	) {
		Text(
			text = title.ifBlank { episodeLabel },
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			fontSize = TITLE_FONT_SIZE,
			fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
			color = if (focused) Tokens.Color.colorWhite else Tokens.Color.colorGrey200,
			modifier = Modifier
				.fillMaxWidth()
				.then(marqueeModifier),
		)

		if (episodeLabel.isNotBlank() && title.isNotBlank()) {
			Text(
				text = episodeLabel,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				fontSize = SUBTITLE_FONT_SIZE,
				color = if (focused) Tokens.Color.colorWhite.copy(alpha = FOCUSED_SUBTITLE_ALPHA) else Tokens.Color.colorGrey400,
				modifier = Modifier.fillMaxWidth(),
			)
		}
	}
}
