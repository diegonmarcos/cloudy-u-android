// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {
    ALL_TOPIC_ID, buildGroupMarker, buildGroups, checkGroupName, checkTopicLabel, desiredGroupCategories, diffGroupCategories,
    newGroupTopic, newTopicOfGroup, nextTopicOrder, parseGroupMarker, purposeWithMarker, railItems, slugify, sortTopics, uniqueSlug,
} from './group';

const PREFIX = 'mm_managed:';
// exactly what the bridge writes (ensure_groups, key order of group_marker)
const SUMMARY = 'cloud-chat-group:{"v":1,"g":"c3-bot","gn":"C3 Bot","t":"summary","l":"Summary","o":1,"i":"#","pin":true,"gen":true,"ca":false}';
const QUESTIONS = 'cloud-chat-group:{"v":1,"g":"c3-bot","gn":"C3 Bot","t":"questions","l":"Questions","o":2,"i":"🎙","pin":false,"gen":false,"ca":false}';
const APPROVALS = 'cloud-chat-group:{"v":1,"g":"c3-bot","gn":"C3 Bot","t":"approvals","l":"Approvals","o":3,"i":"🛡","pin":false,"gen":false,"ca":false}';
const TOWN = 'Town Square\ncloud-chat-group:{"v":1,"g":"general","gn":"General","t":"town-square","l":"Town Square","o":1,"i":"","pin":true,"gen":true,"ca":true}';

describe('marker', () => {
    it('parses the bridge marker, also after a purpose text', () => {
        expect(parseGroupMarker(SUMMARY)).toEqual({v: 1, g: 'c3-bot', gn: 'C3 Bot', t: 'summary', l: 'Summary', o: 1, i: '#', pin: true, gen: true, ca: false});
        expect(parseGroupMarker(TOWN)?.ca).toBe(true);
        expect(parseGroupMarker(`Overview of everything\n${QUESTIONS}`)?.t).toBe('questions');
    });

    it('is no marker when absent, broken, or of another version', () => {
        expect(parseGroupMarker('')).toBeNull();
        expect(parseGroupMarker(undefined)).toBeNull();
        expect(parseGroupMarker('just a purpose')).toBeNull();
        expect(parseGroupMarker('cloud-chat-group:{broken')).toBeNull();
        expect(parseGroupMarker(SUMMARY.replace('"v":1', '"v":2'))).toBeNull();
        expect(parseGroupMarker('cloud-chat-group:{"v":1,"g":"","gn":"x","t":"a","l":"A","o":1}')).toBeNull();
    });

    it('builds the same line the bridge writes (key order is the contract)', () => {
        expect(buildGroupMarker({g: 'c3-bot', gn: 'C3 Bot', t: 'summary', l: 'Summary', o: 1, i: '#', pin: true, gen: true, ca: false})).toBe(SUMMARY);
    });
});

describe('groups', () => {
    const sources = [
        {channelId: 'q', purpose: QUESTIONS}, {channelId: 'a', purpose: APPROVALS}, {channelId: 's', purpose: SUMMARY},
        {channelId: 't', purpose: TOWN}, {channelId: 'x', purpose: 'plain channel'},
    ];

    it('groups the topic channels, the catch-all last, a plain channel in none', () => {
        const groups = buildGroups(sources);
        expect(groups.map((g) => g.slug)).toEqual(['c3-bot', 'general']);
        expect(groups[0].topics.map((t) => t.channelId)).toEqual(['s', 'q', 'a']);
        expect(groups[1].catchAll).toBe(true);
        expect(groups.flatMap((g) => g.topics.map((t) => t.channelId))).not.toContain('x');
    });

    it('puts the pinned topic first whatever its order, then orders by o', () => {
        const sorted = sortTopics([{pin: false, o: 1, l: 'B'}, {pin: true, o: 9, l: 'Z'}, {pin: false, o: 1, l: 'A'}]);
        expect(sorted.map((t) => t.l)).toEqual(['Z', 'A', 'B']);
    });

    it('the rail is All then the topics, with unread and mentions, archived topics left out', () => {
        const group = buildGroups(sources)[0];
        const items = railItems(group, {q: {unread: true, mentions: 2, archived: false}, a: {unread: false, mentions: 0, archived: true}});
        expect(items.map((i) => i.id)).toEqual([ALL_TOPIC_ID, 's', 'q']);
        expect(items[0]).toMatchObject({label: 'All', unread: true, mentions: 2});
        expect(items[1]).toMatchObject({label: 'Summary', pinned: true, icon: '#'});
        expect(items[2]).toMatchObject({unread: true, mentions: 2});
    });

    it('keeps every topic of the declared group (parity: nothing is dropped)', () => {
        const group = buildGroups(sources)[0];
        expect(railItems(group, {}).length).toBe(1 + group.topics.length);
    });
});

