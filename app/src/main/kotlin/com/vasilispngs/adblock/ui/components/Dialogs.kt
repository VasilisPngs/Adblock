package com.vasilispngs.adblock.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ScrimDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.isCrossWindowBlurEnabled
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.vpn.dohUrl
import com.vasilispngs.adblock.vpn.maskDohUrl

private val DialogBlurRadius = 15.dp
private const val BLURRED_SCRIM_ALPHA = 0.2f

@Composable
internal fun dialogProperties(): DialogProperties = DialogProperties(
    blurBehindRadius = DialogBlurRadius,
    scrimAlpha = if (LocalWindowInfo.current.isCrossWindowBlurEnabled) BLURRED_SCRIM_ALPHA else ScrimDefaults.color.alpha
)

@Composable
internal fun DialogInitialFocus(
    focus: FocusRequester,
    parentInputMode: InputMode,
    television: Boolean,
    alwaysFocus: Boolean = false
) {
    val dialogInput = LocalInputModeManager.current
    val windowInfo = LocalWindowInfo.current
    val shouldFocus = alwaysFocus ||
        television ||
        parentInputMode == InputMode.Keyboard ||
        dialogInput.inputMode == InputMode.Keyboard
    LaunchedEffect(shouldFocus) {
        if (shouldFocus) focus.requestFocusSafely()
    }
    var focusedOnWindow by remember { mutableStateOf(false) }
    LaunchedEffect(windowInfo.isWindowFocused, shouldFocus) {
        if (shouldFocus && windowInfo.isWindowFocused && !focusedOnWindow) {
            focusedOnWindow = true
            focus.requestFocusSafely()
        }
    }
}

@Composable
internal fun ThemeDialog(
    current: ThemeMode,
    television: Boolean,
    onDismiss: () -> Unit,
    onSelect: (ThemeMode) -> Unit
) {
    val parentInput = LocalInputModeManager.current.inputMode
    val focus = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val colors = ListItemDefaults.colors(
        containerColor = Color.Transparent,
        selectedContainerColor = Color.Transparent,
        selectedContentColor = MaterialTheme.colorScheme.onSurface,
        selectedLeadingContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val rowPadding = PaddingValues(
        horizontal = if (television) SmallSpacing else 0.dp,
        vertical = ListItemDefaults.ContentPadding.calculateTopPadding()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.tvFocusScale(enabled = television, focusedScale = TV_BUTTON_FOCUS_SCALE)
            ) {
                Text(text = stringResource(R.string.ok))
            }
            DialogInitialFocus(focus = focus, parentInputMode = parentInput, television = television)
        },
        title = { Text(text = stringResource(R.string.theme)) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(scrollState, enabled = scrollState.canScrollForward || scrollState.canScrollBackward)
                    .selectableGroup()
            ) {
                ThemeMode.entries.forEach { mode ->
                    val selected = mode == current
                    ListItem(
                        selected = selected,
                        onClick = { onSelect(mode) },
                        colors = colors,
                        contentPadding = rowPadding,
                        modifier = Modifier
                            .then(if (selected) Modifier.focusRequester(focus) else Modifier)
                            .tvFocusScale(enabled = television),
                        leadingContent = { RadioButton(selected = selected, onClick = null) }
                    ) {
                        Text(text = stringResource(mode.labelRes))
                    }
                }
            }
        },
        properties = dialogProperties()
    )
}

@Composable
internal fun ConfirmUrlDialog(
    url: String,
    television: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val parentInput = LocalInputModeManager.current.inputMode
    val focus = remember { FocusRequester() }
    val masked = remember(url) { maskDohUrl(url) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = onSave,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .focusRequester(focus)
                    .tvFocusScale(enabled = television, focusedScale = TV_BUTTON_FOCUS_SCALE)
            ) {
                Text(text = stringResource(R.string.save))
            }
            DialogInitialFocus(focus = focus, parentInputMode = parentInput, television = television)
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.tvFocusScale(enabled = television, focusedScale = TV_BUTTON_FOCUS_SCALE)
            ) {
                Text(text = stringResource(R.string.cancel))
            }
        },
        title = { Text(text = stringResource(R.string.server_url)) },
        text = { Text(text = masked) },
        properties = dialogProperties()
    )
}

@Composable
internal fun UrlDialog(
    current: String,
    television: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val parentInput = LocalInputModeManager.current.inputMode
    val state = rememberTextFieldState()
    val url = dohUrl(state.text.toString())
    val focus = remember { FocusRequester() }
    val maskedCurrent = remember(current) { current.takeIf { it.isNotEmpty() }?.let(::maskDohUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { url?.let(onSave) },
                enabled = url != null,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.tvFocusScale(enabled = television, focusedScale = TV_BUTTON_FOCUS_SCALE)
            ) {
                Text(text = stringResource(R.string.save))
            }
            DialogInitialFocus(
                focus = focus,
                parentInputMode = parentInput,
                television = television,
                alwaysFocus = true
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.tvFocusScale(enabled = television, focusedScale = TV_BUTTON_FOCUS_SCALE)
            ) {
                Text(text = stringResource(R.string.cancel))
            }
        },
        title = { Text(text = stringResource(R.string.server_url)) },
        text = {
            val invalid = state.text.isNotBlank() && url == null
            Column(verticalArrangement = Arrangement.spacedBy(ContentMargin)) {
                if (maskedCurrent != null) {
                    Text(text = maskedCurrent)
                }
                OutlinedTextField(
                    state = state,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                    shape = OutlinedTextFieldDefaults.roundedShape,
                    colors = OutlinedTextFieldDefaults.tonalColors(),
                    labelPosition = TextFieldLabelPosition.Inside(),
                    label = {
                        Text(
                            text = stringResource(
                                if (maskedCurrent != null) R.string.server_url_new_label else R.string.server_url_label
                            )
                        )
                    },
                    placeholder = { Text(text = stringResource(R.string.server_url_placeholder)) },
                    supportingText = if (invalid) {
                        { Text(text = stringResource(R.string.server_url_invalid)) }
                    } else {
                        null
                    },
                    isError = invalid,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                        showKeyboardOnFocus = !television
                    ),
                    onKeyboardAction = { url?.let(onSave) },
                    lineLimits = TextFieldLineLimits.SingleLine
                )
            }
        },
        properties = dialogProperties()
    )
}
