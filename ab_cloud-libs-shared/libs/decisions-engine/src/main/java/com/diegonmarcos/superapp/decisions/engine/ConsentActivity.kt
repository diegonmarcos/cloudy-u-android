package com.diegonmarcos.superapp.decisions.engine

import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.decisions.core.ConsentRow
import org.json.JSONObject

/**
 * #2476 THE CONSENT SCREEN: the first-use prompt and the setting of every use that sends something only when the user says so
 * (pictures of a page or a photo, mail, git). It lives here, in the process that holds the consent book, so no app can grant
 * itself anything: an app can only open it ({package}.CONSENT, extras `use` and `app` put that row first) and the switch is the
 * user's own tap. Off until tapped; turning it off stops the next call. Touches through an overlay are ignored.
 */
class ConsentActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.findViewById<View>(android.R.id.content).filterTouchesWhenObscured = true
        val holder = EngineHolder.holder(this)
        val first = intent?.getStringExtra(EXTRA_USE) to intent?.getStringExtra(EXTRA_APP)
        val rows = holder?.rows.orEmpty().sortedBy { if (it.use.name == first.first && it.app == first.second) 0 else if (it.use.name == first.first) 1 else 2 }
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("AI consent", style = MaterialTheme.typography.headlineSmall)
                        Text("Nothing below leaves the phone until you allow it. Allowed, it goes to the AI provider each time the app uses it.",
                            style = MaterialTheme.typography.bodyMedium)
                        if (holder == null) Text("The engine's declaration did not load: nothing is allowed. Try again with a network.")
                        for (r in rows) ConsentSwitch(r, holder!!.consent.granted(r.app, r.use)) { on ->
                            holder.consent.set(r.app, r.use.name, on)
                            holder.journal.record(holder.self, r.use.name, "consent", JSONObject().put("for", r.app).put("granted", on))
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_USE = "use"
        const val EXTRA_APP = "app"
    }
}

/** What the user is allowing, from the use's declared content. */
private fun sends(content: String): String = when (content) {
    "image" -> "Sends a picture (the page or the photo)"
    "mail" -> "Sends mail content"
    "git" -> "Sends repository content"
    else -> "Sends text"
}

@Composable
private fun ConsentSwitch(r: ConsentRow, granted: Boolean, set: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(granted) }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(r.use.name.replace('_', ' '), style = MaterialTheme.typography.titleMedium)
                Text(sends(r.use.content), style = MaterialTheme.typography.bodyMedium)
                Text(r.app, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = on, onCheckedChange = { on = it; set(it) })
        }
    }
}
