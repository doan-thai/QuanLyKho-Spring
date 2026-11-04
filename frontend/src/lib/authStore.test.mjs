import { test } from 'node:test';
import assert from 'node:assert/strict';

test('login/logout keep credentials only in memory and reload requires login', async () => {
    const records = new Map([['syncstock-auth-storage', JSON.stringify({ state: { token: 'legacy-token', role: 'Admin' } })]]);
    let writes = 0;
    const original = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
    Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: {
        getItem: key => records.get(key),
        removeItem: key => records.delete(key),
        setItem: () => { writes++; },
    } });
    try {
        const store = (await import('./authStore.js?first-load')).default;
        assert.equal(records.has('syncstock-auth-storage'), false);
        assert.equal(store.getState().token, null);
        assert.equal(store.getState().role, null);
        store.getState().setAuth('memory-token', 'ThuKho', 'warehouse');
        assert.equal(store.getState().token, 'memory-token');
        assert.equal(store.getState().isAuthenticated, true);
        const reloaded = (await import('./authStore.js?reload')).default;
        assert.equal(reloaded.getState().token, null);
        assert.equal(reloaded.getState().isAuthenticated, false);
        store.getState().logout();
        assert.equal(store.getState().token, null);
        assert.equal(store.getState().role, null);
        assert.equal(store.getState().username, null);
        assert.equal(store.getState().isAuthenticated, false);
        assert.equal(writes, 0);
    } finally {
        if (original) Object.defineProperty(globalThis, 'localStorage', original);
        else delete globalThis.localStorage;
    }
});

test('authentication works when browser storage is unavailable', async () => {
    const original = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
    Object.defineProperty(globalThis, 'localStorage', { configurable: true, get() { throw new Error('Storage blocked'); } });
    try {
        const store = (await import('./authStore.js?blocked-storage')).default;
        store.getState().setAuth('memory-token', 'ThuKho');
        assert.equal(store.getState().token, 'memory-token');
    } finally {
        if (original) Object.defineProperty(globalThis, 'localStorage', original);
        else delete globalThis.localStorage;
    }
});
