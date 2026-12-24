// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import CompassIcon from '@components/compass_icon';
import {Screens} from '@constants';
import {showModal} from '@screens/navigation';

import {SLACK} from '../../../../../products/c3_slack/palette';

import type {IntlShape} from 'react-intl';

/** Channel details from the sidebar's long-press sheet (the channel header opens the same screen). */
export function showChannelDetails(channelId: string, intl: IntlShape, theme: Theme) {
    const closeButtonId = 'close-channel-info';
    const closeButton = CompassIcon.getImageSourceSync('close', 24, SLACK.bright);
    showModal(Screens.CHANNEL_INFO, intl.formatMessage({id: 'screens.channel_info', defaultMessage: 'Channel info'}), {channelId, closeButtonId}, {
        topBar: {
            background: {color: theme.sidebarHeaderBg},
            leftButtons: [{id: closeButtonId, icon: closeButton, testID: 'close.channel_info.button'}],
        },
    });
}
