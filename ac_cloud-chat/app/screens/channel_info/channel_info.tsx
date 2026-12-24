// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import React, {useCallback, useState} from 'react';
import {ScrollView, View} from 'react-native';
import {type Edge, SafeAreaView} from 'react-native-safe-area-context';

import ChannelActions from '@components/channel_actions';
import CopyRssBox from '@components/channel_actions/copy_rss_box';
import ChannelBookmarks from '@components/channel_bookmarks';
import {General} from '@constants';
import {useServerUrl} from '@context/server';
import {ThemeContext, useTheme} from '@context/theme';
import useAndroidHardwareBackHandler from '@hooks/android_back_handler';
import useNavButtonPressed from '@hooks/navigation_button_pressed';
import SecurityManager from '@managers/security_manager';
import {dismissModal} from '@screens/navigation';
import {changeOpacity, makeStyleSheetFromTheme} from '@utils/theme';

import {slackTheme} from '../../products/c3_slack/palette';

import ChannelInfoAppBindings from './app_bindings';
import C3Info, {Head} from './c3_info';
import DestructiveOptions from './destructive_options';
import Extra from './extra';
import Options from './options';
import Title from './title';

import type {Tab} from './c3_info/c3_head';
import type {AvailableScreens} from '@typings/screens/navigation';

type Props = {
    canAddBookmarks: boolean;
    channelId: string;
    closeButtonId: string;
    componentId: AvailableScreens;
    isBookmarksEnabled: boolean;
    isCallsEnabledInChannel: boolean;
    isPlaybooksEnabled: boolean;
    groupCallsAllowed: boolean;
    canManageMembers: boolean;
    isCRTEnabled: boolean;
    type?: ChannelType;
    hasChannelSettingsActions: boolean;
    isAutotranslationEnabledForThisChannel: boolean;
    channelDisplayName: string;
}

const edges: Edge[] = ['bottom', 'left', 'right'];

const getStyleSheet = makeStyleSheetFromTheme((theme: Theme) => ({
    content: {
        paddingHorizontal: 12,
        paddingBottom: 16,
        backgroundColor: theme.centerChannelBg,
    },
    flex: {
        flex: 1,
        backgroundColor: theme.centerChannelBg,
    },
    separator: {
        height: 1,
        backgroundColor: changeOpacity(theme.centerChannelColor, 0.08),
        marginVertical: 8,
    },
}));

const ChannelInfo = ({
    canAddBookmarks,
    canManageMembers,
    channelId,
    closeButtonId,
    componentId,
    isBookmarksEnabled,
    isCallsEnabledInChannel,
    isPlaybooksEnabled,
    groupCallsAllowed,
    isCRTEnabled,
    type,
    hasChannelSettingsActions,
    isAutotranslationEnabledForThisChannel,
    channelDisplayName,
}: Props) => {
    const theme = slackTheme(useTheme());
    const serverUrl = useServerUrl();
    const styles = getStyleSheet(theme);
    const [tab, setTab] = useState<Tab>('about');
    const isDM = type === General.DM_CHANNEL;
    const isMessage = isDM || type === General.GM_CHANNEL;

    // NOTE: isCallsEnabledInChannel will be true/false (not undefined) based on explicit state + the DefaultEnabled system setting
    //   which comes from observeIsCallsEnabledInChannel
    let callsAvailable = isCallsEnabledInChannel;
    if (!groupCallsAllowed && type !== General.DM_CHANNEL) {
        callsAvailable = false;
    }

    const onPressed = useCallback(() => {
        return dismissModal({componentId});
    }, [componentId]);

    useNavButtonPressed(closeButtonId, componentId, onPressed, [onPressed]);
    useAndroidHardwareBackHandler(componentId, onPressed);

    return (
        <ThemeContext.Provider value={theme}>
            <View
                style={styles.flex}
                nativeID={SecurityManager.getShieldScreenId(componentId)}
            >
                <SafeAreaView
                    edges={edges}
                    style={styles.flex}
                    testID='channel_info.screen'
                >
                    <ScrollView
                        bounces={true}
                        alwaysBounceVertical={false}
                        contentContainerStyle={styles.content}
                        testID='channel_info.scroll_view'
                    >
                        {isMessage &&
                            <Title
                                channelId={channelId}
                                type={type}
                            />
                        }
                        <Head
                            channelId={channelId}
                            isDM={isDM}
                            title={!isMessage}
                            tab={tab}
                            onTab={setTab}
                        >
                            <ChannelActions
                                channelId={channelId}
                                inModal={true}
                                dismissChannelInfo={onPressed}
                                callsEnabled={callsAvailable}
                                testID='channel_info.channel_actions'
                                extra={<CopyRssBox channelId={channelId}/>}
                            />
                        </Head>
                        {tab === 'about' &&
                            <>
                                {isBookmarksEnabled &&
                                    <ChannelBookmarks
                                        channelId={channelId}
                                        canAddBookmarks={canAddBookmarks}
                                        showInInfo={true}
                                    />
                                }
                                <C3Info channelId={channelId}/>
                                <Extra channelId={channelId}/>
                            </>
                        }
                        {tab === 'feeds' &&
                            <C3Info
                                channelId={channelId}
                                section='feeds'
                            />
                        }
                        {tab !== 'about' && tab !== 'feeds' &&
                            <Options
                                section={tab}
                                channelId={channelId}
                                type={type}
                                callsEnabled={isCallsEnabledInChannel}
                                canManageMembers={canManageMembers}
                                isCRTEnabled={isCRTEnabled}
                                isPlaybooksEnabled={isPlaybooksEnabled}
                                hasChannelSettingsActions={hasChannelSettingsActions}
                                isAutotranslationEnabledForThisChannel={isAutotranslationEnabledForThisChannel}
                                channelDisplayName={channelDisplayName}
                            />
                        }
                        {tab === 'settings' &&
                            <>
                                <View style={styles.separator}/>
                                <ChannelInfoAppBindings
                                    channelId={channelId}
                                    serverUrl={serverUrl}
                                    dismissChannelInfo={onPressed}
                                />
                                <DestructiveOptions
                                    channelId={channelId}
                                />
                            </>
                        }
                    </ScrollView>
                </SafeAreaView>
            </View>
        </ThemeContext.Provider>
    );
};

export default ChannelInfo;
