/*
 * SPDX-FileCopyrightText: 2023-2026 IacobIacob01
 * SPDX-License-Identifier: Apache-2.0
 */

package com.diegonmarcos.mediacenter.feature_node.presentation.albums

import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.diegonmarcos.mediacenter.R
import com.diegonmarcos.mediacenter.core.Constants.Animation.enterAnimation
import com.diegonmarcos.mediacenter.core.Constants.Animation.exitAnimation
import com.diegonmarcos.mediacenter.core.LocalMediaDistributor
import com.diegonmarcos.mediacenter.core.presentation.components.NavigationBackButton
import com.diegonmarcos.mediacenter.feature_node.domain.model.Album
import com.diegonmarcos.mediacenter.feature_node.domain.model.AlbumGroupWithAlbums
import com.diegonmarcos.mediacenter.feature_node.presentation.albums.components.AlbumComponent
import com.diegonmarcos.mediacenter.feature_node.presentation.util.mediaSharedElement
import com.diegonmarcos.mediacenter.feature_node.presentation.util.rememberActivityResult

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AlbumGroupViewScreen(
    groupId: Long,
    onAlbumClick: (Album) -> Unit,
    onAlbumLongClick: (Album) -> Unit,
    onMoveAlbumToTrash: (ActivityResultLauncher<IntentSenderRequest>, Album) -> Unit,
    onIgnoreAlbum: (Album) -> Unit,
    onRemoveFromGroup: (Album) -> Unit,
    onRenameGroup: (AlbumGroupWithAlbums) -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedContentScope: AnimatedContentScope,
) {
    val distributor = LocalMediaDistributor.current
    val albumsState by distributor.albumsFlow.collectAsStateWithLifecycle()

    val group = albumsState.albumGroups.find { it.group.id == groupId }
    val groupAlbums = group?.albums ?: emptyList()

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        topBar = {
            ChromeBarVisibility { TopAppBar(
                title = {
                    Text(
                        text = group?.group?.label ?: "",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    NavigationBackButton()
                },
                actions = {
                    if (group != null) {
                        IconButton(onClick = { onRenameGroup(group) }) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = stringResource(R.string.rename_group)
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            ) }
        }
    ) { innerPaddingValues ->
        with(sharedTransitionScope) {
            LazyVerticalGrid(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(
                    top = innerPaddingValues.calculateTopPadding(),
                    bottom = innerPaddingValues.calculateBottomPadding() + 16.dp + 64.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = groupAlbums,
                    key = { item -> item.toString() }
                ) { item ->
                    val trashResult = rememberActivityResult()
                    AlbumComponent(
                        modifier = Modifier.animateItem(),
                        thumbnailModifier = Modifier
                            .mediaSharedElement(
                                album = item,
                                animatedVisibilityScope = animatedContentScope
                            ),
                        album = item,
                        onItemClick = onAlbumClick,
                        onTogglePinClick = onAlbumLongClick,
                        onMoveAlbumToTrash = {
                            onMoveAlbumToTrash(trashResult, it)
                        },
                        onToggleIgnoreClick = onIgnoreAlbum,
                        onRemoveFromGroup = onRemoveFromGroup,
                    )
                }

                item(
                    span = { GridItemSpan(maxLineSpan) },
                    key = "emptyGroup"
                ) {
                    AnimatedVisibility(
                        visible = groupAlbums.isEmpty(),
                        enter = enterAnimation,
                        exit = exitAnimation
                    ) {
                        Text(
                            text = stringResource(R.string.no_groups),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
    }
}
