// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 #2321 long-press on a channel row: its state and figures, then the actions in groups (action_sheet.tsx): mark as read,
// mute/unmute, star/unstar, move to folder; copy link, copy RSS 1; details, leave.

import Clipboard from '@react-native-clipboard/clipboard';

import {toggleFavoriteChannel} from '@actions/remote/category';
import {markChannelAsRead, toggleMuteChannel} from '@actions/remote/channel';
import {confirmLeaveChannel} from '@components/channel_actions/leave_channel_label/confirm_leave';
import {General} from '@constants';
import {SNACK_BAR_TYPE} from '@constants/snack_bar';
import DatabaseManager from '@database/manager';
import {getIsChannelFavorited} from '@queries/servers/categories';
import {getMyChannel} from '@queries/servers/channel';
import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';
import {getCurrentTeam} from '@queries/servers/team';
import {getCurrentUser} from '@queries/servers/user';
import {isDefaultChannel} from '@utils/channel';
import {showSnackBar} from '@utils/snack_bar';
import {isGuest} from '@utils/user';

import {shortName} from '../../../../../products/c3_slack/rows';
import {age} from '../../../../../products/c3_slack/stats';
import {known$} from '../../../../../products/c3_slack/store';
import {BUNDLED_TREE} from '../../../../../products/c3_tree/bundled';
import {channelFeeds, channelGroup, channelUrl} from '../../../../../products/c3_tree/info';
import {movesFromPreferences, PREF_CATEGORY, treeFromPreferences, treePaths} from '../../../../../products/c3_tree/tree';

import {openActionSheet} from './action_sheet';
import {showChannelDetails} from './channel_details';
import {openFolderPicker} from './folder_picker';

import type ChannelModel from '@typings/database/models/servers/channel';
import type {IntlShape} from 'react-intl';

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const KINDS: Record<string, string> = {O: 'public', P: 'private', D: 'direct message', G: 'group message'};

const day = (at?: number) => (at ? `created ${new Date(at).getDate()} ${MONTHS[new Date(at).getMonth()]}` : '');

