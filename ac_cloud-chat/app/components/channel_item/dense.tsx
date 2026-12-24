// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the data columns of one dense sidebar row: severity dot of the latest post, count (members or channels), unread pill
// (red = mentions or errors, grey = plain) and the age of the last post; and the one-line preview under a row.

import React from 'react';
import {StyleSheet, Text, View} from 'react-native';

import {SLACK} from '../../products/c3_slack/palette';

import type {RowData} from '../../products/c3_slack/rows';

export const DENSE_ROW_HEIGHT = 26;
export const PREVIEW_HEIGHT = 14;

export const rowHeight = (row: RowData) => DENSE_ROW_HEIGHT + (row.preview ? PREVIEW_HEIGHT : 0);

export const denseStyles = StyleSheet.create({
    row: {minHeight: DENSE_ROW_HEIGHT, height: DENSE_ROW_HEIGHT, paddingRight: 8},
    active: {backgroundColor: SLACK.active, borderRadius: 4, marginRight: 4},
    hash: {width: 14, marginRight: 3, textAlign: 'center', color: SLACK.faint, fontSize: 14, fontFamily: 'OpenSans'},
    bright: {color: SLACK.bright},
    icon: {marginRight: 3},
    dot: {width: 7, height: 7, borderRadius: 4, marginHorizontal: 4},
    noDot: {width: 15, textAlign: 'center', color: SLACK.faint, fontSize: 10},
    count: {width: 30, textAlign: 'right', color: SLACK.muted, fontSize: 11},
    unread: {width: 52, alignItems: 'flex-end'},
    pill: {minWidth: 16, borderRadius: 8, paddingHorizontal: 5, backgroundColor: SLACK.soft, alignItems: 'center'},
    alert: {backgroundColor: SLACK.mention},
    pillText: {color: SLACK.bright, fontSize: 10.5, lineHeight: 15, fontFamily: 'OpenSans-Bold'},
    age: {width: 30, textAlign: 'right', color: SLACK.faint, fontSize: 10.5},
    preview: {height: PREVIEW_HEIGHT, lineHeight: 13, marginTop: -2, paddingLeft: 36, paddingRight: 10, color: SLACK.faint, fontSize: 10.5},
});

// a DM, group, draft or archived row keeps its icon, smaller; the classic row's own size stays what the SuperApp mirrors (#2093)
export const denseIcon = {size: 16, style: denseStyles.icon};

export const DenseColumns = ({row, testID}: {row: RowData; testID: string}) => {
    const pill = row.unread || row.mentions;
    const mention = row.mentions > 0 ? `@${row.mentions}` : '';
    return (
        <>
            {row.sev ? (
                <View
                    style={[denseStyles.dot, {backgroundColor: SLACK[row.sev]}]}
                    testID={`${testID}.sev.${row.sev}`}
                />
            ) : <Text style={denseStyles.noDot}>{'-'}</Text>}
            <Text style={denseStyles.count}>{row.count ?? '-'}</Text>
            <View style={denseStyles.unread}>
                {pill > 0 && (
                    <View style={[denseStyles.pill, row.alert && denseStyles.alert]}>
                        <Text
                            style={denseStyles.pillText}
                            numberOfLines={1}
                            testID={`${testID}.unread_count`}
                        >
                            {mention && row.unread > row.mentions ? `${mention}·${row.unread}` : mention || row.unread}
                        </Text>
                    </View>
                )}
            </View>
            <Text style={denseStyles.age}>{row.age}</Text>
        </>
    );
};

export const DensePreview = ({text}: {text: string}) => (
    <Text
        style={denseStyles.preview}
        numberOfLines={1}
    >
        {text}
    </Text>
);
