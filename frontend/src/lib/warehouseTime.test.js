import test from 'node:test';
import assert from 'node:assert/strict';
import { warehouseNow, warehouseDate, formatWarehouseDate, inWarehouseDateRange,
    addCalendarDays, localTimestamp, receiptPrintDate } from './warehouseTime.js';

test('Vietnam midnight and end of day do not depend on the browser zone', () => {
    assert.equal(warehouseNow(new Date('2026-10-31T16:59:59Z')), '2026-10-31T23:59:59');
    assert.equal(warehouseNow(new Date('2026-10-31T17:00:00Z')), '2026-11-01T00:00:00');
    assert.equal(warehouseDate('2026-11-01T00:00:00'), '2026-11-01');
    assert.equal(formatWarehouseDate('2026-11-01T00:00:00', true), '01/11/2026 00:00:00');
});

test('report interval includes the whole last day, excluding next midnight', () => {
    for (const local of ['2026-10-01T00:00:00', '2026-10-31T23:59:59', '2026-10-31T23:59:59.999999']) {
        assert.equal(inWarehouseDateRange(local, '2026-10-01', '2026-10-31'), true);
    }
    assert.equal(inWarehouseDateRange('2026-09-30T23:59:59.999999', '2026-10-01', '2026-10-31'), false);
    assert.equal(inWarehouseDateRange('2026-11-01T00:00:00', '2026-10-01', '2026-10-31'), false);
    assert.equal(addCalendarDays('2026-10-31', 1), '2026-11-01');
});

test('local timestamps stay local through CSV, chart and printing, without a second shift', () => {
    const local = '2026-11-01T00:00:00';
    assert.equal(localTimestamp(local), local);
    assert.equal(localTimestamp('2026-10-31T17:00:00Z'), local);
    assert.equal(localTimestamp('2026-11-01T00:00:00+07:00'), local);
    assert.equal(receiptPrintDate({ data: { date: local } }), formatWarehouseDate(local));
    assert.equal(warehouseDate(local), '2026-11-01');
    assert.equal(receiptPrintDate({ data: {} }), '-');
    assert.equal(formatWarehouseDate(null), '-');
    assert.equal(warehouseDate(undefined), '');
});
