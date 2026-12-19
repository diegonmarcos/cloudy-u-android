// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {sumUnreadMessages} from './category_unread';

describe('sumUnreadMessages', () => {
    it('sums unread message counts of unread channels', () => {
        expect(sumUnreadMessages([
            {messageCount: 3, isUnread: true},
            {messageCount: 4, isUnread: true},
            {messageCount: 9, isUnread: false},
        ])).toBe(7);
    });
    it('is zero for an empty section', () => {
        expect(sumUnreadMessages([])).toBe(0);
    });
});
