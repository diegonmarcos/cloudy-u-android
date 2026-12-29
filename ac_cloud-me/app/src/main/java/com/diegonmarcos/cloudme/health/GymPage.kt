package com.diegonmarcos.cloudme.health

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudme.CloudMeApiData
import java.time.LocalDate

/** #2471 the Android host of [GymBoard]: the declared standards from assets, bodyweight and logs in the health_user store. */
@Composable
internal fun GymPage(env: HealthEnv) {
    val ctx = LocalContext.current
    val decl = remember { runCatching { GymDecl.parse(CloudMeApiData.text(ctx, GymDecl.FILE)) } }
    val gym = decl.getOrNull() ?: run { HEmpty("The Gym standards are missing from this build: ${decl.exceptionOrNull()?.message}"); return }
    GymBoard(
        gym, env.user.gymBodyweight ?: gym.defaultBodyweight, env.user.gymLogs, LocalDate.now().toString(), System::currentTimeMillis,
        onBodyweight = { kg -> env.update { it.copy(gymBodyweight = kg) } },
        onLogs = { logs -> env.update { it.copy(gymLogs = logs) } },
    )
}
