// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// Cloud Chat hidden channels (#2163): the server declares (build.json chat_groups.hidden_channels, written by the
// bridge's provisioner) that a channel the phone must not draw in the sidebar, by ONE marker line in the channel purpose:
// `cloud-chat-hidden:1`. Mattermost cannot delete or archive town-square, so this is how it leaves the sidebar. The channel
// itself, its members and its history stay; it is only not listed, and it still opens by search or link.

import {Q} from '@nozbe/watermelondb';
import {distinctUntilChanged, map} from 'rxjs/operators';

import {MM_TABLES} from '@constants/database';

import type {Database} from '@nozbe/watermelondb';
import type ChannelInfoModel from '@typings/database/models/servers/channel_info';

export const HIDDEN_MARKER = 'cloud-chat-hidden:';

/** True when a channel purpose carries the hidden marker line (version 1). */
export function isHiddenPurpose(purpose?: string | null): boolean {
    if (!purpose) {
        return false;
    }
    return purpose.split('\n').some((line) => line.trim() === `${HIDDEN_MARKER}1`);
}

/** The categories' channel lists without the hidden channels; the same list when nothing is hidden. */
export function withoutHidden<T extends {id: string}>(channels: T[], hidden: Set<string>): T[] {
    return hidden.size ? channels.filter((c) => !hidden.has(c.id)) : channels;
}

const sameSet = (a: Set<string>, b: Set<string>) => a.size === b.size && [...a].every((x) => b.has(x));

/** The ids of every channel whose purpose carries the hidden marker, live. */
export const observeHiddenChannelIds = (database: Database) => {
    return database.get<ChannelInfoModel>(MM_TABLES.SERVER.CHANNEL_INFO).query(
        Q.where('purpose', Q.like(`%${Q.sanitizeLikeString(HIDDEN_MARKER)}%`)),
    ).observeWithColumns(['purpose']).pipe(
        map((infos) => new Set(infos.filter((i) => isHiddenPurpose(i.purpose)).map((i) => i.id))),
        distinctUntilChanged(sameSet),
    );
};
