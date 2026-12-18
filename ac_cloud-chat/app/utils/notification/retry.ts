// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import NetInfo from '@react-native-community/netinfo';
import {AppState} from 'react-native';

import {isErrorWithStatusCode} from '@utils/errors';

// Cloud Chat (#2163): a push opened while the network (the mesh VPN and its DNS) is not up yet
// fails with UnknownHost or a transport error. That is not "Message not found": the message
// exists, the phone just cannot reach the server this second. No dialog; the open is queued
// and retried when the network is available and when the app is foregrounded.

export const MAX_ATTEMPTS = 6;
export const RETRY_DELAY_MS = 3000;
export const GIVE_UP_MS = 10 * 60 * 1000;

/** True when the failure carries no HTTP answer from the server (DNS, refused, timeout, offline). */
export const isConnectionFailure = (error: unknown): boolean => {
    if (!error) {
        return false;
    }
    if (isErrorWithStatusCode(error)) {
        // 0 is how the client reports "no response"; 502-504 are the edge saying the origin is not there yet
        return error.status_code === 0 || (error.status_code >= 502 && error.status_code <= 504);
    }
    return true;
};

const queued = new Map<string, () => void>();

/**
 * Queue [run] to be tried again on network-available and on app-foreground, at most
 * MAX_ATTEMPTS times, giving up after GIVE_UP_MS. One queue entry per key.
 * Returns false when this key is already queued.
 */
export const queueNotificationRetry = (key: string, run: () => Promise<unknown>): boolean => {
    if (queued.has(key)) {
        return false;
    }
    let attempts = 0;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let giveUp: ReturnType<typeof setTimeout> | undefined;
    let netSub: (() => void) | undefined;
    let appSub: {remove: () => void} | undefined;

    const stop = () => {
        clearTimeout(timer);
        clearTimeout(giveUp);
        netSub?.();
        appSub?.remove();
        queued.delete(key);
    };

    const trigger = () => {
        if (timer || attempts >= MAX_ATTEMPTS) {
            return;
        }
        attempts += 1;
        timer = setTimeout(async () => {
            timer = undefined;
            try {
                await run();
            } finally {
                if (attempts >= MAX_ATTEMPTS) {
                    stop();
                }
            }
        }, RETRY_DELAY_MS * attempts);
    };

    queued.set(key, stop);
    netSub = NetInfo.addEventListener((state) => {
        if (state.isConnected && state.isInternetReachable !== false) {
            trigger();
        }
    });
    appSub = AppState.addEventListener('change', (s) => {
        if (s === 'active') {
            trigger();
        }
    });
    giveUp = setTimeout(stop, GIVE_UP_MS);
    return true;
};

/** Ends the queue entry (the retry succeeded). */
export const clearNotificationRetry = (key: string) => {
    queued.get(key)?.();
};

export const pendingNotificationRetries = () => queued.size;
