package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/**
 * Same as Material3's [OutlinedTextField] but the soft keyboard is deferred
 * until the user really clicks the field.
 *
 * With a remote/D-pad (and with touch), Compose's text field starts its input
 * session as soon as it gains focus, which makes the system keyboard pop up
 * while just moving through the form. Here the text field can only be focused
 * after an explicit OK/Enter/tap on the field:
 *
 *  - While inactive, a transparent focusable shield covers the field. D-pad
 *    focus lands on the shield (drawn with the focused border) and the field
 *    itself is marked `canFocus = false`, so nothing asks for the keyboard.
 *  - Clicking with the remote (center/Enter) or tapping with touch activates
 *    the field: the real text field takes the focus and the keyboard opens.
 *  - When the field loses focus (navigating away, closing the search bar...)
 *    it goes back to inactive, so the keyboard only opens on the next click.
 *
 * All arguments are forwarded unchanged to [OutlinedTextField], so call sites
 * only need to replace the composable name.
 */
@Composable
fun TvOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
    // Optional requester owned by the screen (e.g. to focus the field when a
    // search bar is reopened). It targets the shield, i.e. focus without
    // opening the keyboard.
    focusRequester: FocusRequester? = null
) {
    val fieldFocusRequester = remember { FocusRequester() }
    val shieldInteraction = remember { MutableInteractionSource() }
    // True once the user clicked the field: only then it may take focus and
    // show the keyboard.
    var activated by remember { mutableStateOf(false) }
    var shieldFocused by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }

    LaunchedEffect(activated) {
        if (activated) {
            runCatching { fieldFocusRequester.requestFocus() }
            // Safety net: if the focus request did not land (field removed or
            // disabled mid-flight) bring the shield back instead of leaving a
            // field that can neither be focused nor clicked.
            withFrameNanos { }
            if (!fieldFocused) activated = false
        }
    }
    LaunchedEffect(fieldFocused) {
        // Moving the focus away (D-pad to another item, closing the keyboard
        // and leaving the field...) requires a new click to reopen it.
        if (!fieldFocused) activated = false
    }

    Box(modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle,
            label = label,
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            prefix = prefix,
            suffix = suffix,
            supportingText = supportingText,
            isError = isError,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            interactionSource = interactionSource,
            shape = shape,
            colors = colors,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(fieldFocusRequester)
                // Inactive field: not reachable by the focus system, so the
                // input session (and the system keyboard) is never started.
                .focusProperties { canFocus = activated }
                .onFocusChanged { fieldFocused = it.isFocused }
        )

        if (!activated) {
            // Transparent shield over the whole field. It is the only D-pad
            // target until the user clicks; disabled fields get no shield.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (focusRequester != null) Modifier.focusRequester(focusRequester)
                        else Modifier
                    )
                    .onFocusChanged { shieldFocused = it.isFocused }
                    .then(
                        if (enabled) {
                            Modifier
                                .clip(shape)
                                .clickable(
                                    interactionSource = shieldInteraction,
                                    indication = null,
                                    onClick = { activated = true }
                                )
                        } else {
                            Modifier
                        }
                    )
                    .then(
                        if (shieldFocused) {
                            Modifier.border(
                                width = 2.dp,
                                // Same colour the field uses for its focused
                                // border (Material3 exposes it as the
                                // "indicator" colour of the text field).
                                color = colors.focusedIndicatorColor,
                                shape = shape
                            )
                        } else {
                            Modifier
                        }
                    )
            )
        }
    }
}
