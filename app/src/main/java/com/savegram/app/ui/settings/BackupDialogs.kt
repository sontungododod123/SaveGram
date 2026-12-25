package com.savegram.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.savegram.app.R
import com.savegram.app.data.Backup

/** Asks whether the logins go into the backup as well, and for the password they are locked with. [onDone] gets null when they stay out. */
@Composable
internal fun BackupDialog(onClose: () -> Unit, onDone: (password: String?) -> Unit) {
    var withAccounts by remember { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.backup)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth().toggleable(withAccounts, role = Role.Switch) { withAccounts = it },
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.backup_accounts), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(withAccounts, null)
                }
                if (withAccounts) {
                    Text(stringResource(R.string.backup_accounts_hint), style = MaterialTheme.typography.bodyMedium)
                    val short = password.isNotEmpty() && password.length < Backup.MIN_PASSWORD
                    Password(password, { password = it }, R.string.backup_password, stringResource(R.string.backup_password_hint, Backup.MIN_PASSWORD), short)
                    val differs = again.isNotEmpty() && again != password
                    Password(again, { again = it }, R.string.backup_password_again, if (differs) stringResource(R.string.backup_password_differs) else null, differs)
                }
            }
        },
        confirmButton = {
            TextButton({ onDone(password.takeIf { withAccounts }) }, enabled = !withAccounts || (password.length >= Backup.MIN_PASSWORD && password == again)) {
                Text(stringResource(R.string.backup_go))
            }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Asks for the password of the logins in a backup. [onDone] gets null when they are to be left out. */
@Composable
internal fun RestoreDialog(wrong: Boolean, onClose: () -> Unit, onDone: (password: String?) -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.restore_accounts)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.restore_accounts_hint))
                val stillWrong = wrong && password.isEmpty()
                Password(password, { password = it }, R.string.backup_password, if (stillWrong) stringResource(R.string.restore_wrong) else null, stillWrong)
            }
        },
        confirmButton = { TextButton({ onDone(password) }, enabled = password.isNotEmpty()) { Text(stringResource(R.string.restore_go)) } },
        dismissButton = { TextButton({ onDone(null) }) { Text(stringResource(R.string.restore_skip)) } },
    )
}

@Composable
private fun Password(value: String, onChange: (String) -> Unit, label: Int, hint: String?, error: Boolean) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, singleLine = true, isError = error,
        supportingText = hint?.let { { Text(it) } },
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton({ shown = !shown }) {
                Icon(if (shown) Icons.Default.VisibilityOff else Icons.Default.Visibility, stringResource(if (shown) R.string.password_hide else R.string.password_show))
            }
        },
    )
}
