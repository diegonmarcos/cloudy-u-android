// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import Clipboard from '@react-native-clipboard/clipboard';
import {fireEvent} from '@testing-library/react-native';
import React from 'react';

import {renderWithIntlAndTheme} from '@test/intl-test-helper';

import C3Info from './c3_info';

jest.mock('@react-native-clipboard/clipboard', () => ({setString: jest.fn()}));

describe('channel info fields', () => {
    it('shows every field and copies the pressed value', () => {
        const {getByTestId, getByText} = renderWithIntlAndTheme(
            <C3Info
                name='c3-stores-1-src-commits'
                display='C3-Stores: Commits'
                group='C3 › C3-STORES'
                createdAt={1700000000000}
                createdBy='diego'
                description='Commits'
                chatUrl='https://chat.test/team/channels/commits'
                subscribers={3}
                feeds={['https://github.com/u.atom', 'https://r/c/t.atom']}
                routing=''
                notify='mobile default · muted no'
            />,
        );
        for (const label of ['Name', 'Display', 'Group', 'Description', 'Created', 'Chat URL', 'Subscribers', 'RSS 1', 'RSS 2', 'Routing', 'Notify']) {
            expect(getByText(label)).toBeTruthy();
        }
        fireEvent.press(getByTestId('channel_info.c3.rss2'));
        expect(Clipboard.setString).toHaveBeenCalledWith('https://r/c/t.atom');
    });
});
