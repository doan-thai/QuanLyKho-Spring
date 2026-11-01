import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

function client() {
    let options, onRequest, onFailure, cleared = false;
    const window = { location: { href: '/dashboard' } };
    const context = vm.createContext({
        window,
        useAuthStore: { getState: () => ({ token: 'test-access-token', logout: () => { cleared = true; } }) },
        axios: { create: config => {
            options = config;
            return { interceptors: {
                request: { use: handler => { onRequest = handler; } },
                response: { use: (_, handler) => { onFailure = handler; } },
            } };
        } },
    });
    const source = readFileSync(new URL('./axios.js', import.meta.url), 'utf8')
        .replace(/^import .*;\r?\n/gm, '').replace(/export default .*;/, '')
        .replace('import.meta.env.VITE_API_BASE_URL', 'undefined');
    vm.runInContext(source, context);
    return { options, request: onRequest, fail: onFailure, window, cleared: () => cleared };
}

test('Axios sends browser cookies alongside the existing Bearer contract', () => {
    const c = client();
    assert.equal(c.options.withCredentials, true);
    const request = c.request({ headers: {} });
    assert.equal(request.headers.Authorization, 'Bearer test-access-token');
});

test('503 during session validation preserves the browser login for retry', async () => {
    const c = client(), error = { response: { status: 503 } };
    await assert.rejects(c.fail(error), value => value === error);
    assert.equal(c.cleared(), false);
    assert.equal(c.window.location.href, '/dashboard');
});

test('401 from revoked credentials clears browser login and redirects', async () => {
    const c = client(), error = { response: { status: 401 } };
    await assert.rejects(c.fail(error), value => value === error);
    assert.equal(c.cleared(), true);
    assert.equal(c.window.location.href, '/login');
});
