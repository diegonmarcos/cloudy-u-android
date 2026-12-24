// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the header's totals: channels, unread channels, errors in the last hour, mentions.

import React from 'react';
import {StyleSheet, Text, View} from 'react-native';

import {SLACK} from '../palette';
import {totals$} from '../store';
import {useObservable} from '../use_observable';

const styles = StyleSheet.create({
    box: {alignItems: 'flex-end', marginRight: 8},
    line: {color: SLACK.muted, fontSize: 10, lineHeight: 13, fontFamily: 'OpenSans'},
    value: {color: SLACK.bright, fontSize: 10, lineHeight: 13, fontFamily: 'OpenSans-Bold'},
});

const HeaderTotals = () => {
    const t = useObservable(totals$);
    return (
        <View
            style={styles.box}
            testID='c3_slack.header_totals'
        >
            <Text style={styles.line}>
                <Text style={styles.value}>{t.channels}</Text>{' ch · '}<Text style={styles.value}>{t.unread}</Text>{' unread'}
            </Text>
            <Text style={styles.line}>
                <Text style={styles.value}>{t.errors1h}</Text>{' errors 1h · '}<Text style={styles.value}>{t.mentions}</Text>{' @'}
            </Text>
        </View>
    );
};

export default HeaderTotals;
