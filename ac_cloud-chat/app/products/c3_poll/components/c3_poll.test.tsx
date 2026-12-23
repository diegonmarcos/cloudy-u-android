// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {act, fireEvent} from '@testing-library/react-native';
import React from 'react';

import {postActionWithCookie} from '@actions/remote/integrations';
import {Preferences} from '@constants';
import {renderWithIntlAndTheme} from '@test/intl-test-helper';

import C3Poll from './c3_poll';

jest.mock('@actions/remote/integrations', () => ({postActionWithCookie: jest.fn(() => Promise.resolve({data: {}}))}));
jest.mock('@context/server', () => ({useServerUrl: () => 'https://chat.test'}));

const props = (over: Record<string, unknown> = {}) => ({
    c3_poll: {v: 1, poll_id: 'p1', telegram_poll_id: null, question: 'Lunch?', options: ['Pizza', 'Sushi'], multiple: false, closed: false, votes: {}, ...over},
    attachments: [{actions: [{id: 'opt0'}, {id: 'opt1'}]}],
});

const draw = (p: unknown) => renderWithIntlAndTheme(
    <C3Poll
        postId='post1'
        props={p}
        username='ann'
        theme={Preferences.THEMES.denim}
    />,
);

describe('c3_poll component', () => {
    beforeEach(() => jest.mocked(postActionWithCookie).mockClear());

    it('sends a single choice vote on a tap and shows the tally with my name', async () => {
        const {getByTestId, queryByTestId} = draw(props());
        expect(queryByTestId('c3_poll.post1.voters.1')).toBeNull();
        await act(async () => {
            fireEvent.press(getByTestId('c3_poll.post1.option.1'));
        });
        expect(postActionWithCookie).toHaveBeenCalledWith('https://chat.test', 'post1', 'opt1', '');
        expect(getByTestId('c3_poll.post1.voters.1')).toHaveTextContent('ann');
    });

    it('presses every ticked option of a multiple-choice poll on Vote', async () => {
        const {getByTestId} = draw(props({multiple: true}));
        fireEvent.press(getByTestId('c3_poll.post1.option.0'));
        fireEvent.press(getByTestId('c3_poll.post1.option.1'));
        expect(postActionWithCookie).not.toHaveBeenCalled();
        await act(async () => {
            fireEvent.press(getByTestId('c3_poll.post1.vote'));
        });
        expect(jest.mocked(postActionWithCookie).mock.calls.map((c) => c[2])).toEqual(['opt0', 'opt1']);
    });

    it('lists the voters of each option and marks a closed poll', () => {
        const {getByTestId, getByText} = draw(props({closed: true, votes: {0: ['bob', 'cy']}}));
        expect(getByTestId('c3_poll.post1.voters.0')).toHaveTextContent('bob, cy');
        expect(getByText(/Closed/)).toBeTruthy();
    });
});
