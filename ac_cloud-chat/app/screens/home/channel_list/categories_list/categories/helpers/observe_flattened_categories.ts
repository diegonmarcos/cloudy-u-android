// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {of as of$, combineLatest, type Observable} from 'rxjs';
import {switchMap, map, distinctUntilChanged} from 'rxjs/operators';

import {observeHiddenChannelIds, withoutHidden} from '@c3_groups/hidden';
import {Preferences} from '@constants';
import {CHANNELS_CATEGORY, DMS_CATEGORY, MANAGED_LOCAL_CATEGORY_PREFIX, UNREADS_CATEGORY} from '@constants/categories';
import {getSidebarPreferenceAsBool} from '@helpers/api/preference';
import {filterAndSortMyChannels, makeChannelsMap} from '@helpers/database';
import {queryCategoriesByTeamIds} from '@queries/servers/categories';
import {getChannelById, observeChannelsByLastPostAt, observeNotifyPropsByChannels, queryMyChannelUnreads} from '@queries/servers/channel';
import {queryPreferencesByCategoryAndName, querySidebarPreferences} from '@queries/servers/preference';
import {observeCurrentChannelId, observeLastUnreadChannelId} from '@queries/servers/system';
import {observeDeactivatedUsers} from '@queries/servers/user';
import {
    type ChannelWithMyChannel,
    filterArchivedChannels,
    filterAutoclosedDMs,
    filterManuallyClosedDms,
    getUnreadIds,
    sortChannels,
} from '@utils/categories';

import {arrange, channelInfos, matches, totalsOf, withRowData, PREF_ERRORS, PREF_SORT} from '../../../../../../products/c3_slack/rows';
import {filter$, known$, totals$, type Filter, type Known} from '../../../../../../products/c3_slack/store';
import {BUNDLED_TREE} from '../../../../../../products/c3_tree/bundled';
import {applyTree} from '../../../../../../products/c3_tree/sidebar';
import {type ChatTree, movesFromPreferences, parseCollapsed, PREF_CATEGORY, PREF_COLLAPSED, treeFromPreferences} from '../../../../../../products/c3_tree/tree';

import {flattenCategories, type CategoryData, type FlattenedItem} from './flatten_categories';

import type Database from '@nozbe/watermelondb/Database';
import type CategoryModel from '@typings/database/models/servers/category';
import type ChannelModel from '@typings/database/models/servers/channel';
import type MyChannelModel from '@typings/database/models/servers/my_channel';
import type PreferenceModel from '@typings/database/models/servers/preference';

const observeCategoryChannels = (category: CategoryModel, myChannels: Observable<MyChannelModel[]>) => {
    const channels = category.channels.observeWithColumns(['create_at', 'display_name']);
    const manualSort = category.categoryChannelsBySortOrder.observeWithColumns(['sort_order']);
    return myChannels.pipe(
        switchMap((my) => combineLatest([of$(my), channels, manualSort])),
        map(([my, cs, sorted]) => {
            const channelMap = new Map<string, ChannelModel>(cs.map((c) => [c.id, c]));
            const categoryChannelMap = new Map<string, number>(sorted.map((s) => [s.channelId, s.sortOrder]));
            return my.reduce<ChannelWithMyChannel[]>((result, myChannel) => {
                const channel = channelMap.get(myChannel.id);
                if (channel) {
                    const channelWithMyChannel: ChannelWithMyChannel = {
                        channel,
                        myChannel,
                        sortOrder: categoryChannelMap.get(myChannel.id) || 0,
                    };
                    result.push(channelWithMyChannel);
                }
                return result;
            }, []);
        }),
    );
};

