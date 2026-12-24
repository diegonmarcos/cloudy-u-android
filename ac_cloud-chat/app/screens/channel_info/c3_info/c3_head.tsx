// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the top of Channel details: "# name", the folder path with what the latest post says, and the section tabs.

import React from 'react';
import {useIntl} from 'react-intl';
import {ScrollView, Text, TouchableOpacity, View} from 'react-native';

import {SLACK} from '../../../products/c3_slack/palette';

import type {Severity} from '../../../products/c3_slack/stats';

export type Tab = 'about' | 'members' | 'feeds' | 'pinned' | 'files' | 'settings';

const SEV_TEXT: Record<Severity, string> = {error: 'error', warn: 'warning', ok: 'healthy', info: 'info', quiet: 'quiet'};

type Props = {
    name: string;
    group: string;
    sev?: Severity;
    isDM: boolean;
    title: boolean; // false: the DM / group message title is drawn instead
    tab: Tab;
    onTab: (tab: Tab) => void;
    members: number;
    feeds: number;
    pinned: number;
    files: number;
    children?: React.ReactNode;
}

const styles = {
    name: {color: SLACK.bright, fontSize: 18, fontFamily: 'OpenSans-Bold', marginTop: 8},
    path: {color: SLACK.muted, fontSize: 11.5, fontFamily: 'OpenSans', marginBottom: 8},
    tabs: {borderBottomWidth: 1, borderColor: SLACK.line, marginTop: 6},
    tab: {paddingVertical: 6, marginRight: 16, borderBottomWidth: 2, borderColor: 'transparent'},
    on: {borderColor: SLACK.bright},
    label: {color: SLACK.muted, fontSize: 12.5, fontFamily: 'OpenSans'},
    labelOn: {color: SLACK.bright, fontFamily: 'OpenSans-Bold'},
};

const C3Head = ({name, group, sev, isDM, title, tab, onTab, members, feeds, pinned, files, children}: Props) => {
    const intl = useIntl();
    const tabs: Array<[Tab, string]> = [
        ['about', intl.formatMessage({id: 'c3_info.tab.about', defaultMessage: 'About'})],
        ...(isDM ? [] : [['members', `${intl.formatMessage({id: 'channel_info.members', defaultMessage: 'Members'})} ${members}`] as [Tab, string]]),
        ['feeds', `${intl.formatMessage({id: 'c3_info.tab.feeds', defaultMessage: 'Feeds'})} ${feeds}`],
        ['pinned', `${intl.formatMessage({id: 'c3_info.tab.pinned', defaultMessage: 'Pinned'})} ${pinned}`],
        ['files', `${intl.formatMessage({id: 'c3_info.tab.files', defaultMessage: 'Files'})} ${files}`],
        ['settings', intl.formatMessage({id: 'c3_info.tab.settings', defaultMessage: 'Settings'})],
    ];

    return (
        <View>
            {title && (
                <>
                    <Text
                        style={styles.name}
                        testID='channel_info.c3.title'
                    >
                        {`# ${name}`}
                    </Text>
                    <Text style={styles.path}>{[group, sev && `● ${SEV_TEXT[sev]}`].filter(Boolean).join(' · ') || '-'}</Text>
                </>
            )}
            {children}
            <ScrollView
                horizontal={true}
                style={styles.tabs}
                showsHorizontalScrollIndicator={false}
            >
                {tabs.map(([id, label]) => (
                    <TouchableOpacity
                        key={id}
                        style={[styles.tab, tab === id && styles.on]}
                        onPress={() => onTab(id)}
                        testID={`channel_info.tab.${id}`}
                    >
                        <Text style={[styles.label, tab === id && styles.labelOn]}>{label}</Text>
                    </TouchableOpacity>
                ))}
            </ScrollView>
        </View>
    );
};

export default C3Head;
