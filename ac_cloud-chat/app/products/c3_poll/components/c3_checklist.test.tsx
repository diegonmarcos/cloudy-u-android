// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {fireEvent} from '@testing-library/react-native';
import React from 'react';

import {postActionWithCookie} from '@actions/remote/integrations';
import {Preferences} from '@constants';
import {renderWithIntlAndTheme} from '@test/intl-test-helper';

import C3CheckList from './c3_checklist';

jest.mock('@actions/remote/integrations', () => ({postActionWithCookie: jest.fn(() => Promise.resolve({data: {}}))}));
jest.mock('@context/server', () => ({useServerUrl: () => 'https://chat.test'}));

const props = (othersMark: boolean) => ({
    c3_checklist: {
        v: 1,
        title: 'Release',
        created_by: 'ann',
        others_add: true,
        others_mark: othersMark,
        tasks: [{id: 1, text: 'build', done_by: 'bob'}, {id: 2, text: 'ship', done_by: null}],
    },
});

const draw = (othersMark: boolean) => renderWithIntlAndTheme(
    <C3CheckList
        postId='post1'
        props={props(othersMark)}
        username='bob'
        theme={Preferences.THEMES.denim}
    />,
);

describe('c3_checklist component', () => {
    beforeEach(() => jest.mocked(postActionWithCookie).mockClear());

    it('shows who ticked what and presses the task or add button', () => {
        const {getByTestId, getByText} = draw(true);
        expect(getByTestId('c3_checklist.post1.who.1')).toHaveTextContent('bob');
        expect(getByText('1 of 2 completed')).toBeTruthy();
        fireEvent.press(getByTestId('c3_checklist.post1.task.2'));
        fireEvent.press(getByTestId('c3_checklist.post1.add'));
        expect(jest.mocked(postActionWithCookie).mock.calls.map((c) => c[2])).toEqual(['task2', 'addtask']);
    });

    it('does not tick when the author did not allow it', () => {
        const {getByTestId} = draw(false);
        fireEvent.press(getByTestId('c3_checklist.post1.task.2'));
        expect(postActionWithCookie).not.toHaveBeenCalled();
    });
});
