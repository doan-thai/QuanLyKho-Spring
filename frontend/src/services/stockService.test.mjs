import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

function client() {
    const records = new Map(), calls = [];
    let failure = true, user = 'warehouse-user', sequence = 0;
    const context = vm.createContext({
        Date, JSON, Error, crypto: { randomUUID: () => `12345678-1234-4234-8234-${String(++sequence).padStart(12, '0')}` },
        navigator: { locks: { request: async (_key, work) => work() } },
        localStorage: { getItem: key => records.get(key) || null, setItem: (key, value) => records.set(key, value), removeItem: key => records.delete(key) },
        useAuthStore: { getState: () => ({ username: user }) },
        axiosInstance: { post: async (...args) => { calls.push(args); if (failure) throw new Error('lost response'); return { data: { receiptId: 7 } }; } },
    });
    const source = readFileSync(new URL('./stockService.js', import.meta.url), 'utf8')
        .replace(/^import .*;\r?\n/gm, '').replaceAll('export ', '');
    vm.runInContext(source + '\nglobalThis.service = stockService;', context);
    return { context, records, calls, succeed: () => { failure = false; }, switchUser: () => { user = 'another-user'; } };
}

test('timeout/reload retry preserves persisted key and payload; edited payload is blocked', async () => {
    const c = client(), payload = { code: 'PN-test', items: [{ productId: 1, quantity: 2 }] };
    await assert.rejects(c.context.service.createInwardTicket(payload, "draft-1"));
    assert.equal(c.records.size, 1);
    await assert.rejects(c.context.service.createInwardTicket({ ...payload, note: 'changed' }, 'draft-1'));
    assert.equal(c.calls.length, 1);
    c.succeed();
    await c.context.service.createInwardTicket(payload, "draft-1");
    assert.equal(c.calls[0][2].headers['Idempotency-Key'], c.calls[1][2].headers['Idempotency-Key']);
    assert.equal(JSON.stringify(c.calls[0][1]), JSON.stringify(c.calls[1][1]));
    assert.equal(c.records.size, 1);
    c.switchUser();
    await c.context.service.createInwardTicket(payload, "draft-1");
    assert.equal(c.records.size, 2);
});

test('new draft gets a new request key even when business code and content are identical', async () => {
    const c = client(), payload = { code: 'PN-same-code', items: [] };
    c.succeed();
    await c.context.service.createInwardTicket(payload, 'draft-a');
    await c.context.service.createInwardTicket(payload, 'draft-b');
    assert.notEqual(c.calls[0][2].headers['Idempotency-Key'], c.calls[1][2].headers['Idempotency-Key']);
});

test('expired request is not posted again', async () => {
    const c = client(), payload = { code: 'PX-test', items: [] };
    await assert.rejects(c.context.service.createOutwardTicket(payload, "draft-2"));
    for (const [key, raw] of c.records) {
        c.records.set(key, JSON.stringify({ ...JSON.parse(raw), firstSentAt: 0 }));
    }
    await assert.rejects(c.context.service.createOutwardTicket(payload, "draft-2"));
    assert.equal(c.calls.length, 1);
});
