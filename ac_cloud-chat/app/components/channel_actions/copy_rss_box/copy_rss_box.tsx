// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the RSS quick button of Channel details: copies the channel's first feed; not drawn for a channel without one.

import Clipboard from '@react-native-clipboard/clipboard';
import React, {useCallback} from 'react';
import {useIntl} from 'react-intl';
import {View} from 'react-native';

import AnimatedOptionBox from '@components/option_box/animated';
import {useTheme} from '@context/theme';

type Props = {
    feed: string;
}

const CopyRssBox = ({feed}: Props) => {
    const intl = useIntl();
    const theme = useTheme();
    const copy = useCallback(() => Clipboard.setString(feed), [feed]);

    if (!feed) {
        return null;
    }

    return (
        <>
            <View style={{width: 8}}/>
            <AnimatedOptionBox
                animatedBackgroundColor={theme.onlineIndicator}
                animatedColor={theme.buttonColor}
                animatedIconName='check'
                animatedText={intl.formatMessage({id: 'channel_info.copied', defaultMessage: 'Copied'})}
                iconName='content-copy'
                onPress={copy}
                testID='channel_info.channel_actions.copy_rss.action'
                text={intl.formatMessage({id: 'c3_info.rss', defaultMessage: 'RSS'})}
            />
        </>
    );
};

export default CopyRssBox;
