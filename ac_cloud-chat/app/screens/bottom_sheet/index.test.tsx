// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2322 the sheet of a long press closes on a tap outside it and on Back, and the tap never reaches the row underneath.

import React from 'react';
import {BackHandler, Text} from 'react-native';

import {Screens} from '@constants';
import {dismissModal} from '@screens/navigation';
import NavigationStore from '@store/navigation_store';
import {renderWithIntlAndTheme} from '@test/intl-test-helper';

import BottomSheet from './index';

const mockSheetClose = jest.fn();
const mockBackdrop = jest.fn();
const mockSheet = jest.fn();

type MockSheetProps = {backdropComponent: string; children: unknown};

jest.mock('@gorhom/bottom-sheet', () => {
    const react = require('react');
    const {View} = require('react-native');
    return {
        __esModule: true,
        default: react.forwardRef((props: MockSheetProps, ref: unknown) => {
            react.useImperativeHandle(ref, () => ({close: mockSheetClose}));
            mockSheet(props);
            return react.createElement(View, null, react.createElement(props.backdropComponent, {}), props.children);
        }),
        BottomSheetBackdrop: (props: unknown) => {
            mockBackdrop(props);
            return null;
        },
        BottomSheetView: View,
        BottomSheetScrollView: View,
    };
});
jest.mock('@hooks/device', () => ({useIsTablet: () => false}));
jest.mock('@hooks/navigation_button_pressed', () => jest.fn());
jest.mock('@managers/security_manager', () => ({getShieldScreenId: jest.fn()}));

describe('long-press sheet dismissal', () => {
    const show = () => renderWithIntlAndTheme(
        <BottomSheet
            componentId={Screens.BOTTOM_SHEET}
            renderContent={() => <Text>{'menu'}</Text>}
        />,
    );

    it('a tap outside closes the sheet and is not passed through', () => {
        show();
        expect(mockBackdrop).toHaveBeenLastCalledWith(expect.objectContaining({pressBehavior: 'close', enableTouchThrough: false}));
        mockSheet.mock.calls.at(-1)![0].onClose();
        expect(dismissModal).toHaveBeenCalledWith({componentId: Screens.BOTTOM_SHEET});
    });

    it('Back closes the sheet and is consumed', () => {
        const listen = jest.spyOn(BackHandler, 'addEventListener').mockReturnValue({remove: jest.fn()});
        jest.spyOn(NavigationStore, 'getVisibleScreen').mockReturnValue(Screens.BOTTOM_SHEET);
        show();
        const back = listen.mock.calls.at(-1)![1];
        expect(back()).toBe(true);
        expect(mockSheetClose).toHaveBeenCalled();
    });
});