export async function openChannelMenu(serverUrl: string, channel: ChannelModel | Channel, isMuted: boolean, intl: IntlShape, theme: Theme) {
    const database = DatabaseManager.serverDatabases[serverUrl]?.database;
    if (!database) {
        return;
    }
    const prefs = (await queryPreferencesByCategoryAndName(database, PREF_CATEGORY).fetch()).map((p) => ({name: p.name, value: p.value}));
    const team = await getCurrentTeam(database);
    const mine = await getMyChannel(database, channel.id);
    const starred = await getIsChannelFavorited(database, team?.id || '', channel.id);
    const user = await getCurrentUser(database);
    const rss = channelFeeds(prefs, channel.name)[0];
    const tree = treeFromPreferences(prefs) || BUNDLED_TREE;
    const declared = tree ? channelGroup(tree, channel.name) : '';
    const current = movesFromPreferences(prefs).get(channel.id);
    const moved = tree && current ? treePaths(tree.nodes).find((p) => p[p.length - 1].id === current) : undefined;
    const group = moved ? moved.map((n) => n.label).join(' › ') : declared;
    const stats = known$.value.channels.get(channel.id)?.stats;
    const display = 'displayName' in channel ? channel.displayName : channel.display_name;
    const createdAt = 'createAt' in channel ? channel.createAt : channel.create_at;
    const title = group ? shortName(display) : display;
    const canLeave = !isDefaultChannel(channel) || Boolean(user && isGuest(user.roles));

    const copy = (value: string) => {
        Clipboard.setString(value);
        showSnackBar({barType: SNACK_BAR_TYPE.LINK_COPIED});
    };

    const leaveText = () => {
        if (channel.type === General.DM_CHANNEL) {
            return intl.formatMessage({id: 'channel_info.close_dm', defaultMessage: 'Close direct message'});
        }
        if (channel.type === General.GM_CHANNEL) {
            return intl.formatMessage({id: 'channel_info.close_gm', defaultMessage: 'Close group message'});
        }
        return intl.formatMessage({id: 'channel_info.leave_channel', defaultMessage: 'Leave channel'});
    };

    const items = [
        {
            id: 'mark_read',
            group: 'state',
            icon: 'check',
            text: intl.formatMessage({id: 'c3_menu.mark_read', defaultMessage: 'Mark as read'}),
            action: () => markChannelAsRead(serverUrl, channel.id, true),
        },
        {
            id: 'mute',
            group: 'state',
            icon: isMuted ? 'bell-outline' : 'bell-off-outline',
            text: isMuted ? intl.formatMessage({id: 'c3_menu.unmute', defaultMessage: 'Unmute'}) : intl.formatMessage({id: 'c3_menu.mute', defaultMessage: 'Mute'}),
            action: () => toggleMuteChannel(serverUrl, channel.id, true),
        },
        {
            id: 'star',
            group: 'state',
            icon: starred ? 'star' : 'star-outline',
            text: starred ? intl.formatMessage({id: 'c3_menu.unstar', defaultMessage: 'Unstar'}) : intl.formatMessage({id: 'c3_menu.star', defaultMessage: 'Star'}),
            action: () => toggleFavoriteChannel(serverUrl, channel.id, true),
        },
        ...(tree ? [{
            id: 'move_folder',
            group: 'state',
            icon: 'folder-outline',
            text: intl.formatMessage({id: 'c3_menu.move_folder', defaultMessage: 'Move to folder'}),
            action: () => openFolderPicker(serverUrl, tree, {channelId: channel.id, title, declared, current: moved ? current : undefined, starred}, intl, theme),
        }] : []),
        {
            id: 'copy_url',
            group: 'links',
            icon: 'link-variant',
            text: intl.formatMessage({id: 'c3_menu.copy_link', defaultMessage: 'Copy link'}),
            action: () => copy(channelUrl(serverUrl, team?.name || '', channel.name)),
        },
        ...(rss ? [{
            id: 'copy_rss',
            group: 'links',
            icon: 'content-copy',
            text: intl.formatMessage({id: 'c3_menu.copy_rss', defaultMessage: 'Copy RSS 1'}),
            action: () => copy(rss),
        }] : []),
        {
            id: 'details',
            group: 'channel',
            icon: 'information-outline',
            text: intl.formatMessage({id: 'c3_menu.details', defaultMessage: 'Details'}),
            action: () => showChannelDetails(channel.id, intl, theme),
        },
        ...(canLeave ? [{
            id: 'leave',
            group: 'channel',
            icon: 'exit-to-app',
            destructive: true,
            text: leaveText(),
            action: () => confirmLeaveChannel(intl, serverUrl, channel.id, channel.type, display, () => null),
        }] : []),
    ];

    const feed = rss?.split('/').pop()?.replace(/\.(atom|rss|xml)$/, '');
    openActionSheet(title, items, theme, {
        tile: '#',
        grid: true,
        subtitle: [group, feed, day(createdAt)].filter(Boolean).join(' · '),
        state: [
            KINDS[channel.type],
            mine?.isUnread ? 'unread' : 'read',
            isMuted ? 'muted' : 'notifications on',
            starred ? 'starred' : '',
            moved ? 'moved' : '',
        ].filter(Boolean),
        stats: [
            [mine ? String(mine.isUnread ? mine.messageCount : 0) : '-', 'unread'],
            [stats ? `${stats.posts24}${stats.capped ? '+' : ''}` : '-', 'posts 24h'],
            [stats ? `${stats.errors24}${stats.capped ? '+' : ''}` : '-', 'errors 24h'],
            [age(mine?.lastPostAt || stats?.lastAt, Date.now()), 'last post'],
        ],
    });
}
