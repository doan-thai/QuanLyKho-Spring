import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

for (const fail of [false, true]) {
    test(`logout awaits server before local cleanup; confirmed=${!fail}`, async () => {
        const events = [];
        let finish;
        const pending = new Promise(resolve => { finish = resolve; });
        const context = vm.createContext({
            axiosInstance: { post: async path => {
                events.push(path);
                await pending;
                if (fail) throw new Error('auth unavailable');
            } },
            useAuthStore: { getState: () => ({ logout: () => events.push('clear-local') }) },
        });
        const source = readFileSync(new URL('./sessionService.js', import.meta.url), 'utf8')
            .replace(/^import .*;\r?\n/gm, '').replace('export async', 'async');
        vm.runInContext(source + '\nglobalThis.logout = logoutSession;', context);
        const result = context.logout();
        assert.deepEqual(events, ['/auth/logout']);
        finish();
        assert.equal(await result, !fail);
        assert.deepEqual(events, ['/auth/logout', 'clear-local']);
    });
}
