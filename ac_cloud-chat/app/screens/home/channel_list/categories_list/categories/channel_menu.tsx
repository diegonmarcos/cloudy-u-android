// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 long-press on a channel row: Mark all read, Mute/Unmute, Copy URL, Copy RSS 1. A bottom sheet, because an Android
// alert holds three buttons at most.

import Clipboard from '@react-native-clipboard/clipboard';
import React from 'react';
import {View} from 'react-native';

import {markChannelAsRead, toggleMuteChannel} from '@actions/remote/channel';
import SlideUpPanelItem, {ITEM_HEIGHT} from '@components/slide_up_panel_item';
import {SNACK_BAR_TYPE} from '@constants/snack_bar';
import DatabaseManager from '@database/manager';
import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';
import {getCurrentTeam} from '@queries/servers/team';
import {bottomSheet, dismissBottomSheet} from '@screens/navigation';
import {bottomSheetSnapPoint} from '@utils/helpers';
import {showSnackBar} from '@utils/snack_bar';

import {channelFeeds, channelUrl} from '../../../../../products/c3_tree/info';
import {PREF_CATEGORY} from '../../../../../products/c3_tree/tree';

import type ChannelModel from '@typings/database/models/servers/channel';
import type {IntlShape} from 'react-intl';

export async function openChannelMenu(serverUrl: string, channel: ChannelModel | Channel, isMuted: boolean, intl: IntlShape, theme: Theme) {
    const database = DatabaseManager.serverDatabases[serverUrl]?.database;
    if (!database) {
        return;
    }
    const prefs = await queryPreferencesByCategoryAndName(database, PREF_CATEGORY).fetch();
    const team = await getCurrentTeam(database);
    const rss = channelFeeds(prefs.map((p) => ({name: p.name, value: p.value})), channel.name)[0];

    const run = async (action: () => void) => {
        await dismissBottomSheet();
        action();
    };
    const copy = (value: string) => {
        Clipboard.setString(value);
        showSnackBar({barType: SNACK_BAR_TYPE.LINK_COPIED});
    };

    const items = [
        {
            id: 'mark_read',
            icon: 'check',
            text: intl.formatMessage({id: 'channel_list.category.mark_all_read', defaultMessage: 'Mark all read'}),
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
            text: intl.formatMessage({id: 'c3_menu.copy_url', defaultMessage: 'Copy URL'}),
            action: () => copy(channelUrl(serverUrl, team?.name || '', channel.name)),
        },
        ...(rss ? [{
            id: 'copy_rss',
            icon: 'content-copy',
            text: intl.formatMessage({id: 'c3_menu.copy_rss', defaultMessage: 'Copy RSS 1'}),
            action: () => copy(rss),
        }] : []),
    ];

    const renderContent = () => (
        <View testID='channel_menu'>
            {items.map((item) => (
                <SlideUpPanelItem
                    key={item.id}
                    leftIcon={item.icon}
                    onPress={() => run(item.action)}
                    testID={`channel_menu.${item.id}`}
                    text={item.text}
                />
            ))}
        </View>
    );

    bottomSheet({
        closeButtonId: 'close-channel-menu',
        renderContent,
        snapPoints: [1, bottomSheetSnapPoint(items.length + 1, ITEM_HEIGHT)],
        title: 'displayName' in channel ? channel.displayName : channel.display_name,
        theme,
    });
}
