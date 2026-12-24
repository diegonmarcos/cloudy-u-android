// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 long-press on a folder of the channel tree: its rolled-up figures and the actions on every channel below it.

import {markChannelsRead, setChannelsMuted} from '@actions/remote/category_bulk';

import {openActionSheet} from './action_sheet';

import type {FolderData} from '../../../../../products/c3_slack/rows';
import type {IntlShape} from 'react-intl';

export type FolderMenu = {path: string; stats?: FolderData; collapseAll: () => void; toggleSort: () => void; toggleErrors: () => void};

export function openBulkMenu(serverUrl: string, title: string, channelIds: string[], intl: IntlShape, theme: Theme, folder: FolderMenu) {
    const s = folder.stats;
    openActionSheet(title, [
        {
            id: 'mark_read',
            icon: 'check',
            text: intl.formatMessage({id: 'c3_menu.folder_read', defaultMessage: 'Mark folder read'}),
            action: () => markChannelsRead(serverUrl, channelIds),
        },
        {
            id: 'all_mute',
            icon: 'bell-off-outline',
            text: intl.formatMessage({id: 'c3_menu.mute_all', defaultMessage: 'Mute all'}),
            action: () => setChannelsMuted(serverUrl, channelIds, true),
        },
        {
            id: 'all_unmute',
            icon: 'bell-outline',
            text: intl.formatMessage({id: 'c3_menu.unmute_all', defaultMessage: 'Unmute all'}),
            action: () => setChannelsMuted(serverUrl, channelIds, false),
        },
        {
            id: 'collapse_all',
            icon: 'chevron-down',
            text: intl.formatMessage({id: 'c3_menu.collapse_all', defaultMessage: 'Collapse all'}),
            action: folder.collapseAll,
        },
        {
            id: 'sort',
            icon: 'sort-alphabetical-ascending',
            text: s?.byActivity ? intl.formatMessage({id: 'c3_menu.sort_name', defaultMessage: 'Sort: name'}) : intl.formatMessage({id: 'c3_menu.sort_activity', defaultMessage: 'Sort: activity'}),
            action: folder.toggleSort,
        },
        {
            id: 'errors_only',
            icon: 'alert-outline',
            text: s?.errorsOnly ? intl.formatMessage({id: 'c3_menu.all_channels', defaultMessage: 'All channels'}) : intl.formatMessage({id: 'c3_menu.errors_only', defaultMessage: 'Errors only'}),
            action: folder.toggleErrors,
        },
    ], theme, {
        tile: '▸',
        grid: true,
        subtitle: `${folder.path || title} · ${channelIds.length} channels · ${s?.muted ?? 0} muted`,
        stats: [
            [String(s?.unread ?? '-'), 'unread'],
            [String(s?.mentions ?? '-'), '@'],
            [String(s?.errors24 ?? '-'), 'errors 24h'],
            [s?.age || '-', 'last post'],
        ],
    });
}