const observeCategoryData = (
    category: CategoryModel,
    database: Database,
    currentUserId: string,
    locale: string,
    isTablet: boolean,
): Observable<CategoryData> => {
    const categoryMyChannels = category.myChannels.observeWithColumns(['last_post_at', 'is_unread', 'message_count', 'mentions_count']);
    const channelsWithMyChannel = observeCategoryChannels(category, categoryMyChannels);
    const currentChannelId = isTablet ? observeCurrentChannelId(database) : of$('');
    const lastUnreadId = isTablet ? observeLastUnreadChannelId(database) : of$(undefined);

    let limit = of$(Preferences.CHANNEL_SIDEBAR_LIMIT_DMS_DEFAULT);
    if (category.type === DMS_CATEGORY) {
        limit = querySidebarPreferences(database, Preferences.CHANNEL_SIDEBAR_LIMIT_DMS).
            observeWithColumns(['value']).pipe(
                switchMap((val) => {
                    return val[0] ? of$(parseInt(val[0].value, 10)) : of$(Preferences.CHANNEL_SIDEBAR_LIMIT_DMS_DEFAULT);
                }),
            );
    }

    const notifyPropsPerChannel = categoryMyChannels.pipe(
        switchMap((mc) => observeNotifyPropsByChannels(database, mc)),
    );

    const hiddenDmPrefs = queryPreferencesByCategoryAndName(database, Preferences.CATEGORIES.DIRECT_CHANNEL_SHOW, undefined, 'false').
        observeWithColumns(['value']);
    const hiddenGmPrefs = queryPreferencesByCategoryAndName(database, Preferences.CATEGORIES.GROUP_CHANNEL_SHOW, undefined, 'false').
        observeWithColumns(['value']);
    const manuallyClosedPrefs = hiddenDmPrefs.pipe(
        switchMap((dms) => combineLatest([of$(dms), hiddenGmPrefs])),
        map(([dms, gms]) => dms.concat(gms)),
    );

    const approxViewTimePrefs = queryPreferencesByCategoryAndName(database, Preferences.CATEGORIES.CHANNEL_APPROXIMATE_VIEW_TIME, undefined).
        observeWithColumns(['value']);
    const openTimePrefs = queryPreferencesByCategoryAndName(database, Preferences.CATEGORIES.CHANNEL_OPEN_TIME, undefined).
        observeWithColumns(['value']);
    const autoclosePrefs = approxViewTimePrefs.pipe(
        switchMap((viewTimes) => combineLatest([of$(viewTimes), openTimePrefs])),
        map(([viewTimes, openTimes]) => viewTimes.concat(openTimes)),
    );

    // Observe category changes (especially collapsed state and sorting)
    const categoryObservable = category.observe().pipe(
        map((c) => ({sorting: c.sorting, collapsed: c.collapsed, type: c.type})),
        distinctUntilChanged((a, b) => a.sorting === b.sorting && a.collapsed === b.collapsed && a.type === b.type),
    );

    const deactivated = (category.type === DMS_CATEGORY) ? observeDeactivatedUsers(database) : of$(undefined);

    return combineLatest([
        channelsWithMyChannel,
        categoryObservable,
        currentChannelId,
        lastUnreadId,
        notifyPropsPerChannel,
        manuallyClosedPrefs,
        autoclosePrefs,
        deactivated,
        limit,
    ]).pipe(
        map(([cwms, catData, channelId, unreadId, notifyProps, manuallyClosedDms, autoclose, deactivatedUsers, maxDms]) => {
            let channelsW = cwms;
            channelsW = filterArchivedChannels(channelsW, channelId);
            channelsW = filterManuallyClosedDms(channelsW, notifyProps, manuallyClosedDms, currentUserId, unreadId);
            channelsW = filterAutoclosedDMs(catData.type, maxDms, currentUserId, channelId, channelsW, autoclose, notifyProps, deactivatedUsers, unreadId);

            const sortedChannels = sortChannels(catData.sorting, channelsW, notifyProps, locale);
            const unreadIds = getUnreadIds(cwms, notifyProps, unreadId);
            const allUnreadChannels = sortedChannels.filter((c) => unreadIds.has(c.id));
            const mentionCounts = new Map(cwms.map((c) => [c.channel.id, c.myChannel.mentionsCount || 0]));

            const unreadCounts = new Map(cwms.filter((c) => unreadIds.has(c.channel.id)).map((c) => [c.channel.id, c.myChannel.messageCount || 0]));

            const mutedIds = new Set(cwms.filter((c) => notifyProps[c.channel.id]?.mark_unread === 'mention').map((c) => c.channel.id));
            const lastPostAts = new Map(cwms.map((c) => [c.channel.id, c.myChannel.lastPostAt || 0]));

            return {
                category,
                mutedIds,
                lastPostAts,
                sortedChannels,
                unreadIds,
                allUnreadChannels,
                mentionCounts,
                unreadCounts,
            };
        }),
    );
};

