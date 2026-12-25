// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// The one "leave / close" confirmation of a channel: the Leave option of Channel Info and the sidebar's long-press sheet (#2321).

import {defineMessages, type IntlShape} from 'react-intl';
import {Alert} from 'react-native';

import {leaveChannel} from '@actions/remote/channel';
import {setDirectChannelVisible} from '@actions/remote/preference';
import {General} from '@constants';

export const messages = defineMessages({
    closeDirectMessage: {
        id: 'channel_info.close_dm',
        defaultMessage: 'Close direct message',
    },
    closeGroupMessage: {
        id: 'channel_info.close_gm',
        defaultMessage: 'Close group message',
    },
    closeDirectMessageChannel: {
        id: 'channel_info.close_dm_channel',
        defaultMessage: 'Are you sure you want to close this direct message? This will remove it from your home screen, but you can always open it again.',
    },
    closeGroupMessageChannel: {
        id: 'channel_info.close_gm_channel',
        defaultMessage: 'Are you sure you want to close this group message? This will remove it from your home screen, but you can always open it again.',
    },
    leaveChannel: {
        id: 'channel_info.leave_channel',
        defaultMessage: 'Leave channel',
    },
    leavePrivateChannel: {
        id: 'channel_info.leave_private_channel',
        defaultMessage: "Are you sure you want to leave the private channel {displayName}? You cannot rejoin the channel unless you're invited again.",
    },
    leavePublicChannel: {
        id: 'channel_info.leave_public_channel',
        defaultMessage: 'Are you sure you want to leave the public channel {displayName}? You can always rejoin.',
    },
    cancel: {
        id: 'mobile.post.cancel',
        defaultMessage: 'Cancel',
    },
    close: {
        id: 'channel_info.close',
        defaultMessage: 'Close',
    },
    leave: {
        id: 'channel_info.leave',
        defaultMessage: 'Leave',
    },
});

/** Asks, then leaves the channel (closes it for a direct or group message); close runs on confirmation. */
export function confirmLeaveChannel(intl: IntlShape, serverUrl: string, channelId: string, type: string, displayName: string, close: () => void) {
    const ask = (title: string, message: string, button: string, leave: () => void) => {
        Alert.alert(
            title,
            message,
            [{
                text: intl.formatMessage(messages.cancel),
                style: 'cancel',
            }, {
                text: button,
                style: 'destructive',
                onPress: () => {
                    leave();
                    close();
                },
            }], {cancelable: false},
        );
    };
    const hide = () => setDirectChannelVisible(serverUrl, channelId, false);
    const leave = () => leaveChannel(serverUrl, channelId);

    switch (type) {
        case General.OPEN_CHANNEL:
            ask(intl.formatMessage(messages.leaveChannel), intl.formatMessage(messages.leavePublicChannel, {displayName}), intl.formatMessage(messages.leave), leave);
            break;
        case General.PRIVATE_CHANNEL:
            ask(intl.formatMessage(messages.leaveChannel), intl.formatMessage(messages.leavePrivateChannel, {displayName}), intl.formatMessage(messages.leave), leave);
            break;
        case General.DM_CHANNEL:
            ask(intl.formatMessage(messages.closeDirectMessage), intl.formatMessage(messages.closeDirectMessageChannel), intl.formatMessage(messages.close), hide);
            break;
        case General.GM_CHANNEL:
            ask(intl.formatMessage(messages.closeGroupMessage), intl.formatMessage(messages.closeGroupMessageChannel), intl.formatMessage(messages.close), hide);
            break;
    }
}
