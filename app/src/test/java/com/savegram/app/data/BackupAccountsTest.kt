package com.savegram.app.data

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import com.savegram.app.R
import com.savegram.app.data.account.StoredAccount
import com.savegram.app.data.account.missingIn
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.ui.settings.BackupDialog
import com.savegram.app.ui.settings.RestoreDialog
import com.savegram.app.ui.theme.SaveGramTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Without the usual size of the screen: with it, any text field in a dialog keeps the test from coming to rest.
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi")
class BackupAccountsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun text(id: Int) = compose.activity.getString(id)

    private fun show(content: @Composable () -> Unit) = compose.setContent { SaveGramTheme(ThemeMode.LIGHT, content = content) }
    private fun account(platform: Platform, id: String, name: String, active: Boolean) = StoredAccount(platform, id, name, "sessionid=$id", active)

    @Test fun whoIsLoggedInAlreadyStays() {
        val here = listOf(account(Platform.TIKTOK, "new", "demo", true))
        val saved = listOf(
            account(Platform.TIKTOK, "old", "demo", true), account(Platform.TIKTOK, "2", "second", true),
            account(Platform.INSTAGRAM, "3", "third", true), account(Platform.INSTAGRAM, "4", "fourth", false),
        )
        assertEquals(listOf("second" to false, "third" to true, "fourth" to false), saved.missingIn(here).map { it.username to it.active })
    }

    @Test fun thePasswordHasToBeLongAndTypedTwice() {
        val done = mutableListOf<String?>()
        show { BackupDialog({}) { done += it } }
        val go = compose.onNode(hasText(text(R.string.backup_go)))
        fun type(label: Int, words: String) {
            compose.onNode(hasSetTextAction() and hasText(text(label))).performSemanticsAction(SemanticsActions.InsertTextAtCursor) { it(AnnotatedString(words)) }
        }
        type(R.string.backup_password, "short")
        type(R.string.backup_password_again, "short")
        go.assertIsNotEnabled()
        type(R.string.backup_password, "er")
        compose.onNode(hasText(text(R.string.backup_password_differs))).assertExists()
        type(R.string.backup_password, "12")
        type(R.string.backup_password_again, "er12")
        go.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText(text(R.string.backup_accounts))).performSemanticsAction(SemanticsActions.OnClick)
        go.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("without the logins there is no password", null, done.last())
        assertEquals(9, done.first()!!.length)
    }

    @Test fun aWrongPasswordIsSaidAndLoginsCanBeSkipped() {
        val done = mutableListOf<String?>()
        show { RestoreDialog(wrong = true, {}) { done += it } }
        compose.onNode(hasText(text(R.string.restore_wrong))).assertExists()
        compose.onNode(hasText(text(R.string.restore_go))).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.InsertTextAtCursor) { it(AnnotatedString("secret")) }
        compose.onNode(hasText(text(R.string.restore_go))).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText(text(R.string.restore_skip))).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("secret", null), done)
    }
}