export type FlattenedCategoriesData = {
    items: FlattenedItem[];
    unreadChannelIds: Set<string>;
};

// Observable for onlyUnreads mode - flat list of unread channels sorted by lastPostAt
const observeFlattenedUnreads = (
    database: Database,
    currentTeamId: string,
    isTablet: boolean,
): Observable<FlattenedCategoriesData> => {
    const getC = (lastUnreadChannelId: string) => getChannelById(database, lastUnreadChannelId);

    const lastUnread = isTablet ? observeLastUnreadChannelId(database).pipe(
        switchMap(getC),
    ) : of$(undefined);

    const myUnreadChannels = queryMyChannelUnreads(database, currentTeamId).observeWithColumns(['last_post_at', 'is_unread']);
    const notifyProps = myUnreadChannels.pipe(switchMap((cs) => observeNotifyPropsByChannels(database, cs)));
    const channels = myUnreadChannels.pipe(switchMap((myChannels) => observeChannelsByLastPostAt(database, myChannels)));
    const channelsMap = channels.pipe(switchMap((cs) => of$(makeChannelsMap(cs))));

    return combineLatest([myUnreadChannels, channelsMap, notifyProps, lastUnread]).pipe(
        map(([myChannels, chMap, nProps, lastUnreadChannel]) => {
            const filtered = filterAndSortMyChannels([myChannels, chMap, nProps]);

            let sortedChannels = filtered;
            if (lastUnreadChannel && isTablet) {
                sortedChannels = filtered.filter((c) => c && c.id !== lastUnreadChannel.id);
                sortedChannels.unshift(lastUnreadChannel);
            }

            const items: FlattenedItem[] = sortedChannels.
                filter((c): c is ChannelModel => c !== null).
                map((channel) => ({
                    type: 'channel',
                    categoryId: UNREADS_CATEGORY,
                    categoryType: UNREADS_CATEGORY,
                    channelId: channel.id,
                    channel,
                }));

            const unreadChannelIds = new Set<string>();
            for (const item of items) {
                if (item.type === 'channel') {
                    unreadChannelIds.add(item.channelId);
                }
            }

            return {items, unreadChannelIds};
        }),
    );
};

/** #2215 the channel tree the sidebar draws: the live one of the cloud_chat/channel_tree preference (written by the server's provisioner),
 *  else the one bundled at build time; and the folders the user collapsed (cloud_chat/tree_collapsed). */
export type TreeState = {tree: ChatTree | null; collapsed: Set<string>; prefs?: Array<{name: string; value: string}>};

export const observeTreeState = (database: Database): Observable<TreeState> => {
    return queryPreferencesByCategoryAndName(database, PREF_CATEGORY).observeWithColumns(['value']).pipe(
        map((prefs) => {
            const list = prefs.map((p) => ({name: p.name, value: p.value}));
            return {
                prefs: list,
                tree: treeFromPreferences(list) || BUNDLED_TREE,
                collapsed: parseCollapsed(list.find((p) => p.name === PREF_COLLAPSED)?.value),
            };
        }),
    );
};

