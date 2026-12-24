// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 long-press on a folder of the channel tree: the actions on every channel below it.

import {markChannelsRead, setChannelsMuted} from '@actions/remote/category_bulk';

import {openActionSheet} from './action_sheet';

import type {IntlShape} from 'react-intl';

export function openBulkMenu(serverUrl: string, title: string, channelIds: string[], intl: IntlShape, theme: Theme) {
    openActionSheet(title, [
        {
            id: 'mark_read',
            icon: 'check',
            text: intl.formatMessage({id: 'channel_list.category.mark_all_read', defaultMessage: 'Mark all read'}),
            action: () => markChannelsRead(serverUrl, channelIds),
        },
        {
            id: 'all_mute',
            icon: 'bell-off-outline',
            text: intl.formatMessage({id: 'channel_list.category.all_mute', defaultMessage: 'All Mute'}),
            action: () => setChannelsMuted(serverUrl, channelIds, true),
        },
        {
            id: 'all_unmute',
            icon: 'bell-outline',
            text: intl.formatMessage({id: 'channel_list.category.all_unmute', defaultMessage: 'All Unmute'}),
            action: () => setChannelsMuted(serverUrl, channelIds, false),
        },
    ], theme);
}
