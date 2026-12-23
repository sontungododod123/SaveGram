package com.savegram.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.savegram.app.R
import com.savegram.app.domain.Plan
import com.savegram.app.domain.bytes
import com.savegram.app.domain.files
import com.savegram.app.domain.model.ErrorKind

/**
 * Asks before anything starts. [onConfirm] is told whether files that were deleted from the phone are wanted again. [problem] is why there may be more than
 * what was found.
 */
@Composable
fun ConfirmPlan(plan: Plan, onClose: () -> Unit, problem: ErrorKind? = null, onConfirm: (again: Boolean) -> Unit) {
    val context = LocalContext.current
    var again by remember(plan) { mutableStateOf(false) }
    val chosen = remember(plan, again) { if (again) plan.requests + plan.again else plan.requests }
    val count = chosen.files
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.confirm_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (problem != null) Text(stringResource(R.string.plan_incomplete) + " " + stringResource(problem.text), color = MaterialTheme.colorScheme.error)
                if (count > 0 || problem == null) Text(
                    if (count == 0) stringResource(R.string.confirm_nothing)
                    else pluralStringResource(R.plurals.confirm_text, count, count, context.size(chosen.bytes)),
                )
                if (plan.again.isNotEmpty()) {
                    val gone = plan.again.files
                    Row(
                        // The box has air around it; its edge belongs under the text above.
                        Modifier.fillMaxWidth().offset(x = (-12).dp).heightIn(min = 48.dp).toggleable(again, role = Role.Checkbox) { again = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(again, null, Modifier.padding(12.dp))
                        Text(pluralStringResource(R.plurals.confirm_again, gone, gone))
                    }
                }
            }
        },
        confirmButton = {
            if (count > 0) TextButton({ onConfirm(again) }) { Text(stringResource(R.string.download)) }
            else TextButton(onClose) { Text(stringResource(R.string.close)) }
        },
        dismissButton = { if (count > 0) TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Says that there is something new, in a colour that nothing else has, and what can be done with it. */
@Composable
fun NewsBar(text: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) = Surface(
    modifier.fillMaxWidth(), shape = CircleShape,
    color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
) {
    Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
        TextButton(onAction, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onTertiaryContainer)) {
            Text(action, style = MaterialTheme.typography.titleSmall)
        }
    }
}
