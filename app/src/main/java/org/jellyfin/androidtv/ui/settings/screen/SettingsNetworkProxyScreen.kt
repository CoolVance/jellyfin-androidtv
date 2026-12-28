package org.jellyfin.androidtv.ui.settings.screen

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.util.network.parseHttpProxyAddress
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.koin.compose.koinInject

@Composable
fun SettingsNetworkProxyScreen() {
	val context = LocalContext.current
	val userPreferences = koinInject<UserPreferences>()
	val okHttpFactory = koinInject<OkHttpFactory>()

	var proxyEnabled by rememberPreference(userPreferences, UserPreferences.proxyEnabled)
	var proxyAddress by rememberPreference(userPreferences, UserPreferences.proxyAddress)

	fun evictConnections() {
		// 切换代理配置后清理空闲连接池，确保后续请求立即按新配置路由
		okHttpFactory.base.connectionPool.evictAll()
	}

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_network_proxy)) },
				captionContent = { Text(stringResource(R.string.pref_network_proxy_description)) },
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_network_proxy_enabled)) },
				trailingContent = { Checkbox(checked = proxyEnabled) },
				captionContent = { Text(stringResource(R.string.pref_network_proxy_enabled_description)) },
				onClick = {
					proxyEnabled = !proxyEnabled
					evictConnections()
				},
				modifier = Modifier.focusKey("proxy_enabled"),
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_network_proxy_address)) },
				captionContent = { Text(proxyAddress.ifBlank { BuildConfig.DEFAULT_PROXY_ADDRESS }) },
				onClick = {
					showProxyAddressDialog(context, proxyAddress) { updatedAddress ->
						proxyAddress = updatedAddress
						evictConnections()
					}
				},
				modifier = Modifier.focusKey("proxy_address"),
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_network_proxy_reset_default)) },
				captionContent = {
					Text(
						stringResource(
							R.string.pref_network_proxy_reset_default_description,
							BuildConfig.DEFAULT_PROXY_ADDRESS,
						)
					)
				},
				onClick = {
					proxyAddress = BuildConfig.DEFAULT_PROXY_ADDRESS
					evictConnections()
				},
				modifier = Modifier.focusKey("proxy_reset_default"),
			)
		}
	}
}

private fun showProxyAddressDialog(
	context: Context,
	currentAddress: String,
	onSave: (String) -> Unit,
) {
	val input = EditText(context).apply {
		inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
		setSingleLine(true)
		hint = context.getString(R.string.pref_network_proxy_address_hint)
		setText(currentAddress)
		setSelection(text.length)
	}

	AlertDialog.Builder(context)
		.setTitle(R.string.pref_network_proxy_address)
		.setView(input)
		.setPositiveButton(android.R.string.ok) { _, _ ->
			val candidate = input.text.toString().trim()
			if (parseHttpProxyAddress(candidate) != null) {
				onSave(candidate)
			} else {
				Toast.makeText(
					context,
					R.string.pref_network_proxy_address_invalid,
					Toast.LENGTH_LONG,
				).show()
			}
		}
		.setNegativeButton(R.string.btn_cancel, null)
		.show()
}
