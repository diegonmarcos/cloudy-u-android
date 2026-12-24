// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {filterPreferences} from '@helpers/api/preference';

import {PREF_CATEGORY, PREF_COLLAPSED} from './tree';

describe('c3 tree preferences', () => {
    it('are kept when preferences are stored', () => {
        const prefs = [PREF_COLLAPSED, 'channel_tree', 'channel_feeds'].map((name) => ({category: PREF_CATEGORY, name, user_id: 'u', value: '[]'}));
        expect(filterPreferences(prefs)).toEqual(prefs);
    });
});
