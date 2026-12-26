package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.example.ui.components.TvOutlinedTextField
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class TvOutlinedTextFieldTest {

    @get:Rule
    val compose = createComposeRule()

    private var value by mutableStateOf("")
    private lateinit var focusManager: FocusManager

    private fun setForm() {
        compose.setContent {
            focusManager = LocalFocusManager.current
            Column {
                Button(onClick = {}, modifier = Modifier.testTag("before")) { Text("Antes") }
                TvOutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("Nombre") },
                    singleLine = true,
                    modifier = Modifier.testTag("field")
                )
                Button(onClick = {}, modifier = Modifier.testTag("after")) { Text("Después") }
            }
        }
    }

    private fun field() = compose.onNode(hasSetTextAction(), useUnmergedTree = true)

    @Test
    fun `moving focus into the box does not focus the text field`() {
        setForm()

        compose.onNodeWithTag("before").requestFocus()
        compose.waitForIdle()
        compose.runOnIdle { focusManager.moveFocus(FocusDirection.Down) }
        compose.waitForIdle()

        // D-pad lands on the shield: the real text field must stay unfocused,
        // which is what keeps the system keyboard closed.
        field().assertIsNotFocused()
    }

    @Test
    fun `click activates the field and allows typing`() {
        setForm()

        compose.onNodeWithTag("field").performClick()
        compose.waitForIdle()

        field().assertIsFocused()
        field().performTextInput("hola")
        compose.waitForIdle()
        assertEquals("hola", value)
    }

    @Test
    fun `enter activates the focused shield`() {
        setForm()

        compose.onNodeWithTag("before").requestFocus()
        compose.waitForIdle()
        compose.runOnIdle { focusManager.moveFocus(FocusDirection.Down) }
        compose.waitForIdle()
        field().assertIsNotFocused()

        compose.onNodeWithTag("field").performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()

        field().assertIsFocused()
    }

    @Test
    fun `leaving the field requires a new click before focusing again`() {
        setForm()

        compose.onNodeWithTag("field").performClick()
        compose.waitForIdle()
        field().assertIsFocused()

        // Move the focus away and come back with the D-pad: only the shield
        // gets the focus again, never the text field.
        compose.runOnIdle { focusManager.moveFocus(FocusDirection.Down) }
        compose.waitForIdle()
        field().assertIsNotFocused()
        compose.runOnIdle { focusManager.moveFocus(FocusDirection.Up) }
        compose.waitForIdle()
        field().assertIsNotFocused()

        compose.onNodeWithTag("field").performClick()
        compose.waitForIdle()
        field().assertIsFocused()
    }
}
