// #2163 the self-healing sign-in: auto sign-in from the door with an empty keychain, reset to login when no credentials exist,
// replacement of the stale cache, and never a spinner (every wait is bounded).

import {bounded, healSession, type HealDeps} from './self_heal';

const URL = 'https://cloud-chat.mesh.diegonmarcos.com';

function makeDeps(over: Partial<HealDeps> = {}): HealDeps & {calls: string[]} {
    const calls: string[] = [];
    const deps: HealDeps & {calls: string[]} = {
        calls,
        timeoutMs: 50,
        getServerUrl: async () => URL,
        hasCredentials: async () => false,
        checkSession: async () => 'invalid',
        isSignedOutOnPurpose: async () => false,
        getDoorLogin: async () => {
            calls.push('door');
            return {loginId: 'diego', password: 'pw'};
        },
        wipeLocal: async () => {
            calls.push('wipe');
        },
        signIn: async () => {
            calls.push('signIn');
            return true;
        },
        ...over,
    };
    return deps;
}

describe('healSession', () => {
    it('signs in from the door login when the keychain is empty, after wiping the stale cache', async () => {
        const deps = makeDeps();
        expect(await healSession(deps)).toBe('signed_in');
        // the stale cache goes BEFORE the sign-in, so the synced data replaces it
        expect(deps.calls).toEqual(['door', 'wipe', 'signIn']);
    });

    it('signs in again when the server refuses the stored session', async () => {
        const deps = makeDeps({hasCredentials: async () => true, checkSession: async () => 'invalid'});
        expect(await healSession(deps)).toBe('signed_in');
        expect(deps.calls).toContain('wipe');
    });

    it('resets to the login screen when no credentials can be obtained', async () => {
        const deps = makeDeps({getDoorLogin: async () => undefined});
        expect(await healSession(deps)).toBe('reset_to_login');
        expect(deps.calls).toEqual(['wipe']);
    });

    it('resets to the login screen when the door login is refused by the server', async () => {
        const deps = makeDeps({signIn: async () => false});
        expect(await healSession(deps)).toBe('reset_to_login');
        expect(deps.calls.filter((c) => c === 'wipe')).toHaveLength(2);
    });

    it('never sits on a spinner: a door that never answers resets to login', async () => {
        const deps = makeDeps({getDoorLogin: () => new Promise(() => undefined)});
        expect(await healSession(deps)).toBe('reset_to_login');
    });

    it('never sits on a spinner: a session check that never answers keeps the session', async () => {
        const deps = makeDeps({hasCredentials: async () => true, checkSession: () => new Promise(() => undefined)});
        expect(await healSession(deps)).toBe('kept');
        expect(deps.calls).toEqual([]);
    });

    it('keeps a valid session and does not touch the door', async () => {
        const deps = makeDeps({hasCredentials: async () => true, checkSession: async () => 'valid'});
        expect(await healSession(deps)).toBe('kept');
        expect(deps.calls).toEqual([]);
    });

    it('keeps the session when the server is unreachable (a network error never wipes it)', async () => {
        const deps = makeDeps({hasCredentials: async () => true, checkSession: async () => 'unreachable'});
        expect(await healSession(deps)).toBe('kept');
        expect(deps.calls).toEqual([]);
    });

    it('leaves a person who logged out on purpose alone', async () => {
        const deps = makeDeps({isSignedOutOnPurpose: async () => true});
        expect(await healSession(deps)).toBe('signed_out');
        expect(deps.calls).toEqual([]);
    });

    it('does nothing when no server is known', async () => {
        const deps = makeDeps({getServerUrl: async () => undefined});
        expect(await healSession(deps)).toBe('no_server');
    });

    it('bounded() gives the fallback on a rejection and on a timeout', async () => {
        expect(await bounded(Promise.reject(new Error('x')), 20, 'fb')).toBe('fb');
        expect(await bounded(new Promise<string>(() => undefined), 20, 'fb')).toBe('fb');
        expect(await bounded(Promise.resolve('v'), 20, 'fb')).toBe('v');
    });
});
