import test from 'node:test';
import assert from 'node:assert/strict';
import { importPriceText, serializeImportReceipt, importLineCents, formatImportCents } from './importPrice.js';

test('rejects missing, negative, excessive scale and precision without coercion', () => {
    for (const value of [null, undefined, '', '-1', '1.001', '1.000', '10000000000000000', 'NaN', '1e2']) {
        assert.throws(() => importPriceText(value));
    }
});

test('accepts explicit gifts and exactly represents the DECIMAL boundary as a JSON number', () => {
    for (const price of ['0', '0.00', '12.34', '9999999999999999.99']) {
        assert.equal(importPriceText(price), price);
        const json = serializeImportReceipt({ supplierId: 7, note: 'quote " and newline\n',
            items: [{ productId: 1, quantity: 1, price }] });
        assert.ok(json.includes(`"price":${price}`));
        assert.equal(typeof JSON.parse(json).items[0].price, 'number');
        assert.equal(JSON.parse(json).note, 'quote " and newline\n');
    }
});

test('restored draft with an invalid price cannot be serialized', () => {
    assert.throws(() => serializeImportReceipt({ supplierId: 7,
        items: [{ productId: 1, quantity: 1, price: '-0.01' }] }));
});

test('form totals retain cents at the DECIMAL boundary and invalid input stays visible', () => {
    assert.equal(importLineCents('9999999999999999.99', 2), 1999999999999999998n);
    assert.equal(formatImportCents(importLineCents('9999999999999999.99', 1)), '9.999.999.999.999.999,99');
    assert.equal(formatImportCents(importLineCents('0.01', 3)), '0,03');
    assert.equal(formatImportCents(importLineCents('', 1)), '—');
});
