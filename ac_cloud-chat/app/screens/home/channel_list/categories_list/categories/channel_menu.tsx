// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 long-press on a channel row: its figures, then Mark as read, Mute/Unmute, Copy link, Copy RSS 1, Star, Details
// (action_sheet.tsx).

import Clipboard from '@react-native-clipboard/clipboard';

import {toggleFavoriteChannel} from '@actions/remote/category';
import {markChannelAsRead, toggleMuteChannel} from '@actions/remote/channel';
import {SNACK_BAR_TYPE} from '@constants/snack_bar';
import DatabaseManager from '@database/manager';
import {getMyChannel} from '@queries/servers/channel';
import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';
import {getCurrentTeam} from '@queries/servers/team';
import {showSnackBar} from '@utils/snack_bar';

import {shortName} from '../../../../../products/c3_slack/rows';
import {age} from '../../../../../products/c3_slack/stats';
import {known$} from '../../../../../products/c3_slack/store';
import {BUNDLED_TREE} from '../../../../../products/c3_tree/bundled';
import {channelFeeds, channelGroup, channelUrl} from '../../../../../products/c3_tree/info';
import {PREF_CATEGORY, treeFromPreferences} from '../../../../../products/c3_tree/tree';

import {openActionSheet} from './action_sheet';
import {showChannelDetails} from './channel_details';

import type ChannelModel from '@typings/database/models/servers/channel';
import type {IntlShape} from 'react-intl';

export async function openChannelMenu(serverUrl: string, channel: ChannelModel | Channel, isMuted: boolean, intl: IntlShape, theme: Theme) {
    const database = DatabaseManager.serverDatabases[serverUrl]?.database;
    if (!database) {
        return;
    }
    const prefs = (await queryPreferencesByCategoryAndName(database, PREF_CATEGORY).fetch()).map((p) => ({name: p.name, value: p.value}));
    const team = await getCurrentTeam(database);
    const mine = await getMyChannel(database, channel.id);
    const rss = channelFeeds(prefs, channel.name)[0];
    const tree = treeFromPreferences(prefs) || BUNDLED_TREE;
    const group = tree ? channelGroup(tree, channel.name) : '';
    const stats = known$.value.channels.get(channel.id)?.stats;
    const display = 'displayName' in channel ? channel.displayName : channel.display_name;

    const copy = (value: string) => {
        Clipboard.setString(value);
        showSnackBar({barType: SNACK_BAR_TYPE.LINK_COPIED});
    };

    const items = [
        {
            id: 'mark_read',
            icon: 'check',
            text: intl.formatMessage({id: 'c3_menu.mark_read', defaultMessage: 'Mark as read'}),
            action: () => markChannelAsRead(serverUrl, channel.id, true),
        },
        {
            id: 'mute',
            icon: isMuted ? 'bell-outline' : 'bell-off-outline',
            text: isMuted ? intl.formatMessage({id: 'c3_menu.unmute', defaultMessage: 'Unmute'}) : intl.formatMessage({id: 'c3_menu.mute', defaultMessage: 'Mute'}),
            action: () => toggleMuteChannel(serverUrl, channel.id, true),
        },
        {
            id: 'copy_url',
            icon: 'link-variant',
            text: intl.formatMessage({id: 'c3_menu.copy_link', defaultMessage: 'Copy link'}),
            action: () => copy(channelUrl(serverUrl, team?.name || '', channel.name)),
        },
        ...(rss ? [{
            id: 'copy_rss',
            icon: 'content-copy',
            text: intl.formatMessage({id: 'c3_menu.copy_rss', defaultMessage: 'Copy RSS 1'}),
            action: () => copy(rss),
        }] : []),
        {
            id: 'star',
            icon: 'star-outline',
            text: intl.formatMessage({id: 'c3_menu.star', defaultMessage: 'Star'}),
            action: () => toggleFavoriteChannel(serverUrl, channel.id, true),
        },
        {
            id: 'details',
            icon: 'information-outline',
            text: intl.formatMessage({id: 'c3_menu.details', defaultMessage: 'Details'}),
            action: () => showChannelDetails(channel.id, intl, theme),
        },
    ];

    const feed = rss?.split('/').pop()?.replace(/\.(atom|rss|xml)$/, '');
    openActionSheet(group ? shortName(display) : display, items, theme, {
        tile: '#',
        grid: true,
        subtitle: [group, feed].filter(Boolean).join(' · '),
        stats: [
            [mine ? String(mine.isUnread ? mine.messageCount : 0) : '-', 'unread'],
            [stats ? `${stats.posts24}${stats.capped ? '+' : ''}` : '-', 'posts 24h'],
            [stats ? `${stats.errors24}${stats.capped ? '+' : ''}` : '-', 'errors 24h'],
            [age(mine?.lastPostAt || stats?.lastAt, Date.now()), 'last post'],
        ],
    });
}
