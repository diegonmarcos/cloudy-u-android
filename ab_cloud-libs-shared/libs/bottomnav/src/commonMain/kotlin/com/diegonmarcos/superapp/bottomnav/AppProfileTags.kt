package com.diegonmarcos.superapp.bottomnav

/** The test tags of Settings > Profile (#2140), on both targets: AppProfileView (Android) and its browser twin (AccountLaunchWasm.kt). */
public object AppProfileTags {
    public const val ROOT: String = "appprofile:root"
    public const val USER: String = "appprofile:user"
    public const val STATE: String = "appprofile:state"
    public const val SYNCED: String = "appprofile:synced"
    public const val REFRESH: String = "appprofile:refresh"
    public const val OPEN_ACCOUNT: String = "appprofile:open-account"
    public const val CLOSE: String = "appprofile:close"
    public const val SYNC_NOW: String = "appprofile:sync-now"
    public const val SYNC_LINE: String = "appprofile:sync-line"
    public fun card(id: String): String = "appprofile:cred:$id"
    public fun fingerprint(id: String): String = "appprofile:fp:$id"
    public fun state(id: String): String = "appprofile:state:$id"
}
