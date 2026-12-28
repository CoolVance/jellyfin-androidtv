package org.jellyfin.androidtv.util.network

import timber.log.Timber
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

private const val MIN_PORT = 1
private const val MAX_PORT = 65535
private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]")

/**
 * 解析 HTTP 代理地址字符串，支持 `192.168.88.3:7890`、`http://192.168.88.3:7890` 及 `[::1]:7890` 格式。
 */
fun parseHttpProxyAddress(rawAddress: String): Pair<String, Int>? {
	val trimmed = rawAddress.trim()
	if (trimmed.isEmpty()) return null

	val withScheme = if (trimmed.contains("://")) trimmed else "http://$trimmed"
	val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
	val scheme = uri.scheme?.lowercase()
	if (scheme != "http" && scheme != "https") return null

	val host = uri.host?.trim()?.removePrefix("[")?.removeSuffix("]")
	val port = uri.port
	if (host.isNullOrBlank() || port !in MIN_PORT..MAX_PORT) return null

	return host to port
}

/**
 * 动态 HTTP 代理选择器：每次发起请求时实时读取用户配置，无需重启应用即可切换代理。
 */
class UserProxySelector(
	private val isEnabled: () -> Boolean,
	private val getAddress: () -> String,
) : ProxySelector() {
	override fun select(uri: URI?): List<Proxy> {
		if (!isEnabled()) return listOf(Proxy.NO_PROXY)

		val targetHost = uri?.host?.lowercase()
		if (targetHost != null && targetHost in LOOPBACK_HOSTS) {
			return listOf(Proxy.NO_PROXY)
		}

		val (host, port) = parseHttpProxyAddress(getAddress()) ?: return listOf(Proxy.NO_PROXY)
		return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port)))
	}

	override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
		Timber.w(ioe, "HTTP proxy connection failed for %s via %s", uri, sa)
	}
}
