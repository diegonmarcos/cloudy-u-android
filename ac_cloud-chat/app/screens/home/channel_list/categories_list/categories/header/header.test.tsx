// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {Database, Q} from '@nozbe/watermelondb';
import {fireEvent} from '@testing-library/react-native';
import React from 'react';
import {Alert} from 'react-native';

import * as bulk from '@actions/remote/category_bulk';

import {MM_TABLES} from '@constants/database';
import {renderWithIntlAndTheme} from '@test/intl-test-helper';
import TestHelper from '@test/test_helper';

import CategoryHeader from './header';

import type CategoryModel from '@typings/database/models/servers/category';

describe('components/channel_list/categories/header', () => {
    let database: Database;
    let category: CategoryModel;
    beforeAll(async () => {
        const server = await TestHelper.setupServerDatabase();

        database = server.database;
        const categories = await database.get<CategoryModel>(MM_TABLES.SERVER.CATEGORY).query(
            Q.take(1),
        ).fetch();

        category = categories[0];
    });

    // Skipping this test because the snapshot became too big and
    // it errors out.
    it.skip('should match snapshot', () => {
        const wrapper = renderWithIntlAndTheme(
            <CategoryHeader
                category={category}
                hasChannels={true}
            />,
        );
        expect(wrapper.toJSON()).toMatchSnapshot();
    });

    it('shows the section unread sum', () => {
        const wrapper = renderWithIntlAndTheme(
            <CategoryHeader
                category={category}
                hasChannels={true}
                unreadCount={12}
            />,
        );
        expect(wrapper.getByTestId(`channel_list.category_header.${category.type}.unread_sum`).props.children).toBe(12);
    });

    it('long-press menu runs Mark all read, All Mute and All Unmute', () => {
        const read = jest.spyOn(bulk, 'markCategoryRead').mockResolvedValue({count: 0, failed: 0});
        const mute = jest.spyOn(bulk, 'setCategoryMuted').mockResolvedValue({count: 0, failed: 0});
        const alert = jest.spyOn(Alert, 'alert').mockImplementation(() => undefined);
        const wrapper = renderWithIntlAndTheme(
            <CategoryHeader
                category={category}
                hasChannels={true}
            />,
        );
        fireEvent(wrapper.getByTestId(`channel_list.category_header.${category.type}.collapsed.${category.collapsed}`), 'longPress');
        const buttons = alert.mock.calls[0][2]!;
        expect(buttons.map((b) => b.text)).toEqual(['Mark all read', 'All Mute', 'All Unmute', 'Cancel']);
        buttons[0].onPress!();
        buttons[1].onPress!();
        buttons[2].onPress!();
        expect(read).toHaveBeenCalledTimes(1);
        expect(mute).toHaveBeenNthCalledWith(1, expect.anything(), category, true);
        expect(mute).toHaveBeenNthCalledWith(2, expect.anything(), category, false);
    });
});
