package dev.kosuke.routeline

import dev.kosuke.routeline.support.AppLanguage
import dev.kosuke.routeline.support.InMemoryKeyValueStore
import dev.kosuke.routeline.support.LicenseCatalog
import dev.kosuke.routeline.support.PreferencesStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LanguageAndLicenseTests {
    @Test
    fun appLanguageTagResolutionCoversSystemEnglishAndJapanese() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.JAPANESE, AppLanguage.fromTag("ja"))
        assertEquals(AppLanguage.JAPANESE, AppLanguage.fromTag("ja-JP"))
        assertEquals("", AppLanguage.SYSTEM.localeTag)
        assertEquals("en", AppLanguage.ENGLISH.localeTag)
        assertEquals("ja", AppLanguage.JAPANESE.localeTag)
    }

    @Test
    fun everyBundledLicenseEntryMapsToAnExistingAssetFile() {
        assertTrue(LicenseCatalog.entries.size >= 7)
        val assetsRoot = sequenceOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        ).first { it.isDirectory }

        for (entry in LicenseCatalog.entries) {
            val file = File(assetsRoot, entry.assetPath)
            assertTrue(file.isFile && file.length() > 100L, "Missing or empty license asset: ${entry.assetPath} for ${entry.name}")
        }
    }

    @Test
    fun everyEnglishStringHasAJapaneseOneWithTheSamePlaceholders() {
        val english = resourceTexts("values")
        val japanese = resourceTexts("values-ja")
        val placeholder = Regex("""%(\d+\$)?[sd]""")
        assertEquals(english.keys, japanese.keys)
        for ((name, text) in english) {
            assertEquals(
                placeholder.findAll(text).map { it.value }.toSortedSet(),
                placeholder.findAll(japanese.getValue(name)).map { it.value }.toSortedSet(),
                name,
            )
            assertTrue(japanese.getValue(name).none { it == '、' || it == '。' }, name)
        }
    }

    @Test
    fun preferencesSanitizesWatchAndPlannerBounds() {
        val store = PreferencesStore(InMemoryKeyValueStore())
        store.update {
            it.copy(
                watchLateMinutes = 7,
                watchEarlyMinutes = 3,
                maxWalkMeters = 999,
                maxTransfers = 99,
                transferSeconds = 42,
                reminderLeadMinutes = 99,
            )
        }
        val v = store.values
        assertEquals(5, v.watchLateMinutes)
        assertEquals(3, v.watchEarlyMinutes)
        assertEquals(800, v.maxWalkMeters)
        assertEquals(3, v.maxTransfers)
        assertEquals(60, v.transferSeconds)
        assertEquals(5, v.reminderLeadMinutes)
    }
}
