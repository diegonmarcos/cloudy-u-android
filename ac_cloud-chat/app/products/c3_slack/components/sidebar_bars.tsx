// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the bars around the dense sidebar: the toolbar (unread filter, Jump to, mentions, threads, saved, settings), the filter chips
// with their counts, the column headers, the sync footer; and StatsSync, which keeps the rows' figures current.

import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import React, {useCallback, useEffect} from 'react';
import {useIntl} from 'react-intl';
import {DeviceEventEmitter, ScrollView, StyleSheet, Text, TouchableOpacity, View} from 'react-native';
import {switchMap} from 'rxjs/operators';

import {switchToGlobalThreads} from '@actions/local/thread';
import CompassIcon from '@components/compass_icon';
import {Events, Navigation, Screens} from '@constants';
import {THREAD} from '@constants/screens';
import {useServerUrl} from '@context/server';
import {useTheme} from '@context/theme';
import {queryAllMyChannel} from '@queries/servers/channel';
import {observeCurrentTeamId} from '@queries/servers/system';
import {observeUnreadsAndMentions} from '@queries/servers/thread';
import {findChannels, showModal} from '@screens/navigation';

import {SLACK} from '../palette';
import {ensureStats, filter$, known$, tick, totals$, type Filter} from '../store';
import {useObservable} from '../use_observable';

import type {WithDatabaseArgs} from '@typings/database/database';
import type MyChannelModel from '@typings/database/models/servers/my_channel';

const styles = StyleSheet.create({
    tools: {flexDirection: 'row', alignItems: 'center', paddingHorizontal: 8, paddingVertical: 4},
    jump: {flex: 1, height: 28, borderRadius: 6, borderWidth: 1, borderColor: SLACK.line, backgroundColor: SLACK.side2, justifyContent: 'center', paddingHorizontal: 8},
    jumpText: {color: SLACK.muted, fontSize: 12, fontFamily: 'OpenSans'},
    button: {width: 30, height: 28, marginLeft: 5, borderRadius: 5, backgroundColor: SLACK.side2, alignItems: 'center', justifyContent: 'center'},
    icon: {color: SLACK.text},
    dot: {position: 'absolute', top: 2, right: 3, width: 7, height: 7, borderRadius: 4, backgroundColor: SLACK.mention},
    chips: {flexGrow: 0, paddingHorizontal: 8, paddingBottom: 4},
    chip: {flexDirection: 'row', borderRadius: 10, borderWidth: 1, borderColor: SLACK.line, backgroundColor: SLACK.side2, paddingHorizontal: 8, marginRight: 4},
    chipOn: {backgroundColor: '#e8e8e8', borderColor: '#e8e8e8'},
    chipText: {color: SLACK.text, fontSize: 11, lineHeight: 18, fontFamily: 'OpenSans'},
    chipCount: {color: SLACK.muted, fontSize: 11, lineHeight: 18, marginLeft: 3, fontFamily: 'OpenSans'},
    chipTextOn: {color: '#111111', fontFamily: 'OpenSans-Bold'},
    heads: {flexDirection: 'row', paddingLeft: 10, paddingRight: 8, paddingVertical: 1, borderBottomWidth: 1, borderColor: SLACK.line},
    head: {color: SLACK.faint, fontSize: 9, letterSpacing: 0.5, textTransform: 'uppercase', textAlign: 'right', fontFamily: 'OpenSans'},
    headName: {flex: 1, textAlign: 'left'},
    footer: {flexDirection: 'row', justifyContent: 'space-between', paddingHorizontal: 10, paddingVertical: 2, borderTopWidth: 1, borderColor: SLACK.line},
    foot: {color: SLACK.faint, fontSize: 9, fontFamily: 'OpenSans'},
});

const toTab = (screen: string) => DeviceEventEmitter.emit(Navigation.NAVIGATE_TO_TAB, {screen});

type ToolbarProps = {isCRTEnabled: boolean; unreadFilter: React.ReactNode; threads: {unreads: boolean; mentions: number}};

