package com.playbuddy.penbattery.ui

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.LocaleList
import com.playbuddy.penbattery.R

data class LanguageChoice(
    val tag: String,
    val labelRes: Int,
    val selected: Boolean,
    val followsSystem: Boolean,
)

/**
 * Android 13+ per-app locale management. The four-language rule matches 2.9:
 * the system language is a property of its own row, not an extra fifth option.
 */
class AppLocaleController(context: Context) {
    private val appContext = context.applicationContext
    private val manager: LocaleManager? = appContext.getSystemService(LocaleManager::class.java)

    fun systemLanguageTag(): String {
        val locales = manager?.systemLocales
        if (locales != null && !locales.isEmpty) return locales[0].toLanguageTag()
        return Resources.getSystem().configuration.locales[0].toLanguageTag()
    }

    fun systemTag(): String = supportedTag(systemLanguageTag())

    fun effectiveTag(): String {
        val overrides = manager?.applicationLocales
        return if (overrides != null && !overrides.isEmpty) {
            supportedTag(overrides[0].toLanguageTag())
        } else {
            systemTag().takeIf { it in LANGUAGES } ?: "en"
        }
    }

    fun choices(): List<LanguageChoice> {
        val system = systemTag()
        val effective = effectiveTag()
        return LANGUAGES.map { tag ->
            val labelRes = when (tag) {
                "en" -> R.string.lang_en
                "zh-CN" -> R.string.lang_zh
                "zh-TW" -> R.string.lang_zh_tw
                else -> R.string.lang_zh_hk
            }
            LanguageChoice(
                tag = tag,
                labelRes = if (tag == system) R.string.lang_system_of else labelRes,
                selected = tag == effective,
                followsSystem = tag == system,
            )
        }
    }

    fun apply(tag: String) {
        val localeManager = manager ?: return
        localeManager.applicationLocales = if (tag == systemTag()) {
            LocaleList.getEmptyLocaleList()
        } else {
            LocaleList.forLanguageTags(tag)
        }
    }

    companion object {
        val LANGUAGES = listOf("en", "zh-CN", "zh-TW", "zh-HK")

        fun supportedTag(tag: String?): String {
            if (tag.isNullOrBlank()) return "en"
            val normalized = tag.replace('_', '-')
            if (normalized == "en" || normalized.startsWith("en-")) return "en"
            if (!(normalized == "zh" || normalized.startsWith("zh-"))) return normalized
            val traditional = normalized.contains("Hant") ||
                normalized.contains("-TW") ||
                normalized.contains("-HK") ||
                normalized.contains("-MO")
            if (!traditional) return "zh-CN"
            return if (normalized.contains("-HK") || normalized.contains("-MO")) "zh-HK" else "zh-TW"
        }
    }
}
