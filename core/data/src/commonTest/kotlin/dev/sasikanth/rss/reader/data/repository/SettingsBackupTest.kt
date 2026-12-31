/*
 * Copyright 2026 Sasikanth Miriyampalli
 *
 * Licensed under the GPL, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.gnu.org/licenses/gpl-3.0.en.html
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package dev.sasikanth.rss.reader.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.sasikanth.rss.reader.app.AppInfo
import dev.sasikanth.rss.reader.app.AppPlatform
import dev.sasikanth.rss.reader.core.model.local.PostsType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.runTest

class SettingsBackupTest {

  private class InMemoryPreferencesDataStore(initial: Preferences = emptyPreferences()) :
    DataStore<Preferences> {
    private val state = MutableStateFlow(initial)
    override val data: Flow<Preferences> = state

    override suspend fun updateData(
      transform: suspend (t: Preferences) -> Preferences
    ): Preferences = state.updateAndGet { current -> transform(current) }
  }

  private val appInfo =
    AppInfo(
      versionCode = 1,
      versionName = "1.0.0",
      isDebugBuild = true,
      isFoss = false,
      isGoogleDriveSupported = false,
      cachePath = { "/tmp" },
      platform = AppPlatform.Desktop,
    )

  @Test
  fun exportedSettingsCanBeImportedAgain() = runTest {
    val source = SettingsRepository(InMemoryPreferencesDataStore(), appInfo)
    source.updateHomeViewMode(HomeViewMode.Compact)
    source.updateReaderFontScaleFactor(1.2f)
    source.updateAudioSeekForwardDuration(AudioSeekDuration.Ten)
    source.toggleAmoled(true)
    val target = SettingsRepository(InMemoryPreferencesDataStore(), appInfo)

    assertTrue(target.importSettings(source.exportSettings()))

    assertEquals(HomeViewMode.Compact, target.homeViewMode.first())
    assertEquals(1.2f, target.readerFontScaleFactor.first())
    assertEquals(AudioSeekDuration.Ten, target.audioSeekForwardDuration.first())
    assertTrue(target.useAmoled.first())
  }

  @Test
  fun signInDataIsNeverExported() = runTest {
    val dataStore = InMemoryPreferencesDataStore()
    dataStore.edit { it[stringPreferencesKey("pref_pending_oauth_code_verifier")] = "secret" }

    assertFalse("secret" in SettingsRepository(dataStore, appInfo).exportSettings())
  }

  @Test
  fun invalidValuesAreSkipped() = runTest {
    val repository = SettingsRepository(InMemoryPreferencesDataStore(), appInfo)
    val text =
      """{"twineSettings":1,"settings":{"posts_type":"Nope","reader_font_scale":900,"use_amoled":true,"other":"x"}}"""

    assertTrue(repository.importSettings(text))

    assertEquals(PostsType.ALL, repository.postsType.first())
    assertEquals(1f, repository.readerFontScaleFactor.first())
    assertTrue(repository.useAmoled.first())
  }

  @Test
  fun otherTextIsRejected() = runTest {
    val repository = SettingsRepository(InMemoryPreferencesDataStore(), appInfo)

    listOf(
        "",
        "hello",
        "[]",
        "{}",
        """{"twineSettings":1}""",
        """{"twineSettings":2,"settings":{}}""",
      )
      .forEach { text -> assertFalse(repository.importSettings(text), text) }
  }
}
