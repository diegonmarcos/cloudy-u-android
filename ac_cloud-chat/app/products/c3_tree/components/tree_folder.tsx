// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2215 one folder of the channel tree in the sidebar: indented by its depth (up to the budget, then its breadcrumb), collapsible by tap
// (the collapsed folders are the user's cloud_chat/tree_collapsed preference, so every device of the user sees the same tree), and
// carrying the roll-up of everything below it: an unread folder reads bright and shows its unread message count, its mentions are
// summed in a badge. #2243 a long press opens the folder's menu (mark all read, mute, unmute).

import React, {useCallback} from 'react';
import {useIntl} from 'react-intl';
import {Text, TouchableOpacity, View} from 'react-native';

import {savePreference} from '@actions/remote/preference';
import CompassIcon from '@components/compass_icon';
import {useServerUrl} from '@context/server';
import {useTheme} from '@context/theme';
import {openBulkMenu} from '@screens/home/channel_list/categories_list/categories/bulk_menu';
import {changeOpacity, makeStyleSheetFromTheme} from '@utils/theme';
import {typography} from '@utils/typography';

import {PREF_CATEGORY, PREF_COLLAPSED, toggledCollapsed} from '../tree';

export const FOLDER_ROW_HEIGHT = 36;
export const INDENT_PX = 14;

type Props = {
    nodeId: string;
    label: string;
    breadcrumb: string;
    indent: number;
    collapsed: boolean;
    unread: boolean;
    mentions: number;
    count: number;
    unreadCount: number;
    channelIds: string[];
    collapsedIds: string[];
    currentUserId: string;
};

const getStyleSheet = makeStyleSheetFromTheme((theme: Theme) => ({
    container: {
        height: FOLDER_ROW_HEIGHT,
        flexDirection: 'row',
        alignItems: 'center',
        paddingRight: 16,
    },
    chevron: {
        color: changeOpacity(theme.sidebarText, 0.64),
        width: 20,
        height: 20,
        marginRight: 2,
    },
    folder: {
        color: changeOpacity(theme.sidebarText, 0.64),
        marginRight: 6,
    },
    label: {
        flexShrink: 1,
        color: changeOpacity(theme.sidebarText, 0.64),
        textTransform: 'uppercase',
        ...typography('Heading', 75),
    },
    unread: {
        color: theme.sidebarUnreadText,
    },
    filler: {
        flex: 1,
    },
    unreadCount: {
        color: theme.sidebarUnreadText,
        marginLeft: 6,
        ...typography('Body', 75, 'SemiBold'),
    },
    count: {
        color: changeOpacity(theme.sidebarText, 0.48),
        marginLeft: 6,
        ...typography('Body', 75),
    },
    badge: {
        minWidth: 20,
        height: 20,
        borderRadius: 10,
        paddingHorizontal: 5,
        marginLeft: 6,
        alignItems: 'center',
        justifyContent: 'center',
        backgroundColor: theme.mentionBg,
    },
    badgeText: {
        color: theme.mentionColor,
        ...typography('Body', 75, 'SemiBold'),
    },
}));

const TreeFolder = ({nodeId, label, breadcrumb, indent, collapsed, unread, mentions, count, unreadCount, channelIds, collapsedIds, currentUserId}: Props) => {
    const intl = useIntl();
    const theme = useTheme();
    const styles = getStyleSheet(theme);
    const serverUrl = useServerUrl();

    const toggle = useCallback(() => {
        savePreference(serverUrl, [{category: PREF_CATEGORY, name: PREF_COLLAPSED, user_id: currentUserId, value: toggledCollapsed(new Set(collapsedIds), nodeId)}]);
    }, [serverUrl, currentUserId, collapsedIds, nodeId]);

    const showMenu = useCallback(() => {
        openBulkMenu(serverUrl, breadcrumb || label, channelIds, intl, theme);
    }, [serverUrl, breadcrumb, label, channelIds, intl, theme]);

    return (
        <TouchableOpacity
            onPress={toggle}
            onLongPress={showMenu}
            testID={`channel_list.tree_folder.${nodeId}.collapsed.${collapsed}`}
        >
            <View style={[styles.container, {paddingLeft: 18 + (indent * INDENT_PX)}]}>
                <CompassIcon
                    name={collapsed ? 'chevron-right' : 'chevron-down'}
                    style={styles.chevron}
                    size={20}
                />
                <CompassIcon
                    name='folder-outline'
                    style={[styles.folder, unread ? styles.unread : null]}
                    size={18}
                />
                <Text
                    style={[styles.label, unread ? styles.unread : null]}
                    numberOfLines={1}
                    ellipsizeMode='head'
                >
                    {breadcrumb || label}
                </Text>
                {collapsed && <Text style={styles.count}>{`(${count})`}</Text>}
                <View style={styles.filler}/>
                {unreadCount > 0 && (
                    <Text
                        style={styles.unreadCount}
                        testID={`channel_list.tree_folder.${nodeId}.unread_count`}
                    >
                        {unreadCount}
                    </Text>
                )}
                {mentions > 0 && (
                    <View style={styles.badge}>
                        <Text style={styles.badgeText}>{mentions > 99 ? '99+' : mentions}</Text>
                    </View>
                )}
            </View>
        </TouchableOpacity>
    );
};

export default TreeFolder;
