package org.jellyfin.androidtv.util.network

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI

class UserProxySelectorTests : FunSpec({
	test("parses host:port, http URL, and IPv6 proxy addresses") {
		parseHttpProxyAddress("192.168.88.3:7890") shouldBe ("192.168.88.3" to 7890)
		parseHttpProxyAddress("http://192.168.88.3:7890/") shouldBe ("192.168.88.3" to 7890)
		parseHttpProxyAddress("[::1]:7890") shouldBe ("::1" to 7890)
		parseHttpProxyAddress("proxy.local:8080") shouldBe ("proxy.local" to 8080)
	}

	test("rejects invalid proxy addresses") {
		parseHttpProxyAddress("") shouldBe null
		parseHttpProxyAddress("192.168.88.3") shouldBe null
		parseHttpProxyAddress("192.168.88.3:0") shouldBe null
		parseHttpProxyAddress("192.168.88.3:70000") shouldBe null
		parseHttpProxyAddress("socks5://192.168.88.3:7890") shouldBe null
	}

	test("selects NO_PROXY when disabled and HTTP proxy when enabled") {
		var enabled = false
		var address = "192.168.88.3:7890"
		val selector = UserProxySelector(
			isEnabled = { enabled },
			getAddress = { address },
		)
		val remoteUri = URI("https://entry.example.com/System/Info/Public")

		selector.select(remoteUri) shouldBe listOf(Proxy.NO_PROXY)

		enabled = true
		val proxies = selector.select(remoteUri)
		proxies.size shouldBe 1
		proxies.first().type() shouldBe Proxy.Type.HTTP
		val socketAddress = proxies.first().address() as InetSocketAddress
		socketAddress.hostString shouldBe "192.168.88.3"
		socketAddress.port shouldBe 7890

		// 代理修改后实时生效
		address = "10.0.0.2:8080"
		val updatedSocket = selector.select(remoteUri).first().address() as InetSocketAddress
		updatedSocket.hostString shouldBe "10.0.0.2"
		updatedSocket.port shouldBe 8080
	}

	test("bypasses proxy for loopback targets and invalid addresses") {
		val selector = UserProxySelector(
			isEnabled = { true },
			getAddress = { "192.168.88.3:7890" },
		)
		selector.select(URI("http://127.0.0.1:8096/")) shouldBe listOf(Proxy.NO_PROXY)
		selector.select(URI("http://localhost:8096/")) shouldBe listOf(Proxy.NO_PROXY)

		val invalidSelector = UserProxySelector(
			isEnabled = { true },
			getAddress = { "not-a-valid-proxy" },
		)
		invalidSelector.select(URI("https://entry.example.com/")) shouldBe listOf(Proxy.NO_PROXY)
	}
})
