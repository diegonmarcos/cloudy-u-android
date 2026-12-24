// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import Clipboard from '@react-native-clipboard/clipboard';
import React, {useCallback} from 'react';
import {useIntl} from 'react-intl';
import {Platform, Pressable, Text, View} from 'react-native';

import {SNACK_BAR_TYPE} from '@constants/snack_bar';
import {ANDROID_33, OS_VERSION} from '@constants/versions';
import {showSnackBar} from '@utils/snack_bar';

import {SLACK} from '../../../products/c3_slack/palette';

import type {ChannelStats} from '../../../products/c3_slack/stats';

type Props = {
    section?: 'about' | 'feeds';
    name: string;
    display: string;
    group: string;
    createdAt: number;
    createdBy: string;
    description: string;
    chatUrl: string;
    subscribers: number;
    feeds: string[];
    routing: string;
    notify: string;
    stats?: ChannelStats;
}

const styles = {
    table: {borderWidth: 1, borderColor: SLACK.line, borderRadius: 7, overflow: 'hidden' as const, marginTop: 8},
    row: {flexDirection: 'row' as const, borderBottomWidth: 1, borderColor: SLACK.line},
    key: {width: 92, paddingHorizontal: 7, paddingVertical: 4, backgroundColor: SLACK.key, color: SLACK.muted, fontSize: 11, fontFamily: 'OpenSans-Bold'},
    value: {flex: 1, paddingHorizontal: 7, paddingVertical: 4, color: SLACK.text, fontSize: 12, fontFamily: 'OpenSans'},
    link: {color: SLACK.link},
    chart: {borderWidth: 1, borderColor: SLACK.line, borderRadius: 7, padding: 7, marginTop: 8},
    caption: {color: SLACK.muted, fontSize: 10.5, fontFamily: 'OpenSans'},
    bars: {flexDirection: 'row' as const, alignItems: 'flex-end' as const, height: 40, marginTop: 4},
    bar: {flex: 1, marginRight: 2, backgroundColor: SLACK.soft, borderRadius: 1},
    errorBar: {backgroundColor: SLACK.error},
};

// #2243 Channel details: every field of the channel as a key/value table (a press copies the value) and its posts per hour.
const C3Info = ({section = 'about', name, display, group, createdAt, createdBy, description, chatUrl, subscribers, feeds, routing, notify, stats}: Props) => {
    const intl = useIntl();

    const copy = useCallback((value: string) => {
        Clipboard.setString(value);
        if (Platform.OS === OS_VERSION.ANDROID && Number(Platform.Version) < ANDROID_33) {
            showSnackBar({barType: value.startsWith('http') ? SNACK_BAR_TYPE.LINK_COPIED : SNACK_BAR_TYPE.TEXT_COPIED});
        }
    }, []);

    const row = (id: string, label: string, value: string) => (
        <Pressable
            key={id}
            style={styles.row}
            disabled={!value}
            onPress={() => copy(value)}
            testID={`channel_info.c3.${id}`}
        >
            <Text style={styles.key}>{label}</Text>
            <Text style={[styles.value, value.startsWith('http') && styles.link]}>{value || '-'}</Text>
        </Pressable>
    );

    const rss = [
        row('rss1', intl.formatMessage({id: 'c3_info.rss1', defaultMessage: 'RSS 1'}), feeds[0] || ''),
        row('rss2', intl.formatMessage({id: 'c3_info.rss2', defaultMessage: 'RSS 2'}), feeds[1] || ''),
    ];
    if (section === 'feeds') {
        return <View style={styles.table}>{rss}</View>;
    }

    const date = createdAt ? new Date(createdAt).toDateString().slice(4) : '';
    const created = [date, createdBy && `by ${createdBy}`].filter(Boolean).join(' · ');
    const peak = Math.max(1, ...(stats?.hours || []));
    const plus = stats?.capped ? '+' : '';
    const summary = stats ? `${stats.posts24}${plus} posts · ${stats.errors24}${plus} errors · last ${stats.lastAt ? new Date(stats.lastAt).toTimeString().slice(0, 5) : '-'}` : '-';

    return (
        <View>
            <View style={styles.table}>
                {row('name', intl.formatMessage({id: 'c3_info.name', defaultMessage: 'Name'}), name)}
                {row('display', intl.formatMessage({id: 'c3_info.display', defaultMessage: 'Display'}), display)}
                {row('group', intl.formatMessage({id: 'c3_info.group', defaultMessage: 'Group'}), group)}
                {row('description', intl.formatMessage({id: 'c3_info.description', defaultMessage: 'Description'}), description)}
                {row('created', intl.formatMessage({id: 'c3_info.created', defaultMessage: 'Created'}), created)}
                {row('url', intl.formatMessage({id: 'c3_info.url', defaultMessage: 'Chat URL'}), chatUrl)}
                {row('subscribers', intl.formatMessage({id: 'c3_info.subscribers', defaultMessage: 'Subscribers'}), subscribers ? `${subscribers} members` : '')}
                {rss}
                {row('routing', intl.formatMessage({id: 'c3_info.routing', defaultMessage: 'Routing'}), routing)}
                {row('notify', intl.formatMessage({id: 'c3_info.notify', defaultMessage: 'Notify'}), notify)}
            </View>
            <View
                style={styles.chart}
                testID='channel_info.c3.chart'
            >
                <Text style={styles.caption}>{`${intl.formatMessage({id: 'c3_info.chart', defaultMessage: 'Posts per hour, last 24 h (red = errors)'})} · ${summary}`}</Text>
                <View style={styles.bars}>
                    {(stats?.hours || []).map((n, hour) => (
                        <View
                            key={hour} // eslint-disable-line react/no-array-index-key
                            style={[styles.bar, Boolean(stats!.errorHours[hour]) && styles.errorBar, {height: n ? Math.max(3, (40 * n) / peak) : 1}]}
                        />
                    ))}
                </View>
            </View>
        </View>
    );
};

export default C3Info;
