// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 what Channel Info and the channel long-press show about a channel: its group (the tree path), its link, its
// description and its feeds (the cloud_chat/channel_feeds preference, written by mm-provision.py). Pure.

import {placeSlug, type ChatTree} from './tree';

export const PREF_FEEDS = 'channel_feeds';

/** A cloud_chat value the server writes: the value itself, or its head {"parts": n} and the parts <name>.1..n joined in order (the
 *  server splits a value over its length limit). Null when absent, incomplete or an unreadable head. */
function splitPreference(prefs: Array<{name: string; value: string}>, name: string): string | null {
    const byName = new Map(prefs.map((p) => [p.name, p.value]));
    const head = byName.get(name);
    if (!head) {
        return null;
    }
    let parts: unknown;
    try {
        parts = JSON.parse(head)?.parts;
    } catch {
        return null;
    }
    if (typeof parts !== 'number') {
        return head;
    }
    const chunks: string[] = [];
    for (let i = 1; i <= parts; i++) {
        const c = byName.get(`${name}.${i}`);
        if (c === undefined) {
            return null;
        }
        chunks.push(c);
    }
    return chunks.join('');
}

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

/** The folder path of a channel in the tree ("C3 › C3-STORES"), or '' for a channel outside it. */
export function channelGroup(tree: ChatTree, channelName: string): string {
    return placeSlug(channelName, tree)?.path.map((n) => n.label).join(' › ') || '';
}

export const channelUrl = (serverUrl: string, teamName: string, channelName: string) => `${serverUrl}/${teamName}/channels/${channelName}`;

/** The purpose without the machine marker lines the server keeps in it (cloud-chat-...). */
export function channelDescription(purpose?: string): string {
    return (purpose || '').split('\n').filter((l) => !l.startsWith('cloud-chat-')).join('\n').trim();
}
