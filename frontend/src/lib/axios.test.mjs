import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

function client(dev = false) {
    let options, onRequest, onFailure, cleared = false;
    const window = { location: { href: '/dashboard', origin: 'https://stock.example.com' } };
    const context = vm.createContext({
        window, URL,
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
        .replace('import.meta.env.VITE_API_BASE_URL', 'undefined')
        .replace('import.meta.env.DEV', String(dev));
    vm.runInContext(source, context);
    return { options, request: onRequest, fail: onFailure, window, cleared: () => cleared };
}

test('Axios sends only Bearer credentials to the configured API', () => {
    const c = client();
    assert.equal(c.options.withCredentials, false);
    assert.equal(c.options.baseURL, '/api');
    const request = c.request({ url: '/auth/logout', headers: {} });
    assert.equal(request.headers.Authorization, 'Bearer test-access-token');
});

test('development keeps the local gateway without sending credentialed CORS', () => {
    const c = client(true);
    assert.equal(c.options.baseURL, 'http://localhost:5000/api');
    assert.equal(c.options.withCredentials, false);
    assert.equal(c.request({ url: '/auth/login', headers: {} }).headers.Authorization, 'Bearer test-access-token');
});

test('Axios refuses to send a credential outside its API', async () => {
    for (const url of ['https://evil.example.com/collect', '//evil.example.com/collect', '../collect']) {
        const c = client();
        const config = { url, headers: {} };
        await assert.rejects(c.request(config), /outside the configured API/);
        assert.equal(config.headers.Authorization, undefined);
    }
    const c = client();
    await assert.rejects(c.request({ url: '/auth/logout', baseURL: 'https://evil.example.com', headers: {} }),
        /outside the configured API/);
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
