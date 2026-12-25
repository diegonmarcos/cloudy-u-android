// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the one long-press menu of the sidebar (channel row, folder, category header): a Slack bottom sheet titled with what was
// pressed, its state and figures when it has some, and the actions (two columns for a channel or a folder, a band between the
// groups); a tap outside it, a swipe down or Back closes it.

import React from 'react';
import {Text, TouchableOpacity, View} from 'react-native';

import CompassIcon from '@components/compass_icon';
import {bottomSheet, dismissBottomSheet} from '@screens/navigation';
import {bottomSheetSnapPoint} from '@utils/helpers';
import {typography} from '@utils/typography';

import {SLACK, sheetTheme} from '../../../../../products/c3_slack/palette';

export type ActionSheetItem = {
    id: string;
    icon: string;
    text: string;
    action: () => void;
    group?: string; // items of another group than the one before start below a band
    destructive?: boolean;
    indent?: number;
};

export type ActionSheetHeader = {
    tile: string;
    subtitle?: string;
    state?: string[];
    stats?: Array<[string, string]>;
    grid?: boolean;
    scroll?: boolean;
};

const ROW = 44;
const CHROME = 140; // the handle, the header and the bottom inset: a shorter sheet cuts its last actions off
const STATS = 56;
const STATE = 24;
const BAND = 7;
const INDENT = 14;

const styles = {
    head: {flexDirection: 'row' as const, alignItems: 'center' as const, marginBottom: 8},
    tile: {width: 34, height: 34, borderRadius: 7, marginRight: 10, backgroundColor: SLACK.tile, alignItems: 'center' as const, justifyContent: 'center' as const},
    tileText: {color: SLACK.bright, ...typography('Heading', 300)},
    title: {color: SLACK.bright, ...typography('Heading', 200)},
    subtitle: {color: SLACK.muted, ...typography('Body', 50)},
    state: {flexDirection: 'row' as const, flexWrap: 'wrap' as const, marginBottom: 6},
    chip: {color: SLACK.text, backgroundColor: SLACK.tile, borderRadius: 4, paddingHorizontal: 6, marginRight: 4, overflow: 'hidden' as const, ...typography('Body', 25)},
    band: {marginTop: BAND - 1, borderTopWidth: 1, borderColor: SLACK.soft},
    destructive: {color: SLACK.error},
    stats: {flexDirection: 'row' as const, backgroundColor: SLACK.key, borderRadius: 6, marginBottom: 6, paddingVertical: 5},
    stat: {flex: 1, alignItems: 'center' as const},
    statValue: {color: SLACK.bright, ...typography('Body', 100, 'SemiBold')},
    statLabel: {color: SLACK.muted, ...typography('Body', 25)},
    grid: {flexDirection: 'row' as const, flexWrap: 'wrap' as const},
    action: {flexDirection: 'row' as const, alignItems: 'center' as const, height: ROW, borderTopWidth: 1, borderColor: SLACK.line},
    half: {width: '50%' as const},
    full: {width: '100%' as const},
    icon: {color: SLACK.muted, marginRight: 10, marginLeft: 4},
    text: {color: SLACK.bright, ...typography('Body', 100)},
};

export function openActionSheet(title: string, items: ActionSheetItem[], theme: Theme, header: ActionSheetHeader = {tile: '▸'}) {
    const run = async (action: () => void) => {
        await dismissBottomSheet();
        action();
    };

    // consecutive items of one group are one grid
    const groups: ActionSheetItem[][] = [];
    for (const item of items) {
        const last = groups[groups.length - 1];
        if (last && last[0].group === item.group) {
            last.push(item);
        } else {
            groups.push([item]);
        }
    }

    const renderContent = () => (
        <View testID='channel_menu'>
            <View style={styles.head}>
                <View style={styles.tile}>
                    <Text style={styles.tileText}>{header.tile}</Text>
                </View>
                <View>
                    <Text
                        style={styles.title}
                        numberOfLines={1}
                    >
                        {title}
                    </Text>
                    {Boolean(header.subtitle) && (
                        <Text
                            style={styles.subtitle}
                            numberOfLines={1}
                            testID='channel_menu.subtitle'
                        >
                            {header.subtitle}
                        </Text>
                    )}
                </View>
            </View>
            {header.state && (
                <View
                    style={styles.state}
                    testID='channel_menu.state'
                >
                    {header.state.map((value) => (
                        <Text
                            key={value}
                            style={styles.chip}
                        >
                            {value}
                        </Text>
                    ))}
                </View>
            )}
            {header.stats && (
                <View
                    style={styles.stats}
                    testID='channel_menu.stats'
                >
                    {header.stats.map(([value, label]) => (
                        <View
                            key={label}
                            style={styles.stat}
                        >
                            <Text style={styles.statValue}>{value}</Text>
                            <Text style={styles.statLabel}>{label}</Text>
                        </View>
                    ))}
                </View>
            )}
            {groups.map((group, n) => (
                <View
                    key={group[0].id}
                    style={[styles.grid, n > 0 && styles.band]}
                >
                    {group.map((item) => (
                        <TouchableOpacity
                            key={item.id}
                            style={[styles.action, header.grid ? styles.half : styles.full, {paddingLeft: (item.indent || 0) * INDENT}]}
                            onPress={() => run(item.action)}
                            testID={`channel_menu.${item.id}`}
                        >
                            <CompassIcon
                                name={item.icon}
                                size={18}
                                style={[styles.icon, item.destructive && styles.destructive]}
                            />
                            <Text style={[styles.text, item.destructive && styles.destructive]}>{item.text}</Text>
                        </TouchableOpacity>
                    ))}
                </View>
            ))}
        </View>
    );

    const rows = groups.reduce((sum, group) => sum + (header.grid ? Math.ceil(group.length / 2) : group.length), 0);
    const height = bottomSheetSnapPoint(rows, ROW) + CHROME + (header.stats ? STATS : 0) + (header.state ? STATE : 0) + ((groups.length - 1) * BAND);
    bottomSheet({
        closeButtonId: 'close-channel-menu',
        renderContent,
        snapPoints: [1, header.scroll ? '80%' : height],
        scrollable: header.scroll,
        title,
        theme: sheetTheme(theme),
        sheetTheme: sheetTheme(theme),
    });
}
