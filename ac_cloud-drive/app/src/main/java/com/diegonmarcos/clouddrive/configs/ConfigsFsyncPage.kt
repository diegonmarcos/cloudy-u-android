package com.diegonmarcos.clouddrive.configs

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.DriveActions
import com.diegonmarcos.clouddrive.R
import com.diegonmarcos.clouddrive.runtime.RuntimeLists
import com.diegonmarcos.clouddrive.storage.StorageCoordinator
import com.diegonmarcos.clouddrive.sync.AccountLine
import com.diegonmarcos.clouddrive.sync.line
import com.diegonmarcos.clouddrive.ui.IconCatalog

/**
 * #1216 CONFIGS ▸ FSYNC: the servers, APIs and SFTP hosts the folder sync rules can use. The list is the entries of
 * data/drive-connections.json whose kind is one of ui.sync.config_fsync.connection_kinds ([Declarations.fsyncConnectionKinds]),
 * drawn with the row the Cloud volumes use; the account line says whether Cloud Account (which owns the keys and hosts) answers.
 * Nothing is invented here: a kind with no entry shows the empty state.
 */
@Composable
fun ConfigsFsyncPage(storage: StorageCoordinator, actions: DriveActions, modifier: Modifier = Modifier) {
    val kinds = Declarations.fsyncConnectionKinds
    val rows = RuntimeLists.fsyncServers(Declarations.connections, kinds)
    ConfigsFsyncList(
        header = stringResource(R.string.configs_fsync_servers),
        body = stringResource(R.string.configs_fsync_body),
        emptyText = stringResource(R.string.configs_fsync_empty),
        emptyIcon = IconCatalog.vectorOrDefault(Declarations.iconDefault),
        rows = rows.map { it.line() },
        modifier = modifier,
    ) { AccountLine(storage, actions) }
}
