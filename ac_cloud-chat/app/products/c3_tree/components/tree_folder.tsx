// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2215 one folder of the channel tree in the sidebar: indented by its depth (up to the budget, then its breadcrumb), collapsible by tap
// (the collapsed folders are the user's cloud_chat/tree_collapsed preference, so every device of the user sees the same tree), and
// carrying the roll-up of everything below it (#2243, a Slack section: worst severity, channels, unread pill, age of the last post).
// A long press opens the folder's sheet (mark all read, mute, unmute, collapse all, sort, errors only).

import React, {useCallback} from 'react';
import {useIntl} from 'react-intl';
import {Text, TouchableOpacity, View} from 'react-native';

import {savePreference} from '@actions/remote/preference';
import {DenseColumns, DensePreview} from '@components/channel_item/dense';
import CompassIcon from '@components/compass_icon';
import {useServerUrl} from '@context/server';
import {useTheme} from '@context/theme';
import {openBulkMenu} from '@screens/home/channel_list/categories_list/categories/bulk_menu';
import {changeOpacity, makeStyleSheetFromTheme} from '@utils/theme';
import {typography} from '@utils/typography';

import {PREF_ERRORS, PREF_SORT, type FolderData, type RowData} from '../../c3_slack/rows';
import {PREF_CATEGORY, PREF_COLLAPSED, toggledCollapsed} from '../tree';

export const FOLDER_ROW_HEIGHT = 26;
export const INDENT_PX = 12;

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
    row?: FolderData;
    path: string;
    folderIds: string[];
    sortIds: string[];
    errorIds: string[];
};

const getStyleSheet = makeStyleSheetFromTheme((theme: Theme) => ({
    container: {
        height: FOLDER_ROW_HEIGHT,
        flexDirection: 'row',
        alignItems: 'center',
        paddingRight: 8,
    },
    chevron: {
        color: changeOpacity(theme.sidebarText, 0.64),
        width: 14,
        marginRight: 4,
    },
    label: {
        flexShrink: 1,
        color: changeOpacity(theme.sidebarText, 0.64),
        ...typography('Heading', 75),
    },
    unread: {
        color: theme.sidebarUnreadText,
    },
    path: {
        flexShrink: 2,
        marginLeft: 5,
        color: changeOpacity(theme.sidebarText, 0.4),
        fontSize: 10,
    },
    filler: {
        flex: 1,
    },
}));

const TreeFolder = ({nodeId, label, breadcrumb, indent, collapsed, unread, mentions, count, unreadCount, channelIds, collapsedIds, currentUserId, row, path, folderIds, sortIds, errorIds}: Props) => {
    const intl = useIntl();
    const theme = useTheme();
    const styles = getStyleSheet(theme);
    const serverUrl = useServerUrl();

    const toggle = useCallback(() => {
        savePreference(serverUrl, [{category: PREF_CATEGORY, name: PREF_COLLAPSED, user_id: currentUserId, value: toggledCollapsed(new Set(collapsedIds), nodeId)}]);
    }, [serverUrl, currentUserId, collapsedIds, nodeId]);

    const showMenu = useCallback(() => {
        const save = (name: string, value: string) => savePreference(serverUrl, [{category: PREF_CATEGORY, name, user_id: currentUserId, value}]);
        openBulkMenu(serverUrl, breadcrumb || label, channelIds, intl, theme, {
            path,
            stats: row,
            collapseAll: () => save(PREF_COLLAPSED, JSON.stringify([...folderIds].sort())),
            toggleSort: () => save(PREF_SORT, toggledCollapsed(new Set(sortIds), nodeId)),
            toggleErrors: () => save(PREF_ERRORS, toggledCollapsed(new Set(errorIds), nodeId)),
        });
    }, [serverUrl, breadcrumb, label, channelIds, intl, theme, path, row, currentUserId, folderIds, sortIds, errorIds, nodeId]);

    const figures: RowData = row || {count, unread: unreadCount, alert: mentions > 0, mentions, age: '-', preview: ''};

    // the sub-folder names, and which of the folder sheet's Sort and Errors only are on
    const note = [row?.subfolders, row?.byActivity && '⇅ activity', row?.errorsOnly && '⚑ errors only'].filter(Boolean).join(' ');

    return (
        <TouchableOpacity
            onPress={toggle}
            onLongPress={showMenu}
            testID={`channel_list.tree_folder.${nodeId}.collapsed.${collapsed}`}
        >
            <View style={[styles.container, {paddingLeft: 8 + (indent * INDENT_PX)}]}>
                <CompassIcon
                    name={collapsed ? 'chevron-right' : 'chevron-down'}
                    style={styles.chevron}
                    size={14}
                />
                <Text
                    style={[styles.label, unread ? styles.unread : null]}
                    numberOfLines={1}
                    ellipsizeMode='head'
                >
                    {breadcrumb || label}
                </Text>
                {Boolean(note) && (
                    <Text
                        style={styles.path}
                        numberOfLines={1}
                    >
                        {note}
                    </Text>
                )}
                <View style={styles.filler}/>
                <DenseColumns
                    row={{...figures, unread: unreadCount, mentions, alert: mentions > 0 || figures.alert}}
                    testID={`channel_list.tree_folder.${nodeId}`}
                />
            </View>
            {Boolean(row?.preview) && <DensePreview text={row!.preview}/>}
        </TouchableOpacity>
    );
};

export default TreeFolder;
