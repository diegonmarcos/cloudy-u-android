package com.diegonmarcos.cloudme

/**
 * #2490 the fragments whose rows are read behind the owner's sign-in (the vault and the private repositories), with what each reads.
 * The browser has no Cloud Me sign-in yet (#2494), so their pages show the signed-out state: nothing private is packed into the page.
 */
internal val SIGNED_OUT_FRAGMENTS: Map<String, String> = mapOf(
    "account_page" to "your account records in the vault",
    "account_ui" to "your cards, identity records and autofill entries in the vault",
    "secrets" to "your keys, tokens and certificates in the vault",
    "connect_keys" to "your connection keys in the vault",
    "connect_repos" to "your connected repositories",
    "repo_folders" to "folders of your private repositories",
    "folder_tree" to "the RoadMaps folders of a private repository",
    "vault_state" to "this row's folders in your notes vault",
    "files" to "your wallet records (pay cards, identity documents, contact cards and event passes)",
    "memory" to "the Agents Memory entries, ledger and review queue on am-api, with the fleet's bearer",
    "iddd" to "your pay cards and autofill pack in the vault",
)
