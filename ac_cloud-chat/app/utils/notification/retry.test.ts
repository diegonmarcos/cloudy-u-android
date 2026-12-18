// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {clearNotificationRetry, isConnectionFailure, pendingNotificationRetries, queueNotificationRetry} from './retry';

describe('isConnectionFailure', () => {
    it('is true for a transport error with no HTTP answer', () => {
        expect(isConnectionFailure(new Error('Unable to resolve host "x": No address associated with hostname'))).toBe(true);
        expect(isConnectionFailure({status_code: 0})).toBe(true);
        expect(isConnectionFailure({status_code: 503})).toBe(true);
    });

    it('is false for a real server answer', () => {
        expect(isConnectionFailure({status_code: 403})).toBe(false);
        expect(isConnectionFailure({status_code: 404})).toBe(false);
        expect(isConnectionFailure(undefined)).toBe(false);
    });
});

describe('queueNotificationRetry', () => {
    it('queues once per key and clears', () => {
        expect(queueNotificationRetry('k', async () => undefined)).toBe(true);
        expect(queueNotificationRetry('k', async () => undefined)).toBe(false);
        expect(pendingNotificationRetries()).toBe(1);
        clearNotificationRetry('k');
        expect(pendingNotificationRetries()).toBe(0);
    });
});
