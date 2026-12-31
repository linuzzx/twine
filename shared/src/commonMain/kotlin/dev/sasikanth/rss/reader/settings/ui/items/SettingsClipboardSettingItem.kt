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
@file:Suppress("DEPRECATION")

package dev.sasikanth.rss.reader.settings.ui.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.sasikanth.rss.reader.components.TranslucentButton
import dev.sasikanth.rss.reader.ui.AppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import twine.shared.generated.resources.Res
import twine.shared.generated.resources.settingsClipboardCopied
import twine.shared.generated.resources.settingsClipboardExport
import twine.shared.generated.resources.settingsClipboardImport
import twine.shared.generated.resources.settingsClipboardImported
import twine.shared.generated.resources.settingsClipboardInvalid
import twine.shared.generated.resources.settingsClipboardSubtitle
import twine.shared.generated.resources.settingsClipboardTitle

@Composable
internal fun SettingsClipboardSettingItem(
  snackbarHostState: SnackbarHostState,
  exportSettings: suspend () -> String,
  importSettings: suspend (String) -> Boolean,
  modifier: Modifier = Modifier,
) {
  val clipboard = LocalClipboardManager.current
  val coroutineScope = rememberCoroutineScope()
  val copiedMessage = stringResource(Res.string.settingsClipboardCopied)
  val importedMessage = stringResource(Res.string.settingsClipboardImported)
  val invalidMessage = stringResource(Res.string.settingsClipboardInvalid)

  Row(
    modifier = modifier.padding(vertical = 16.dp).padding(start = 16.dp, end = 24.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
      Text(
        text = stringResource(Res.string.settingsClipboardTitle),
        style = MaterialTheme.typography.titleMedium,
        color = AppTheme.colorScheme.onSurface,
      )
      Text(
        text = stringResource(Res.string.settingsClipboardSubtitle),
        style = MaterialTheme.typography.bodySmall,
        color = AppTheme.colorScheme.onSurfaceVariant,
      )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      TranslucentButton(
        text = stringResource(Res.string.settingsClipboardImport),
        onClick = {
          coroutineScope.launch {
            val isImported = importSettings(clipboard.getText()?.text.orEmpty())
            snackbarHostState.showSnackbar(if (isImported) importedMessage else invalidMessage)
          }
        },
      )

      TranslucentButton(
        text = stringResource(Res.string.settingsClipboardExport),
        onClick = {
          coroutineScope.launch {
            clipboard.setText(AnnotatedString(exportSettings()))
            snackbarHostState.showSnackbar(copiedMessage)
          }
        },
      )
    }
  }
}
