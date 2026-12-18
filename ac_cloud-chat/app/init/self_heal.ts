// #2163 Cloud fork: THE APP HEALS ITS OWN SESSION. Pure logic (no React Native imports, so jest runs it bare); the real dependencies
// are wired in self_heal_deps.ts.
//
// On start, when the session or the keychain entry of the server is missing or invalid, the app takes the Mattermost login from the
// account door (SuperApp door first, old Cloud Account door second) and signs in by itself. The stale cache (sidebar, database, files)
// is wiped first, so the freshly synced data replaces it as soon as the session is restored. When no login can be obtained it resets
// to the login screen by itself: it never sits on a spinner. Every wait is bounded. A person who logged out on purpose is not
// signed in again behind their back (the signed-out marker, cleared by the next sign-in).

export type DoorLogin = {loginId: string; password: string};
export type SessionCheck = 'valid' | 'invalid' | 'unreachable';

export type HealOutcome =
    | 'no_server' // nothing to heal: no server is known, the normal server screen follows
    | 'signed_out' // the person logged out on purpose: left alone
    | 'kept' // the session is valid, or the server is unreachable right now (a network error never wipes a session)
    | 'signed_in' // the session was restored from the door login, the stale cache replaced
    | 'reset_to_login'; // no login could be obtained (or it was refused): clean slate, login screen

export type HealDeps = {
    getServerUrl: () => Promise<string | undefined>;
    hasCredentials: (serverUrl: string) => Promise<boolean>;
    checkSession: (serverUrl: string) => Promise<SessionCheck>;
    isSignedOutOnPurpose: () => Promise<boolean>;
    getDoorLogin: () => Promise<DoorLogin | undefined>;
    wipeLocal: (serverUrl: string) => Promise<void>;
    signIn: (serverUrl: string, login: DoorLogin) => Promise<boolean>;
    timeoutMs?: number;
};

export const HEAL_TIMEOUT_MS = 8000;

/** Resolves with [fallback] when [p] rejects or takes longer than [ms]: a wait here can never become a spinner. */
export async function bounded<T>(p: Promise<T>, ms: number, fallback: T): Promise<T> {
    let timer: ReturnType<typeof setTimeout> | undefined;
    try {
        return await Promise.race([
            p.catch(() => fallback),
            new Promise<T>((resolve) => {
                timer = setTimeout(() => resolve(fallback), ms);
            }),
        ]);
    } finally {
        if (timer) {
            clearTimeout(timer);
        }
    }
}

export async function healSession(deps: HealDeps): Promise<HealOutcome> {
    const ms = deps.timeoutMs ?? HEAL_TIMEOUT_MS;

    const serverUrl = await bounded(deps.getServerUrl(), ms, undefined);
    if (!serverUrl) {
        return 'no_server';
    }
    if (await bounded(deps.isSignedOutOnPurpose(), ms, false)) {
        return 'signed_out';
    }

    if (await bounded(deps.hasCredentials(serverUrl), ms, false)) {
        const state = await bounded<SessionCheck>(deps.checkSession(serverUrl), ms, 'unreachable');
        if (state !== 'invalid') {
            return 'kept';
        }
    }

    // Missing keychain entry, or a session the server refuses: ask the door.
    const login = await bounded<DoorLogin | undefined>(deps.getDoorLogin(), ms, undefined);
    await bounded(deps.wipeLocal(serverUrl), ms, undefined);
    if (login?.loginId && login.password) {
        const ok = await bounded(deps.signIn(serverUrl, login), ms * 3, false);
        if (ok) {
            return 'signed_in';
        }
        await bounded(deps.wipeLocal(serverUrl), ms, undefined);
    }
    return 'reset_to_login';
}
