// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 what Channel Info and the channel long-press show about a channel: its group (the tree path), its link, its
// description and its feeds (the cloud_chat/channel_feeds preference, written by mm-provision.py). Pure.

import {placeSlug, splitPreference, type ChatTree} from './tree';

export const PREF_FEEDS = 'channel_feeds';

/** [RSS URL 1, RSS URL 2] of a channel: its original source first, then a second subscribed feed. Empty when it has none. */
export function channelFeeds(prefs: Array<{name: string; value: string}>, channelName: string): string[] {
    const text = splitPreference(prefs, PREF_FEEDS);
    if (!text) {
        return [];
    }
    try {
        const urls = JSON.parse(text)?.feeds?.[channelName];
        return Array.isArray(urls) ? urls.filter((u): u is string => typeof u === 'string') : [];
    } catch {
        return [];
    }
}

/** The folder path of a channel in the tree ("C3 / C3-STORES"), or '' for a channel outside it. */
export function channelGroup(tree: ChatTree, channelName: string): string {
    return placeSlug(channelName, tree)?.path.map((n) => n.label).join(' / ') || '';
}

export const channelUrl = (serverUrl: string, teamName: string, channelName: string) => `${serverUrl}/${teamName}/channels/${channelName}`;

/** The purpose without the machine marker lines the server keeps in it (cloud-chat-...). */
export function channelDescription(purpose?: string): string {
    return (purpose || '').split('\n').filter((l) => !l.startsWith('cloud-chat-')).join('\n').trim();
}