const ToolbarView = ({isCRTEnabled, unreadFilter, threads}: ToolbarProps) => {
    const intl = useIntl();
    const theme = useTheme();
    const serverUrl = useServerUrl();

    const jump = useCallback(() => {
        findChannels(intl.formatMessage({id: 'find_channels.title', defaultMessage: 'Find Channels'}), theme);
    }, [intl, theme]);
    const openThreads = useCallback(() => {
        DeviceEventEmitter.emit(Events.ACTIVE_SCREEN, THREAD);
        switchToGlobalThreads(serverUrl);
    }, [serverUrl]);
    const openSettings = useCallback(() => {
        showModal(Screens.SETTINGS, intl.formatMessage({id: 'mobile.screen.settings', defaultMessage: 'Settings'}));
    }, [intl]);

    const button = (testID: string, icon: string, onPress: () => void, badge = false) => (
        <TouchableOpacity
            style={styles.button}
            onPress={onPress}
            testID={testID}
        >
            <CompassIcon
                name={icon}
                size={16}
                style={styles.icon}
            />
            {badge && <View style={styles.dot}/>}
        </TouchableOpacity>
    );

    return (
        <View style={styles.tools}>
            {unreadFilter}
            <TouchableOpacity
                style={styles.jump}
                onPress={jump}
                testID='channel_list_subheader.search_field.button'
            >
                <Text style={styles.jumpText}>{intl.formatMessage({id: 'c3_slack.jump_to', defaultMessage: 'Jump to…'})}</Text>
            </TouchableOpacity>
            {button('c3_slack.toolbar.mentions', 'at', () => toTab(Screens.MENTIONS))}
            {isCRTEnabled && button('channel_list.threads.button', 'message-text-outline', openThreads, threads.unreads || threads.mentions > 0)}
            {button('c3_slack.toolbar.saved', 'bookmark-outline', () => toTab(Screens.SAVED_MESSAGES))}
            {button('c3_slack.toolbar.settings', 'settings-outline', openSettings)}
        </View>
    );
};

export const Toolbar = withDatabase(withObservables([], ({database}: WithDatabaseArgs) => ({
    threads: observeCurrentTeamId(database).pipe(switchMap((teamId) => observeUnreadsAndMentions(database, {teamId, includeDmGm: true}))),
}))(ToolbarView));

export const FilterChips = () => {
    const intl = useIntl();
    const filter = useObservable(filter$);
    const t = useObservable(totals$);
    const chips: Array<[Filter, string, number]> = [
        ['all', intl.formatMessage({id: 'c3_slack.chip.all', defaultMessage: 'All'}), t.channels],
        ['unread', intl.formatMessage({id: 'c3_slack.chip.unread', defaultMessage: 'Unread'}), t.unread],
        ['errors', intl.formatMessage({id: 'c3_slack.chip.errors', defaultMessage: 'Errors'}), t.errors],
        ['mentions', '@', t.mentions],
        ['muted', intl.formatMessage({id: 'c3_slack.chip.muted', defaultMessage: 'Muted'}), t.muted],
        ['feeds', intl.formatMessage({id: 'c3_slack.chip.feeds', defaultMessage: 'Feeds'}), t.feeds],
    ];
    return (
        <ScrollView
            horizontal={true}
            style={styles.chips}
            showsHorizontalScrollIndicator={false}
        >
            {chips.map(([id, label, count]) => (
                <TouchableOpacity
                    key={id}
                    style={[styles.chip, filter === id && styles.chipOn]}
                    onPress={() => filter$.next(id)}
                    testID={`c3_slack.chip.${id}`}
                >
                    <Text style={[styles.chipText, filter === id && styles.chipTextOn]}>{label}</Text>
                    <Text style={[styles.chipCount, filter === id && styles.chipTextOn]}>{count}</Text>
                </TouchableOpacity>
            ))}
        </ScrollView>
    );
};

export const ColumnHeads = () => {
    const intl = useIntl();
    return (
        <View style={styles.heads}>
            <Text style={[styles.head, styles.headName]}>{intl.formatMessage({id: 'c3_slack.column.name', defaultMessage: 'Folder / channel'})}</Text>
            <Text style={[styles.head, {width: 30}]}>{'ch'}</Text>
            <Text style={[styles.head, {width: 52}]}>{intl.formatMessage({id: 'c3_slack.column.unread', defaultMessage: 'unread'})}</Text>
            <Text style={[styles.head, {width: 30}]}>{intl.formatMessage({id: 'c3_slack.column.last', defaultMessage: 'last'})}</Text>
        </View>
    );
};

export const Footer = () => {
    const {syncedAt} = useObservable(known$);
    const {tree} = useObservable(totals$);
    const cache = syncedAt ? Math.max(0, Math.round((Date.now() - syncedAt) / 1000)) : 0;
    return (
        <View style={styles.footer}>
            <Text
                style={styles.foot}
                testID='c3_slack.footer'
            >
                {syncedAt ? `synced ${new Date(syncedAt).toTimeString().slice(0, 8)} · cache ${cache} s` : 'synced -'}
            </Text>
            <Text style={styles.foot}>{`tree v${tree ?? '-'}`}</Text>
        </View>
    );
};

const StatsSyncView = ({channels}: {channels: MyChannelModel[]}) => {
    const serverUrl = useServerUrl();
    useEffect(() => {
        ensureStats(serverUrl, channels.map((c) => ({id: c.id, lastPostAt: c.lastPostAt})));
    }, [serverUrl, channels]);
    useEffect(() => {
        const timer = setInterval(tick, 30000);
        return () => clearInterval(timer);
    }, []);
    return null;
};

export const StatsSync = withDatabase(withObservables([], ({database}: WithDatabaseArgs) => ({
    channels: queryAllMyChannel(database).observeWithColumns(['last_post_at']),
}))(StatsSyncView));
