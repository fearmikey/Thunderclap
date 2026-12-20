package com.fearmikey.thunderclap.ui.drill

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.window.DialogProperties
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.Drill
import com.fearmikey.thunderclap.core.ParInput
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.ui.theme.Tc

/**
 * Par time editor: the field opens focused with the value selected, so typing replaces it; Done on the
 * keyboard saves. Tapping outside doesn't close it (that silently dropped a typed par); Cancel and Back do.
 */
@Composable
fun ParDialog(
    title: String,
    initialMs: Long?,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit,
    removeLabel: String? = null,
    onRemove: () -> Unit = {},
) {
    val start = initialMs?.let(TimeFormat::seconds).orEmpty()
    var field by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val ms = ParInput.parse(field.text)
    val valid = ms != null
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it.copy(text = it.text.take(7)) },
                singleLine = true,
                label = { Text(stringResource(R.string.par_edit_hint)) },
                isError = field.text.isNotEmpty() && !valid,
                supportingText = { if (field.text.isNotEmpty() && !valid) Text(stringResource(R.string.par_invalid)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (ms != null) onSave(ms) }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton({ if (ms != null) onSave(ms) }, enabled = valid) { Text(stringResource(R.string.action_save)) } },
        dismissButton = {
            Row {
                if (removeLabel != null) TextButton(onRemove) { Text(removeLabel, color = Tc.Bad) }
                TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
        properties = DialogProperties(dismissOnClickOutside = false),
        containerColor = Tc.Surface2,
    )
}

/** Quick par editor for a whole drill (GO screen, drill cards, timer screen): edits the drill's last par. */
@Composable
fun QuickParDialog(drill: Drill, onDismiss: () -> Unit, onSet: (Long?) -> Unit) {
    val par = drill.parTimesMs.lastOrNull()
    ParDialog(
        title = stringResource(R.string.par_quick_title, drill.name),
        initialMs = par,
        onDismiss = onDismiss,
        onSave = { onSet(it); onDismiss() },
        removeLabel = if (par != null) stringResource(R.string.par_quick_none) else null,
        onRemove = { onSet(null); onDismiss() },
    )
}
