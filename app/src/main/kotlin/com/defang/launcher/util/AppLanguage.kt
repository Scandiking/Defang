package com.defang.launcher.util

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import java.util.Locale

/**
 * This context with the language chosen for Defang in the system's per-app
 * language settings (Android 13+).
 *
 * Android applies that choice to activities, but the accessibility service and
 * the application context can keep the phone's language. Anything that shows
 * text from those must read it through this. Call it each time text is needed
 * rather than keeping the result, so a changed setting takes effect.
 */
fun Context.withAppLanguage(): Context {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    val locales = getSystemService(LocaleManager::class.java)?.applicationLocales
    if (locales == null || locales.isEmpty) return this
    // Only the locale is set, so everything else still follows the device
    return createConfigurationContext(Configuration().apply { setLocales(locales) })
}

/** The locale Defang's text is shown in, for formatting dates to match. */
fun Context.appLocale(): Locale = withAppLanguage().resources.configuration.locales[0]
