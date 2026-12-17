// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {HIDDEN_MARKER, isHiddenPurpose, withoutHidden} from './hidden';

describe('hidden channel marker (#2163)', () => {
    it('is the exact marker line the provisioner writes', () => {
        expect(HIDDEN_MARKER).toBe('cloud-chat-hidden:');
        expect(isHiddenPurpose('cloud-chat-hidden:1')).toBe(true);
        expect(isHiddenPurpose('Town Square\ncloud-chat-hidden:1')).toBe(true);
        expect(isHiddenPurpose('  cloud-chat-hidden:1  ')).toBe(true);
    });

    it('is not hidden without the marker, with another version, or when only mentioned in text', () => {
        expect(isHiddenPurpose('')).toBe(false);
        expect(isHiddenPurpose(undefined)).toBe(false);
        expect(isHiddenPurpose(null)).toBe(false);
        expect(isHiddenPurpose('cloud-chat-hidden:2')).toBe(false);
        expect(isHiddenPurpose('see cloud-chat-hidden:1 for details')).toBe(false);
        expect(isHiddenPurpose('cloud-chat-group:{"v":1}')).toBe(false);
    });

    it('drops only the hidden ids and keeps the list when nothing is hidden', () => {
        const list = [{id: 'a'}, {id: 'b'}, {id: 'c'}];
        expect(withoutHidden(list, new Set(['b'])).map((c) => c.id)).toEqual(['a', 'c']);
        expect(withoutHidden(list, new Set())).toBe(list);
        expect(withoutHidden(list, new Set(['zzz']))).toHaveLength(3);
    });
});
