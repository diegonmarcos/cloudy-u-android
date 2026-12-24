// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import React from 'react';

import CopyChannelLinkOption from '@components/channel_actions/copy_channel_link_option';
import {General} from '@constants';
import PlaybookRunsOption from '@playbooks/components/channel_actions/playbook_runs_option';
import {isTypeDMorGM} from '@utils/channel';

import AddMembers from './add_members';
import AutoFollowThreads from './auto_follow_threads';
import ChannelFiles from './channel_files';
import ChannelSettings from './channel_settings';
import IgnoreMentions from './ignore_mentions';
import Members from './members';
import MyAutotranslation from './my_autotranslation';
import NotificationPreference from './notification_preference';
import PinnedMessages from './pinned_messages';

type Props = {
    channelId: string;
    type?: ChannelType;
    callsEnabled: boolean;
    canManageMembers: boolean;
    isCRTEnabled: boolean;
    isPlaybooksEnabled: boolean;
    hasChannelSettingsActions: boolean;
    isAutotranslationEnabledForThisChannel: boolean;
    channelDisplayName: string;
    section?: 'members' | 'pinned' | 'files' | 'settings'; // #2243 the details tab; none = every item
}

const Options = ({
    channelId,
    type,
    callsEnabled,
    canManageMembers,
    isCRTEnabled,
    isPlaybooksEnabled,
    hasChannelSettingsActions,
    isAutotranslationEnabledForThisChannel,
    channelDisplayName,
    section,
}: Props) => {
    const isDMorGM = isTypeDMorGM(type);
    const settings = !section || section === 'settings';
    const members = !section || section === 'members';

    return (
        <>
            {settings && hasChannelSettingsActions && (
                <ChannelSettings
                    channelId={channelId}
                    channelDisplayName={channelDisplayName}
                />
            )}
            {settings && type !== General.DM_CHANNEL && (
                <>
                    {isCRTEnabled && (
                        <AutoFollowThreads channelId={channelId}/>
                    )}
                    <IgnoreMentions channelId={channelId}/>
                </>
            )}
            {settings && <NotificationPreference channelId={channelId}/>}
            {settings && isAutotranslationEnabledForThisChannel && (
                <MyAutotranslation channelId={channelId}/>
            )}
            {(!section || section === 'pinned') && <PinnedMessages channelId={channelId}/>}
            {(!section || section === 'files') && <ChannelFiles channelId={channelId}/>}
            {settings && isPlaybooksEnabled && !isDMorGM &&
            <PlaybookRunsOption
                channelId={channelId}
                location='channel_actions'
            />
            }
            {members && type !== General.DM_CHANNEL &&
                <Members channelId={channelId}/>
            }
            {members && canManageMembers &&
                <AddMembers channelId={channelId}/>
            }
            {settings && callsEnabled && !isDMorGM && // if calls is not enabled, copy link will show in the channel actions
                <CopyChannelLinkOption
                    channelId={channelId}
                    testID='channel_info.options.copy_channel_link.option'
                />
            }
        </>
    );
};

export default Options;
