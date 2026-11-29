package com.phoneuse.i18n

import android.os.LocaleList
import java.util.Locale

/**
 * The app's language: English by default, Korean when the device language is Korean.
 *
 * User-facing text is written in place as [tr]("English", "한국어"), so both languages stay next to each other
 * and plain JVM code (routines, nudges, cards) can be localized without a Context. Unit tests run in Korean
 * (`user.language=ko` in app/build.gradle.kts), so existing assertions keep their Korean text.
 */
object Lang {
    @Volatile
    var korean: Boolean = isKorean(Locale.getDefault())

    @Volatile
    var portuguese: Boolean = isPortuguese(Locale.getDefault())

    /** Follows [locales]' first language; called at startup and when the configuration changes. */
    fun update(locales: LocaleList) {
        val locale = locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
        korean = isKorean(locale)
        portuguese = isPortuguese(locale)
    }

    fun isKorean(locale: Locale): Boolean = locale.language == "ko"
    fun isPortuguese(locale: Locale): Boolean = locale.language == "pt"

    /** The language's English name, for instructions to the model. */
    val name: String get() = if (korean) "Korean" else if (portuguese) "Portuguese" else "English"

    /** The language tag the model is told to answer in when the user's own words do not settle it. */
    val tag: String get() = if (korean) "ko" else if (portuguese) "pt" else "en"
}

/** [en], [ko] in Korean, or [pt] in Portuguese; existing two-language call sites stay unchanged. */
fun tr(en: String, ko: String, pt: String = en): String = if (Lang.korean) ko else if (Lang.portuguese) pt else en
