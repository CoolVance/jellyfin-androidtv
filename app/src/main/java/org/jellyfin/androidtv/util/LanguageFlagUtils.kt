package org.jellyfin.androidtv.util

import org.jellyfin.sdk.model.api.MediaStream
import java.util.Locale

private val LANGUAGE_TO_COUNTRY = mapOf(
	"zh" to "CN",
	"chi" to "CN",
	"zho" to "CN",
	"cmn" to "CN",
	"yue" to "HK",
	"en" to "US",
	"eng" to "US",
	"ja" to "JP",
	"jpn" to "JP",
	"ko" to "KR",
	"kor" to "KR",
	"fr" to "FR",
	"fra" to "FR",
	"fre" to "FR",
	"de" to "DE",
	"deu" to "DE",
	"ger" to "DE",
	"es" to "ES",
	"spa" to "ES",
	"it" to "IT",
	"ita" to "IT",
	"pt" to "PT",
	"por" to "PT",
	"ru" to "RU",
	"rus" to "RU",
	"ar" to "SA",
	"ara" to "SA",
	"hi" to "IN",
	"hin" to "IN",
	"ta" to "IN",
	"tam" to "IN",
	"te" to "IN",
	"tel" to "IN",
	"th" to "TH",
	"tha" to "TH",
	"vi" to "VN",
	"vie" to "VN",
	"id" to "ID",
	"ind" to "ID",
	"ms" to "MY",
	"msa" to "MY",
	"may" to "MY",
	"zsm" to "MY",
	"nl" to "NL",
	"nld" to "NL",
	"dut" to "NL",
	"pl" to "PL",
	"pol" to "PL",
	"tr" to "TR",
	"tur" to "TR",
	"uk" to "UA",
	"ukr" to "UA",
	"sv" to "SE",
	"swe" to "SE",
	"no" to "NO",
	"nor" to "NO",
	"nb" to "NO",
	"nob" to "NO",
	"nn" to "NO",
	"nno" to "NO",
	"da" to "DK",
	"dan" to "DK",
	"fi" to "FI",
	"fin" to "FI",
	"cs" to "CZ",
	"ces" to "CZ",
	"cze" to "CZ",
	"hu" to "HU",
	"hun" to "HU",
	"ro" to "RO",
	"ron" to "RO",
	"rum" to "RO",
	"el" to "GR",
	"ell" to "GR",
	"gre" to "GR",
	"he" to "IL",
	"heb" to "IL",
	"iw" to "IL",
	"fa" to "IR",
	"fas" to "IR",
	"per" to "IR",
	"tl" to "PH",
	"tgl" to "PH",
	"fil" to "PH",
	"bg" to "BG",
	"bul" to "BG",
	"hr" to "HR",
	"hrv" to "HR",
	"sk" to "SK",
	"slk" to "SK",
	"slo" to "SK",
	"sl" to "SI",
	"slv" to "SI",
	"sr" to "RS",
	"srp" to "RS",
	"ca" to "ES",
	"cat" to "ES",
	"bn" to "BD",
	"ben" to "BD",
	"ur" to "PK",
	"urd" to "PK",
	"et" to "EE",
	"est" to "EE",
	"lv" to "LV",
	"lav" to "LV",
	"lt" to "LT",
	"lit" to "LT",
	"is" to "IS",
	"isl" to "IS",
	"ice" to "IS",
)

private const val REGIONAL_INDICATOR_OFFSET = 0x1F1E6

/**
 * 将两位 ISO 3166-1 国家代码（如 "CN"）转换为对应的国旗 Emoji。
 */
fun countryCodeToFlagEmoji(countryCode: String): String? {
	val normalized = countryCode.trim().uppercase(Locale.ROOT)
	if (normalized.length != 2 || !normalized[0].isLetter() || !normalized[1].isLetter()) return null

	val first = REGIONAL_INDICATOR_OFFSET + (normalized[0].code - 'A'.code)
	val second = REGIONAL_INDICATOR_OFFSET + (normalized[1].code - 'A'.code)
	return String(Character.toChars(first)) + String(Character.toChars(second))
}

/**
 * 根据流语言代码与标题信息推断对应的国旗 Emoji。
 */
fun resolveLanguageFlag(
	language: String?,
	displayTitle: String? = null,
	title: String? = null,
): String? {
	val countryCode = resolveCountryCode(language, displayTitle, title) ?: return null
	return countryCodeToFlagEmoji(countryCode)
}

