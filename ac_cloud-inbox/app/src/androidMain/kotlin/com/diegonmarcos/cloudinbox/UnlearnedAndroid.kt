package com.diegonmarcos.cloudinbox

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

/** KeyboardOptions cannot ask for this: the field's own EditorInfo is filled first, then the two flags are added to it. */
@OptIn(ExperimentalComposeUiApi::class)
private val unlearned = PlatformTextInputInterceptor { request, next ->
    next.startInputMethod(object : PlatformTextInputMethodRequest {
        override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
            val connection = request.createInputConnection(outAttributes)
            outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            outAttributes.inputType = outAttributes.inputType or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            return connection
        }
    })
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun Unlearned(content: @Composable () -> Unit) = InterceptPlatformTextInput(unlearned, content)
