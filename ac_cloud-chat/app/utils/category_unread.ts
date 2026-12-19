// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

type UnreadLike = {messageCount: number; isUnread: boolean};

/** Sum of unread messages over the channels of a section (message_count is the derived unread count). */
export const sumUnreadMessages = (myChannels: UnreadLike[]) => {
    return myChannels.reduce((acc, mc) => acc + (mc.isUnread && mc.messageCount > 0 ? mc.messageCount : 0), 0);
};