describe('creating', () => {
    it('slugs are url-safe, unique and never empty', () => {
        expect(slugify('Café Ops!')).toBe('cafe-ops');
        expect(uniqueSlug('Ops', ['ops', 'ops-2'])).toBe('ops-3');
        expect(uniqueSlug('日本', [], 'group')).toBe('group');
    });

    it('Add a Group makes a pinned General topic in order 1', () => {
        const made = newGroupTopic('Home Lab', ['c3-bot']);
        expect(made).toMatchObject({slug: 'home-lab', channelName: 'home-lab--general', displayName: 'General'});
        expect(parseGroupMarker(made.marker)).toMatchObject({g: 'home-lab', gn: 'Home Lab', t: 'general', o: 1, pin: true, gen: true, ca: false});
    });

    it('New Topic takes the next order and a free slug', () => {
        const group = {slug: 'c3-bot', name: 'C3 Bot', topics: [{t: 'summary', o: 1}, {t: 'done', o: 6}]};
        expect(nextTopicOrder(group.topics)).toBe(7);
        const made = newTopicOfGroup(group, 'Done', '✅');
        expect(made.channelName).toBe('c3-bot--done-2');
        expect(parseGroupMarker(made.marker)).toMatchObject({t: 'done-2', l: 'Done', o: 7, i: '✅', pin: false});
    });

    it('the purpose never passes 250 runes and keeps one marker', () => {
        const marker = buildGroupMarker({g: 'g', gn: 'G', t: 't', l: 'T', o: 1, i: '', pin: false, gen: false, ca: false});
        expect(purposeWithMarker('about', marker)).toBe(`about\n${marker}`);
        expect(purposeWithMarker(`old\n${marker}`, marker)).toBe(`old\n${marker}`);
        expect(Array.from(purposeWithMarker('x'.repeat(400), marker)!).length).toBeLessThanOrEqual(250);
        expect(purposeWithMarker('', 'cloud-chat-group:' + 'y'.repeat(300))).toBeNull();
    });

    it('checks names', () => {
        expect(checkGroupName('  ', [])).toEqual({ok: false, reason: 'empty'});
        expect(checkGroupName('c3 bot', ['C3 Bot'])).toEqual({ok: false, reason: 'taken'});
        expect(checkGroupName('x'.repeat(31), [])).toEqual({ok: false, reason: 'too_long'});
        expect(checkGroupName('Home', ['C3 Bot'])).toEqual({ok: true});
        expect(checkTopicLabel('Done', ['done'])).toEqual({ok: false, reason: 'taken'});
        expect(checkTopicLabel('Ideas', ['done'])).toEqual({ok: true});
    });
});

describe('sidebar categories', () => {
    const groups = buildGroups([
        {channelId: 'q', purpose: QUESTIONS}, {channelId: 's', purpose: SUMMARY}, {channelId: 't', purpose: TOWN},
    ]);
    const order = (i: number) => (-1000 + i) * 10;

    it('one local category per group, channels in rail order, collapsed state kept', () => {
        const wanted = desiredGroupCategories(groups, 'team1', PREFIX, {'mm_managed:team1:c3group:c3-bot': true}, order);
        expect(wanted.map((c) => [c.display_name, c.channel_ids, c.collapsed])).toEqual([['C3 Bot', ['s', 'q'], true], ['General', ['t'], false]]);
        expect(wanted[0].id).toBe('mm_managed:team1:c3group:c3-bot');
    });

    it('writes nothing when already equal, repairs a pruned or changed category, drops a vanished group', () => {
        const wanted = desiredGroupCategories(groups, 'team1', PREFIX, {}, order);
        const same = wanted.map((w) => ({id: w.id, display_name: w.display_name, sort_order: w.sort_order, channel_ids: w.channel_ids}));
        expect(diffGroupCategories(wanted, same, 'team1', PREFIX)).toEqual({upsert: [], remove: []});
        expect(diffGroupCategories(wanted, [], 'team1', PREFIX).upsert.length).toBe(2);
        const changed = [{...same[0], channel_ids: ['s']}, same[1]];
        expect(diffGroupCategories(wanted, changed, 'team1', PREFIX).upsert.map((c) => c.id)).toEqual([wanted[0].id]);
        const gone = [...same, {id: 'mm_managed:team1:c3group:old', display_name: 'Old', sort_order: 0, channel_ids: []}, {id: 'mm_managed:team1:other', display_name: 'Server managed', sort_order: 0, channel_ids: []}];
        expect(diffGroupCategories(wanted, gone, 'team1', PREFIX).remove).toEqual(['mm_managed:team1:c3group:old']);
    });
});
