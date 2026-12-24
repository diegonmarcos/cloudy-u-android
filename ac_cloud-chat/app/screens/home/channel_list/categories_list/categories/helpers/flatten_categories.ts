// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {UNREADS_CATEGORY} from '@constants/categories';

import type {FolderData, RowData} from '../../../../../../products/c3_slack/rows';
import type CategoryModel from '@typings/database/models/servers/category';
import type ChannelModel from '@typings/database/models/servers/channel';

// #2215 'folder' is a node of the channel tree (app/products/c3_tree): it nests (depth), collapses per node id and rolls up the unread and
// mention state of everything below it. A channel row of the tree carries its depth and indent; every other row is depth 0, as before.
export type FlattenedItem =
    | {type: 'unreads_header'}
    | {type: 'header'; categoryId: string; category: CategoryModel}
    | {type: 'folder'; nodeId: string; label: string; depth: number; indent: number; breadcrumb: string; collapsed: boolean; unread: boolean; mentions: number; count: number; unreadCount: number; channelIds: string[]; row?: FolderData}
    | {type: 'channel'; categoryId: string; categoryType: string; channelId: string; channel: ChannelModel; depth?: number; indent?: number; row?: RowData};

export type CategoryData = {
    category: CategoryModel;
    sortedChannels: ChannelModel[];
    unreadIds: Set<string>;
    allUnreadChannels: ChannelModel[];
    mentionCounts?: Map<string, number>; // #2215 the mentions per channel, for the folder roll-up
    unreadCounts?: Map<string, number>; // #2243 the unread messages per channel, for the folder count
    mutedIds?: Set<string>; // #2243 the dense rows: muted channels and the last post time of each
    lastPostAts?: Map<string, number>;
    movedUp?: ChannelModel[]; // #2243 the channels the Unreads section took: still counted by their folders
};

/** #2215 the tree's rows and the category index they stand at (the first of the tree's projection categories). */
export type TreeInsert = {index: number; items: FlattenedItem[]};

export const keyExtractor = (item: FlattenedItem): string => {
    if (item.type === 'unreads_header') {
        return 'unreads_header';
    }
    if (item.type === 'folder') {
        return `f:${item.nodeId}`;
    }
    return item.type === 'header' ? `h:${item.categoryId}` : `c:${item.channelId}`;
};

export const getItemType = (item: FlattenedItem): 'unreads_header' | 'header' | 'folder' | 'channel' => {
    return item.type;
};

export const flattenCategories = (
    categoriesData: CategoryData[],
    unreadsOnTop: boolean,
    tree?: TreeInsert,
): FlattenedItem[] => {
    const result: FlattenedItem[] = [];

    if (unreadsOnTop) {
        const allUnreadChannels: ChannelModel[] = [];
        const seenChannelIds = new Set<string>();

        for (const {allUnreadChannels: categoryUnreads} of categoriesData) {
            for (const channel of categoryUnreads) {
                if (!seenChannelIds.has(channel.id)) {
                    seenChannelIds.add(channel.id);
                    allUnreadChannels.push(channel);
                }
            }
        }

        if (allUnreadChannels.length > 0) {
            result.push({type: 'unreads_header'});

            for (const channel of allUnreadChannels) {
                result.push({
                    type: 'channel',
                    categoryId: UNREADS_CATEGORY,
                    categoryType: UNREADS_CATEGORY,
                    channelId: channel.id,
                    channel,
                });
            }
        }
    }

    let treeDrawn = false;
    for (const [index, {category, sortedChannels, unreadIds}] of categoriesData.entries()) {
        if (tree && !treeDrawn && index >= tree.index) {
            result.push(...tree.items);
            treeDrawn = true;
        }
        result.push({
            type: 'header',
            categoryId: category.id,
            category,
        });

        const channelsToShow = category.collapsed? sortedChannels.filter((channel) => unreadIds.has(channel.id)): sortedChannels;

        for (const channel of channelsToShow) {
            result.push({
                type: 'channel',
                categoryId: category.id,
                categoryType: category.type,
                channelId: channel.id,
                channel,
            });
        }
    }
    if (tree && !treeDrawn) {
        result.push(...tree.items);
    }

    return result;
};
