// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import Clipboard from '@react-native-clipboard/clipboard';
import React, {useCallback} from 'react';
import {useIntl} from 'react-intl';
import {Platform, Pressable, Text, View} from 'react-native';

import FormattedDate from '@components/formatted_date';
import {SNACK_BAR_TYPE} from '@constants/snack_bar';
import {ANDROID_33, OS_VERSION} from '@constants/versions';
import {useTheme} from '@context/theme';
import {showSnackBar} from '@utils/snack_bar';
import {changeOpacity, makeStyleSheetFromTheme} from '@utils/theme';
import {typography} from '@utils/typography';

type Props = {
    name: string;
    group: string;
    createdAt: number;
    description: string;
    chatUrl: string;
    subscribers: number;
    feeds: string[];
}

const getStyleSheet = makeStyleSheetFromTheme((theme: Theme) => ({
    container: {marginBottom: 12},
    row: {marginTop: 12},
    label: {color: changeOpacity(theme.centerChannelColor, 0.56), ...typography('Body', 75)},
    value: {color: theme.centerChannelColor, ...typography('Body', 200)},
}));

// #2243 Channel Info: every field of the channel; a press copies the value.
const C3Info = ({name, group, createdAt, description, chatUrl, subscribers, feeds}: Props) => {
    const intl = useIntl();
    const theme = useTheme();
    const styles = getStyleSheet(theme);

    const copy = useCallback((value: string) => {
        Clipboard.setString(value);
        if (Platform.OS === OS_VERSION.ANDROID && Number(Platform.Version) < ANDROID_33) {
            showSnackBar({barType: value.startsWith('http') ? SNACK_BAR_TYPE.LINK_COPIED : SNACK_BAR_TYPE.TEXT_COPIED});
        }
    }, []);

    const row = (id: string, label: string, value: string, node?: React.ReactNode) => (
        <Pressable
            style={styles.row}
            disabled={!value}
            onPress={() => copy(value)}
            testID={`channel_info.c3.${id}`}
        >
            <Text style={styles.label}>{label}</Text>
            {node || <Text style={styles.value}>{value || '-'}</Text>}
        </Pressable>
    );

    const created = createdAt ? (
        <FormattedDate
            style={styles.value}
            value={createdAt}
        />
    ) : undefined;

    return (
        <View style={styles.container}>
            {row('name', intl.formatMessage({id: 'c3_info.name', defaultMessage: 'Name'}), name)}
            {row('group', intl.formatMessage({id: 'c3_info.group', defaultMessage: 'Group'}), group)}
            {row('created', intl.formatMessage({id: 'c3_info.created', defaultMessage: 'Date created'}), createdAt ? new Date(createdAt).toISOString() : '', created)}
            {row('description', intl.formatMessage({id: 'c3_info.description', defaultMessage: 'Description'}), description)}
            {row('url', intl.formatMessage({id: 'c3_info.url', defaultMessage: 'Chat URL'}), chatUrl)}
            {row('subscribers', intl.formatMessage({id: 'c3_info.subscribers', defaultMessage: 'Subscribers'}), String(subscribers))}
            {row('rss1', intl.formatMessage({id: 'c3_info.rss1', defaultMessage: 'RSS URL 1'}), feeds[0] || '')}
            {row('rss2', intl.formatMessage({id: 'c3_info.rss2', defaultMessage: 'RSS URL 2'}), feeds[1] || '')}
        </View>
    );
};

export default C3Info;