/**
 * 返回带国旗前缀的音轨/字幕显示名称；若无法识别语言或已带国旗则返回原标题。
 */
fun MediaStream.displayTitleWithFlag(): String {
	val baseTitle = displayTitle?.takeIf { it.isNotBlank() }
		?: title?.takeIf { it.isNotBlank() }
		?: language.orEmpty()
	if (baseTitle.isBlank()) return ""

	val flag = resolveLanguageFlag(language = language, displayTitle = displayTitle, title = title)
		?: return baseTitle
	return if (baseTitle.startsWith(flag)) baseTitle else "$flag $baseTitle"
}

private fun resolveCountryCode(
	language: String?,
	displayTitle: String?,
	title: String?,
): String? {
	val combined = listOfNotNull(language, displayTitle, title)
		.joinToString(" ")
		.lowercase(Locale.ROOT)

	// 优先处理带地区后缀的 BCP-47 标签（如 zh-CN、zh-HK、zh-TW、en-GB、pt-BR）
	val normalizedLang = language?.trim()?.replace('_', '-')?.lowercase(Locale.ROOT).orEmpty()
	val regionFromTag = extractRegionFromTag(normalizedLang)
	if (regionFromTag != null) return regionFromTag

	// 针对中文/英文等常见细分标签做精确识别
	val specialized = resolveSpecializedRegion(normalizedLang, combined)
	if (specialized != null) return specialized

	// 兜底按主语言代码查找（如 chi、eng、jpn、kor）
	val primaryLang = normalizedLang.substringBefore('-')
	return LANGUAGE_TO_COUNTRY[primaryLang]
}

private fun extractRegionFromTag(normalizedLang: String): String? {
	if (!normalizedLang.contains('-')) return null
	val parts = normalizedLang.split('-')
	val region = parts.drop(1).firstOrNull { part ->
		part.length == 2 && part.all { it in 'a'..'z' }
	}
	if (region != null) return region.uppercase(Locale.ROOT)

	// 处理 es-419（拉美西班牙语）及 zh-Hans / zh-Hant
	return when {
		parts.firstOrNull() == "es" && parts.contains("419") -> "MX"
		parts.firstOrNull() == "zh" && parts.contains("hant") -> "TW"
		parts.firstOrNull() == "zh" && parts.contains("hans") -> "CN"
		else -> null
	}
}

private val CHINESE_LANG_CODES = setOf("zh", "chi", "zho", "cmn", "yue")
private val CHINESE_KEYWORDS = listOf("chinese", "中文", "国语", "简体", "繁体", "繁體", "粤语", "粵語")
private val CANTONESE_KEYWORDS = listOf("cantonese", "粤语", "粵語", "香港")
private val TRADITIONAL_CHINESE_KEYWORDS = listOf("traditional", "繁体", "繁體", "台湾", "台灣")
private val TRADITIONAL_CHINESE_REGEX = Regex("\\b(cht|big5|tw)\\b")
private val BRITISH_ENGLISH_REGEX = Regex("\\b(uk|gb)\\b")

private fun resolveSpecializedRegion(normalizedLang: String, combined: String): String? {
	val primary = normalizedLang.substringBefore('-')
	return resolveChineseRegion(primary, combined)
		?: resolveEnglishRegion(primary, combined)
		?: resolvePortugueseRegion(primary, combined)
}

private fun resolveChineseRegion(primary: String, combined: String): String? {
	val isChinese = primary in CHINESE_LANG_CODES || CHINESE_KEYWORDS.any { combined.contains(it) }
	if (!isChinese) return null

	return when {
		primary == "yue" || CANTONESE_KEYWORDS.any { combined.contains(it) } -> "HK"
		TRADITIONAL_CHINESE_KEYWORDS.any { combined.contains(it) } ||
			TRADITIONAL_CHINESE_REGEX.containsMatchIn(combined) -> "TW"

		else -> "CN"
	}
}

private fun resolveEnglishRegion(primary: String, combined: String): String? {
	if (primary != "en" && primary != "eng") return null

	return when {
		combined.contains("british") || BRITISH_ENGLISH_REGEX.containsMatchIn(combined) -> "GB"
		combined.contains("australian") -> "AU"
		else -> "US"
	}
}

private fun resolvePortugueseRegion(primary: String, combined: String): String? {
	if (primary != "pt" && primary != "por") return null
	return if (combined.contains("brazil") || combined.contains("brasil")) "BR" else null
}
