// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import React from 'react';

import {parseGroupMarker} from '../group';

import GroupLayout from './index';

type Props = {
    channelId: string;
    purpose: string;
    marginTop: number;
    children: React.ReactNode;
};

/**
 * Wraps the channel screen's content. A channel whose purpose carries a group marker is a topic: it is drawn inside the
 * group layout (left topic rail). Every other channel is drawn exactly as before (the children, untouched).
 */
const GroupFrame = ({channelId, purpose, marginTop, children}: Props) => {
    const marker = parseGroupMarker(purpose);
    if (!marker) {
        return <>{children}</>;
    }
    return (
        <GroupLayout
            groupSlug={marker.g}
            channelId={channelId}
            marginTop={marginTop}
        >
            {children}
        </GroupLayout>
    );
};

export default GroupFrame;
