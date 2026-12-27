package com.searchlauncher.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.searchlauncher.app.SearchLauncherApp
import com.searchlauncher.app.data.CustomAppNames
import com.searchlauncher.app.data.SearchResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The app a "Rename" menu item asked to rename. The menu closes as soon as it is tapped, so the
 * dialog can't live inside it: one [AppRenameDialogHost] per screen shows it instead, whichever
 * list (results, favorites, the app list) the request came from.
 */
object AppRenameRequests {
  private val _pending = MutableStateFlow<SearchResult.App?>(null)
  val pending = _pending.asStateFlow()

  fun request(app: SearchResult.App) {
    _pending.value = app
  }

  fun clear() {
    _pending.value = null
  }
}

/** Shows [RenameAppDialog] for the app in [AppRenameRequests], if any. */
@Composable
fun AppRenameDialogHost() {
  val app by AppRenameRequests.pending.collectAsState()
  val current = app ?: return
  val context = LocalContext.current
  val searchRepository = remember {
    (context.applicationContext as SearchLauncherApp).searchRepository
  }
  val scope = rememberCoroutineScope()
  val originalName = remember(current.id) { searchRepository.originalAppName(current) }
  RenameAppDialog(
    currentName = current.title,
    originalName = originalName,
    isRenamed = remember(current.id) { CustomAppNames.isRenamed(context, current.id) },
    onDismiss = AppRenameRequests::clear,
    onConfirm = { name ->
      AppRenameRequests.clear()
      scope.launch { searchRepository.renameApp(current, name) }
    },
  )
}

/**
 * Lets the user give an app their own name. [onConfirm] gets the new name, or null to go back to
 * the app's own label ([originalName]); an empty field means the same.
 */
@Composable
fun RenameAppDialog(
  currentName: String,
  originalName: String?,
  isRenamed: Boolean,
  onDismiss: () -> Unit,
  onConfirm: (String?) -> Unit,
) {
  // Selected, so typing replaces it: the usual case is a short new name such as "Mail".
  var name by
    remember(currentName) {
      mutableStateOf(TextFieldValue(currentName, TextRange(0, currentName.length)))
    }
  val focusRequester = remember { FocusRequester() }
  val confirm = { onConfirm(CustomAppNames.clean(name.text)) }

  LaunchedEffect(Unit) { focusRequester.requestFocus() }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Rename app") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { if (it.text.length <= CustomAppNames.MAX_LENGTH) name = it },
          label = { Text("Name") },
          placeholder = originalName?.let { { Text(it) } },
          modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
          singleLine = true,
          keyboardOptions =
            KeyboardOptions(
              capitalization = KeyboardCapitalization.Sentences,
              imeAction = ImeAction.Done,
            ),
          keyboardActions = KeyboardActions(onDone = { confirm() }),
        )
        if (originalName != null) {
          Text(
            text = "Original name: $originalName. Search finds both.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (isRenamed && originalName != null) {
          TextButton(onClick = { onConfirm(null) }) {
            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
            Text("Reset to original name", modifier = Modifier.padding(start = 8.dp))
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = confirm) { Text("Save") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
