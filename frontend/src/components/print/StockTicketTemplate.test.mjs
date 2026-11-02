import test from 'node:test';
import assert from 'node:assert/strict';
import React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

test('printed import and export use the API SKU, never a generated ID code', async () => {
    const server = await createServer({ configFile: false, envFile: false, optimizeDeps: { noDiscovery: true, include: [] }, server: { middlewareMode: true, hmr: false } });
    try {
        const { default: Template } = await server.ssrLoadModule('/src/components/print/StockTicketTemplate.jsx');
        for (const type of ['IN', 'OUT']) {
            const html = renderToStaticMarkup(React.createElement(Template, { type, ticketData: {
                date: '02/11/2026', code: 'R-1', items: [{ productId: 42, sku: 'WH-007', name: 'Same', quantity: 3 }]
            }}));
            assert.ok(html.includes('>WH-007</td>'));
            assert.doesNotMatch(html, /SP-42/);
            assert.ok(html.includes('>3</td>'));
        }
        const html = renderToStaticMarkup(React.createElement(Template, { ticketData: {
            date: '02/11/2026', items: [{ productId: 42, name: 'Legacy', quantity: 1 }]
        }}));
        assert.doesNotMatch(html, /SP-42/);
    } finally { await server.close(); }
});