const processCategoriesData = (allCategoriesData: CategoryData[], unreadsOnTopValue: boolean, hiddenChannelIds: Set<string> = new Set(), treeState?: TreeState, filter: Filter = 'all', known: Map<string, Known> = new Map()): FlattenedCategoriesData => {
    // #2163 channels the server marks hidden (town-square, which Mattermost cannot archive) are not drawn in any category.
    const categoriesData = hiddenChannelIds.size ? allCategoriesData.map((catData) => ({
        ...catData,
        sortedChannels: withoutHidden(catData.sortedChannels, hiddenChannelIds),
        allUnreadChannels: withoutHidden(catData.allUnreadChannels, hiddenChannelIds),
    })) : allCategoriesData;

    // #2082 the Channels group is not drawn while it is empty (its channels live in the groups).
    const filtered = filterManagedDuplicates(categoriesData).filter((c) => c.category.type !== CHANNELS_CATEGORY || c.sortedChannels.length > 0);

    const unreadChannelIds = new Set<string>();
    for (const catData of filtered) {
        for (const ch of catData.allUnreadChannels) {
            unreadChannelIds.add(ch.id);
        }
    }

    // #2243 the header totals are of every channel; the filter chip then narrows what is listed
    const infos = channelInfos(filtered);
    const prefs = treeState?.prefs || [];
    totals$.next({...totalsOf(infos, known, prefs), tree: treeState?.tree?.version});
    const keep = (list: ChannelModel[]) => list.filter((ch) => matches(filter, infos.get(ch.id)!, known, prefs));
    const shown = filter === 'all' ? filtered : filtered.map((catData) => ({...catData, sortedChannels: keep(catData.sortedChannels), allUnreadChannels: keep(catData.allUnreadChannels)}));

    let processed = shown;
    if (unreadsOnTopValue) {
        processed = shown.map((catData) => ({
            ...catData,
            sortedChannels: catData.sortedChannels.filter((ch) => !catData.unreadIds.has(ch.id)),
            movedUp: catData.sortedChannels.filter((ch) => catData.unreadIds.has(ch.id)),
        }));
    }

    // #2215 the tree's categories become one nested tree (folders, depth, roll-up), at the place of the first of them
    const withTree = applyTree(processed, treeState?.tree || null, treeState?.collapsed || new Set(), movesFromPreferences(prefs));
    const rows = withRowData(flattenCategories(withTree.rest, unreadsOnTopValue, withTree.tree), infos, known, treeState?.tree || null, Date.now());
    const on = (name: string) => parseCollapsed(prefs.find((p) => p.name === name)?.value);
    const items = arrange(rows, on(PREF_SORT), on(PREF_ERRORS), infos);
    return {items, unreadChannelIds};
};

const filterManagedDuplicates = (categoriesData: CategoryData[]): CategoryData[] => {
    const managedChannelIds = new Set<string>();
    for (const catData of categoriesData) {
        if (catData.category.id.startsWith(MANAGED_LOCAL_CATEGORY_PREFIX)) {
            for (const ch of catData.sortedChannels) {
                managedChannelIds.add(ch.id);
            }
        }
    }

    if (managedChannelIds.size === 0) {
        return categoriesData;
    }

    // #2082 a category whose every channel moved into a group (the default Channels category, the server's own
    // per-user group category) is not drawn as an empty header; the channels stay reachable inside their group.
    return categoriesData.flatMap((catData) => {
        if (catData.category.id.startsWith(MANAGED_LOCAL_CATEGORY_PREFIX)) {
            return [catData];
        }
        const channels = catData.sortedChannels.filter((ch) => !managedChannelIds.has(ch.id));
        if (channels.length === catData.sortedChannels.length) {
            return [catData];
        }
        return channels.length ? [{...catData, sortedChannels: channels}] : [];
    });
};

