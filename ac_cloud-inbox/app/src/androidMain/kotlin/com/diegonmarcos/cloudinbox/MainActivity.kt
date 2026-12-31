package com.diegonmarcos.cloudinbox

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.crash.SafeEncryptedPrefs
import kotlinx.coroutines.MainScope

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        // Literal file names: the fleet configuration manifest declares each one. The session tokens are encrypted at rest.
        val drafts = SharedPreferencesStore(getSharedPreferences("cloud_inbox_drafts", MODE_PRIVATE))
        val accounts = SharedPreferencesStore(SafeEncryptedPrefs.prefs(this, "cloud_inbox_accounts"))
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), AndroidStores({ drafts }, { accounts }))
        FleetPlatform.install(platform)
        val push = FleetPush(applicationContext)
        val signIn = DoorSignIn(applicationContext)
        val keys = OlmDoor(applicationContext, platform.secure("accounts"))
        // One per process: a call goes on when this screen is made again.
        val door = callDoor ?: AndroidCalls(applicationContext).also { callDoor = it }
        val shared = calls ?: Calls(door, MainScope()).also { calls = it }
        PushService.wake = { shared.wake() }
        setContent { AppRoot(platform, null, push, signIn, keys, shared) }
    }

    private companion object {
        var callDoor: AndroidCalls? = null
        var calls: Calls? = null
    }
}
