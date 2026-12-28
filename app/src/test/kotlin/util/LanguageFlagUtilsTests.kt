package org.jellyfin.androidtv.util

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

class LanguageFlagUtilsTests : FunSpec({
	fun createStream(
		language: String? = null,
		displayTitle: String? = null,
		title: String? = null,
		type: MediaStreamType = MediaStreamType.SUBTITLE,
	) = MediaStream(
		type = type,
		index = 0,
		language = language,
		displayTitle = displayTitle,
		title = title,
		isInterlaced = false,
		isDefault = false,
		isForced = false,
		isHearingImpaired = false,
		isExternal = false,
		isTextSubtitleStream = type == MediaStreamType.SUBTITLE,
		supportsExternalStream = false,
	)

	test("maps common ISO 639-2 and ISO 639-1 language codes to flags") {
		resolveLanguageFlag("chi") shouldBe "\uD83C\uDDE8\uD83C\uDDF3"
		resolveLanguageFlag("zho") shouldBe "\uD83C\uDDE8\uD83C\uDDF3"
		resolveLanguageFlag("eng") shouldBe "\uD83C\uDDFA\uD83C\uDDF8"
		resolveLanguageFlag("jpn") shouldBe "\uD83C\uDDEF\uD83C\uDDF5"
		resolveLanguageFlag("kor") shouldBe "\uD83C\uDDF0\uD83C\uDDF7"
		resolveLanguageFlag("fre") shouldBe "\uD83C\uDDEB\uD83C\uDDF7"
		resolveLanguageFlag("ger") shouldBe "\uD83C\uDDE9\uD83C\uDDEA"
		resolveLanguageFlag("und") shouldBe null
	}

	test("distinguishes Chinese regional variants and Cantonese") {
		resolveLanguageFlag("chi", "简体中文 (ASS)") shouldBe "\uD83C\uDDE8\uD83C\uDDF3"
		resolveLanguageFlag("chi", "繁体中文 (CHT)") shouldBe "\uD83C\uDDF9\uD83C\uDDFC"
		resolveLanguageFlag("zh-HK", "粤语") shouldBe "\uD83C\uDDED\uD83C\uDDF0"
		resolveLanguageFlag("yue", "Cantonese") shouldBe "\uD83C\uDDED\uD83C\uDDF0"
	}

	test("handles BCP-47 region tags such as en-GB and pt-BR") {
		resolveLanguageFlag("en-GB") shouldBe "\uD83C\uDDEC\uD83C\uDDE7"
		resolveLanguageFlag("pt-BR") shouldBe "\uD83C\uDDE7\uD83C\uDDF7"
	}

	test("displayTitleWithFlag prepends flag once and preserves unknown language titles") {
		val zhAudio = createStream(
			language = "chi",
			displayTitle = "Chinese - Dolby Digital+ 5.1",
			type = MediaStreamType.AUDIO,
		)
		zhAudio.displayTitleWithFlag() shouldBe "\uD83C\uDDE8\uD83C\uDDF3 Chinese - Dolby Digital+ 5.1"

		val alreadyPrefixed = createStream(
			language = "chi",
			displayTitle = "\uD83C\uDDE8\uD83C\uDDF3 简体中文",
		)
		alreadyPrefixed.displayTitleWithFlag() shouldBe "\uD83C\uDDE8\uD83C\uDDF3 简体中文"

		val unknown = createStream(language = "und", displayTitle = "Unknown - SRT")
		unknown.displayTitleWithFlag() shouldBe "Unknown - SRT"
	}
})