// Observable for normal mode - categories with headers and grouped channels
const observeFlattenedCategoriesNormal = (
    categories: CategoryModel[],
    database: Database,
    currentUserId: string,
    locale: string,
    isTablet: boolean,
): Observable<FlattenedCategoriesData> => {
    if (categories.length === 0) {
        return of$({items: [], unreadChannelIds: new Set<string>()});
    }

    const unreadsOnTop = querySidebarPreferences(database, Preferences.CHANNEL_SIDEBAR_GROUP_UNREADS).
        observeWithColumns(['value']).
        pipe(
            switchMap((prefs: PreferenceModel[]) => of$(getSidebarPreferenceAsBool(prefs, Preferences.CHANNEL_SIDEBAR_GROUP_UNREADS))),
        );

    const categoryDataObservables = categories.map((category) =>
        observeCategoryData(category, database, currentUserId, locale, isTablet),
    );

    return combineLatest([combineLatest(categoryDataObservables), unreadsOnTop, observeHiddenChannelIds(database), observeTreeState(database), filter$, known$]).pipe(
        map(([categoriesData, unreadsOnTopValue, hiddenChannelIds, treeState, filter, known]) => processCategoriesData(categoriesData, unreadsOnTopValue, hiddenChannelIds, treeState, filter, known.channels)),
        distinctUntilChanged((prev, curr) => {
            if (prev.items.length !== curr.items.length) {
                return false;
            }

            for (let i = 0; i < prev.items.length; i++) {
                const prevItem = prev.items[i];
                const currItem = curr.items[i];

                if (prevItem.type !== currItem.type) {
                    return false;
                }

                if (prevItem.type === 'unreads_header') {
                    continue;
                }

                // #2243 the figures of a row, and the order Sort gives, redraw the list
                if ((prevItem.type === 'folder' || prevItem.type === 'channel') && JSON.stringify(prevItem.row) !== JSON.stringify((currItem as typeof prevItem).row)) {
                    return false;
                }
                if (prevItem.type === 'channel' && currItem.type === 'channel' && prevItem.channelId !== currItem.channelId) {
                    return false;
                }

                if (prevItem.type === 'header' && currItem.type === 'header') {
                    if (prevItem.categoryId !== currItem.categoryId) {
                        return false;
                    }
                } else if (prevItem.type === 'folder' && currItem.type === 'folder') {
                    if (prevItem.nodeId !== currItem.nodeId || prevItem.collapsed !== currItem.collapsed || prevItem.unread !== currItem.unread ||
                        prevItem.mentions !== currItem.mentions || prevItem.count !== currItem.count || prevItem.label !== currItem.label ||
                        prevItem.unreadCount !== currItem.unreadCount || prevItem.channelIds.join() !== currItem.channelIds.join()) {
                        return false;
                    }
                } else if (prevItem.type === 'channel' && currItem.type === 'channel') {
                    if (prevItem.channelId !== currItem.channelId || prevItem.depth !== currItem.depth) {
                        return false;
                    }
                }
            }

            // Check if unread IDs changed
            if (prev.unreadChannelIds.size !== curr.unreadChannelIds.size) {
                return false;
            }

            for (const id of prev.unreadChannelIds) {
                if (!curr.unreadChannelIds.has(id)) {
                    return false;
                }
            }

            return true;
        }),
    );
};

const sortCategories = (categories: CategoryModel[]) => {
    return categories.sort((a, b) => a.sortOrder - b.sortOrder);
};

// Routes to the appropriate observable based on onlyUnreads mode
export const observeFlattenedCategories = (
    database: Database,
    currentUserId: string,
    locale: string,
    isTablet: boolean,
    onlyUnreads: boolean,
    currentTeamId: string,
): Observable<FlattenedCategoriesData> => {
    if (onlyUnreads) {
        return observeFlattenedUnreads(database, currentTeamId, isTablet);
    }

    // Observe categories for the current team
    const categories = queryCategoriesByTeamIds(database, [currentTeamId]).observeWithColumns(['sort_order', 'collapsed']);

    return categories.pipe(
        switchMap((cats) => observeFlattenedCategoriesNormal(sortCategories(cats), database, currentUserId, locale, isTablet)),
    );
};
