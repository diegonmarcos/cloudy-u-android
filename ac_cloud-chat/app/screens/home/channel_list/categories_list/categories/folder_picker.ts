// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2321 "Move to folder": the folders of the channel tree. The choice is the user's own (the cloud_chat/mv.<channel id> preference, kept
// on the server, read by applyTree); the channel is not renamed, and the first row puts it back in its declared folder.

import {savePreference} from '@actions/remote/preference';
import DatabaseManager from '@database/manager';
import {getCurrentUserId} from '@queries/servers/system';

import {PREF_CATEGORY, PREF_MOVE, treePaths, type ChatTree} from '../../../../../products/c3_tree/tree';

import {openActionSheet} from './action_sheet';

import type {IntlShape} from 'react-intl';

export type FolderPicker = {channelId: string; title: string; declared: string; current?: string; starred: boolean};

export function openFolderPicker(serverUrl: string, tree: ChatTree, picker: FolderPicker, intl: IntlShape, theme: Theme) {
    const move = async (nodeId: string) => {
        const database = DatabaseManager.serverDatabases[serverUrl]?.database;
        if (database) {
            const userId = await getCurrentUserId(database);
            await savePreference(serverUrl, [{category: PREF_CATEGORY, name: `${PREF_MOVE}${picker.channelId}`, user_id: userId, value: nodeId}]);
        }
    };
    const declared = picker.declared || intl.formatMessage({id: 'c3_menu.outside_tree', defaultMessage: 'outside the tree'});

    openActionSheet(picker.title, [
        {
            id: 'folder_declared',
            icon: picker.current ? 'refresh' : 'check',
            text: intl.formatMessage({id: 'c3_menu.declared_folder', defaultMessage: 'Declared: {folder}'}, {folder: declared}),
            action: () => move('-'),
        },
        ...treePaths(tree.nodes).map((path) => {
            const node = path[path.length - 1];
            return {
                id: `folder_${node.id}`,
                icon: picker.current === node.id ? 'check' : 'folder-outline',
                text: node.label,
                indent: path.length - 1,
                action: () => move(node.id),
            };
        }),
    ], theme, {
        tile: '▸',
        scroll: true,
        subtitle: picker.starred ? intl.formatMessage({id: 'c3_menu.move_starred', defaultMessage: 'Starred: stays in Favorites until unstarred'}) : intl.formatMessage({id: 'c3_menu.move_folder', defaultMessage: 'Move to folder'}),
    });
}
