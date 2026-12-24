// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {useEffect, useState} from 'react';

import type {BehaviorSubject} from 'rxjs';

export function useObservable<T>(subject: BehaviorSubject<T>): T {
    const [value, setValue] = useState(subject.value);
    useEffect(() => {
        const s = subject.subscribe(setValue);
        return () => s.unsubscribe();
    }, [subject]);
    return value;
}
