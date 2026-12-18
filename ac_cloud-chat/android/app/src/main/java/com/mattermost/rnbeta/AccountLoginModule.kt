package com.mattermost.rnbeta

import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.module.annotations.ReactModule

/**
 * #2163 SELF-HEALING SIGN-IN. The Mattermost login the owner filed once in the account vault (credential ids
 * `mattermost.login` and `mattermost.password`, granted to this app by seed version 31) is read back through the account door
 * (AccountClient.credential -> AccountDoor.call: the SuperApp door first, the old Cloud Account door second, AccountDoors.resolve).
 * The JS side (app/init/self_heal.ts) uses it to sign in again when the session or the keychain entry is missing or invalid.
 * Read only; the value is never logged; an absent door, a refusal or an unset credential answers an EMPTY map, never an error.
 */
@ReactModule(name = AccountLoginModule.NAME)
class AccountLoginModule(private val ctx: ReactApplicationContext) : ReactContextBaseJavaModule(ctx) {
    override fun getName(): String = NAME

    @ReactMethod
    fun getLogin(promise: Promise) {
        // AccountClient.credential BLOCKS (a provider call): never on the JS or the UI thread.
        Thread {
            val map = Arguments.createMap()
            try {
                val login = AccountClient.credential(ctx, ID_LOGIN)
                val password = AccountClient.credential(ctx, ID_PASSWORD)
                if (login.present && password.present) {
                    map.putString("loginId", login.value)
                    map.putString("password", password.value)
                }
            } catch (e: Throwable) {
                // an empty map: the JS side resets to the login screen by itself
            }
            promise.resolve(map)
        }.start()
    }

    companion object {
        const val NAME = "CloudAccountLogin"
        const val ID_LOGIN = "mattermost.login"
        const val ID_PASSWORD = "mattermost.password"
    }
}
