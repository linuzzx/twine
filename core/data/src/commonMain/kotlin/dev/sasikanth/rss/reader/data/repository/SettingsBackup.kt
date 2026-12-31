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

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.sasikanth.rss.reader.core.model.local.MarkdownExportFormat
import dev.sasikanth.rss.reader.core.model.local.PostsSortOrder
import dev.sasikanth.rss.reader.core.model.local.PostsType
import dev.sasikanth.rss.reader.core.model.local.ThemeVariant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Turns settings into text and back. Only the settings listed here are exported or accepted, which
 * keeps sign-in data out of the text, and every value is checked because an unknown one would crash
 * the app each time it reads its settings.
 */
internal object SettingsBackup {

  fun export(preferences: Preferences): String {
    val values = settings.mapNotNull { setting -> setting.read(preferences) }.toMap()
    val backup =
      JsonObject(mapOf(VERSION_KEY to JsonPrimitive(VERSION), SETTINGS_KEY to JsonObject(values)))
    return Json.encodeToString(JsonElement.serializer(), backup)
  }

  /** The valid settings in [text], or null when it isn't a settings export. */
  fun parse(text: String): List<(MutablePreferences) -> Unit>? {
    val backup = runCatching { Json.parseToJsonElement(text.trim()) }.getOrNull() as? JsonObject
    if ((backup?.get(VERSION_KEY) as? JsonPrimitive)?.intOrNull != VERSION) return null
    val values = backup[SETTINGS_KEY] as? JsonObject ?: return null

    return settings.mapNotNull { setting ->
      (values[setting.name] as? JsonPrimitive)?.let(setting::write)
    }
  }

  private class Setting<T : Any>(
    private val key: Preferences.Key<T>,
    private val toJson: (T) -> JsonPrimitive,
    private val fromJson: (JsonPrimitive) -> T?,
  ) {
    val name = key.name

    fun read(preferences: Preferences): Pair<String, JsonPrimitive>? =
      preferences[key]?.let { value -> name to toJson(value) }

    fun write(json: JsonPrimitive): ((MutablePreferences) -> Unit)? =
      fromJson(json)?.let { value ->
        { preferences: MutablePreferences -> preferences[key] = value }
      }
  }

  private fun boolean(name: String) =
    Setting(booleanPreferencesKey(name), { JsonPrimitive(it) }, { it.booleanOrNull })

  private fun int(name: String, range: IntRange) =
    Setting(
      intPreferencesKey(name),
      { JsonPrimitive(it) },
      { json -> json.intOrNull?.takeIf { it in range } },
    )

  private fun scale(name: String) =
    Setting(
      floatPreferencesKey(name),
      { JsonPrimitive(it) },
      { json -> json.floatOrNull?.takeIf { it in 0.5f..3f } },
    )

  private fun string(name: String, isValid: (String) -> Boolean) =
    Setting(
      stringPreferencesKey(name),
      { JsonPrimitive(it) },
      { json -> json.content.takeIf { json.isString && isValid(it) } },
    )

  private inline fun <reified T : Enum<T>> choice(name: String): Setting<String> {
    val names = enumValues<T>().map { it.name }.toSet()
    return string(name) { it in names }
  }

  private val settings: List<Setting<*>> =
    listOf(
      choice<BrowserType>("pref_browser_type"),
      boolean("show_unread_posts_count"),
      choice<Period>("posts_cleanup_frequency"),
      choice<PostsType>("posts_type"),
      choice<PostsSortOrder>("posts_sort_order"),
      boolean("pref_show_reader_view"),
      boolean("always_fetch_source_article"),
      choice<FeedsOrderBy>("pref_feeds_sort_order"),
      boolean("pref_hide_feeds_without_unread_posts"),
      boolean("pref_hide_grouped_feeds"),
      choice<AppThemeMode>("pref_app_theme_mode_v2"),
      boolean("use_amoled"),
      boolean("enable_auto_sync"),
      boolean("sync_on_app_launch"),
      choice<MarkAsReadOn>("mark_posts_as_read_on"),
      boolean("confirm_mark_all_as_read"),
      choice<AudioMarkAsReadThreshold>("audio_mark_as_read_threshold"),
      int("audio_seek_forward_seconds", 1..600),
      int("audio_seek_backward_seconds", 1..600),
      choice<HomeViewMode>("home_view_mode"),
      scale("reader_font_scale"),
      scale("reader_line_height_scale"),
      choice<AppFont>("reader_font_style"),
      choice<AppFont>("app_font_style"),
      scale("app_font_scale"),
      choice<ThemeVariant>("pref_theme_variant"),
      boolean("block_images"),
      boolean("group_by_feed_notifications"),
      boolean("download_full_content"),
      boolean("auto_delete_played_audio_downloads"),
      boolean("show_pinned_sources"),
      boolean("show_featured_section"),
      int("daily_reading_goal", 0..100),
      string("pref_navigation_drawer_order") { true },
      string("pref_navigation_drawer_hidden_items") { true },
      choice<MarkdownExportFormat>("markdown_export_format"),
    )

  private const val VERSION = 1
  private const val VERSION_KEY = "twineSettings"
  private const val SETTINGS_KEY = "settings"
}
