package com.diegonmarcos.cgomniverse.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.cgomniverse.AvatarSpec
import com.diegonmarcos.superapp.cgc.AiAnswer

/** The live 3D scene page (cgc.js): script goes in, its stats() come back. */
internal interface AvatarScene {
    fun run(js: String)
    fun stats(onResult: (String?) -> Unit)
}

/** What the editor asks of the device: backup, the person's own AI key, the AI call. */
internal interface AvatarServices {
    /** Why the AI call cannot be made on this target, said in the panel; null where it can. */
    val aiNeedsPhone: String?
    /** The configuration changed (Android tells its backup). */
    fun changed()
    fun hasKey(slot: String): Boolean
    fun saveKey(slot: String, raw: String): Boolean
    fun clearKey(slot: String)
    suspend fun ask(spec: AvatarSpec, cfg: Map<String, String>, text: String): AiAnswer
}

/** Whether the controls can be drawn over the scene. A browser's frame covers what is drawn over it, so there they sit beside it. */
internal expect val controlsOverScene: Boolean

/** The scene, full size; [onScene] hands out the page once it can be scripted, [onEvent] receives cgc.js's events as JSON. */
@Composable
internal expect fun PlatformAvatarScene(spec: AvatarSpec, bottomCss: () -> Int, onScene: (AvatarScene?) -> Unit, onEvent: (String) -> Unit, modifier: Modifier)

@Composable
internal expect fun rememberAvatarServices(): AvatarServices

/** A card's thumbnail (a PNG under assets/avatar), decoded off the main thread; null while loading or when there is none. */
@Composable
internal expect fun avatarThumb(path: String?): ImageBitmap?
