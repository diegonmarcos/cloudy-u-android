// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {canAdd, canMark, doneCount, parseC3CheckList} from './checklist';

const props = (over: Record<string, unknown> = {}) => ({
    c3_checklist: {
        v: 1,
        cid: 'x',
        title: 'Release',
        created_by: 'ann',
        others_add: false,
        others_mark: true,
        tasks: [{id: 1, text: 'build', done_by: 'bob', done_at: 1}, {id: 2, text: 'ship', done_by: null, done_at: null}],
        ...over,
    },
});

describe('c3 check list', () => {
    it('parses the bridge props and counts the done tasks', () => {
        const list = parseC3CheckList(props())!;
        expect(list.tasks.map((t) => t.doneBy)).toEqual(['bob', null]);
        expect(doneCount(list)).toBe(1);
    });

    it('is null for another post, version or a broken task', () => {
        expect(parseC3CheckList({})).toBeNull();
        expect(parseC3CheckList(props({v: 2}))).toBeNull();
        expect(parseC3CheckList(props({tasks: [{id: 'a'}]}))).toBeNull();
    });

    it('lets others mark or add only when the author allowed it', () => {
        const list = parseC3CheckList(props())!;
        expect([canMark(list, 'bob'), canAdd(list, 'bob'), canAdd(list, 'ann')]).toEqual([true, false, true]);
        expect(canMark(parseC3CheckList(props({others_mark: false}))!, 'bob')).toBe(false);
    });
});
