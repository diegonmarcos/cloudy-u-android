// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the one long-press menu of the sidebar (channel row, folder, category header): a Slack bottom sheet titled with what was
// pressed, its figures when it has some, and the actions (two columns for a channel or a folder); a tap outside it, a swipe down
// or Back closes it.

import React from 'react';
import {Text, TouchableOpacity, View} from 'react-native';

import CompassIcon from '@components/compass_icon';
import {bottomSheet, dismissBottomSheet} from '@screens/navigation';
import {bottomSheetSnapPoint} from '@utils/helpers';
import {typography} from '@utils/typography';

import {SLACK, sheetTheme} from '../../../../../products/c3_slack/palette';

export type ActionSheetItem = {id: string; icon: string; text: string; action: () => void};

export type ActionSheetHeader = {tile: string; subtitle?: string; stats?: Array<[string, string]>; grid?: boolean};

const ROW = 44;
const CHROME = 140; // the handle, the header and the bottom inset: a shorter sheet cuts its last actions off
const STATS = 56;

const styles = {
    head: {flexDirection: 'row' as const, alignItems: 'center' as const, marginBottom: 8},
    tile: {width: 34, height: 34, borderRadius: 7, marginRight: 10, backgroundColor: SLACK.tile, alignItems: 'center' as const, justifyContent: 'center' as const},
    tileText: {color: SLACK.bright, ...typography('Heading', 300)},
    title: {color: SLACK.bright, ...typography('Heading', 200)},
    subtitle: {color: SLACK.muted, ...typography('Body', 50)},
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
            <View style={styles.grid}>
                {items.map((item) => (
                    <TouchableOpacity
                        key={item.id}
                        style={[styles.action, header.grid ? styles.half : styles.full]}
                        onPress={() => run(item.action)}
                        testID={`channel_menu.${item.id}`}
                    >
                        <CompassIcon
                            name={item.icon}
                            size={18}
                            style={styles.icon}
                        />
                        <Text style={styles.text}>{item.text}</Text>
                    </TouchableOpacity>
                ))}
            </View>
        </View>
    );

    const rows = header.grid ? Math.ceil(items.length / 2) : items.length;
    bottomSheet({
        closeButtonId: 'close-channel-menu',
        renderContent,
        snapPoints: [1, bottomSheetSnapPoint(rows, ROW) + CHROME + (header.stats ? STATS : 0)],
        title,
        theme: sheetTheme(theme),
        sheetTheme: sheetTheme(theme),
    });
}
