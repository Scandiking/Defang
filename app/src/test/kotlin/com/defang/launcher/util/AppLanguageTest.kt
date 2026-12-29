package com.defang.launcher.util

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import com.defang.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Text shown outside activities follows the per-app language, not the phone's. */
@RunWith(RobolectricTestRunner::class)
class AppLanguageTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun setAppLanguage(tags: String) {
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            LocaleList.forLanguageTags(tags)
    }

    @Test
    fun noAppLanguage_keepsPhoneLanguage() {
        assertSame(context, context.withAppLanguage())
    }

    @Test
    fun appLanguage_overridesPhoneLanguage() {
        setAppLanguage("de")
        assertEquals("← Go back", context.getString(R.string.gate_go_back))
        assertEquals("← Zurück", context.withAppLanguage().getString(R.string.gate_go_back))
        assertEquals("de", context.appLocale().language)
    }

    @Test
    fun changedAppLanguage_takesEffectOnNextRead() {
        setAppLanguage("de")
        context.withAppLanguage()
        setAppLanguage("nb")
        assertEquals("nb", context.appLocale().language)
    }

    @Test
    @Config(sdk = [32])
    fun beforeAndroid13_keepsPhoneLanguage() {
        assertSame(context, context.withAppLanguage())
    }
}
