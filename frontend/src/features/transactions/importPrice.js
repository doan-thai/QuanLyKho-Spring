// Keep decimal text until JSON serialization: Number cannot represent DECIMAL(18,2).
export function importPriceText(value) {
    const text = String(value ?? '').trim();
    if (!/^(0|[1-9]\d{0,15})(\.\d{1,2})?$/.test(text)) {
        throw new Error('Giá nhập là bắt buộc, không âm, tối đa 16 chữ số nguyên và 2 chữ số thập phân');
    }
    return text;
}

export function serializeImportReceipt(payload) {
    const { items, ...header } = payload;
    const lines = items.map(({ price, ...item }) =>
        `${JSON.stringify(item).slice(0, -1)},"price":${importPriceText(price)}}`);
    return `${JSON.stringify(header).slice(0, -1)},"items":[${lines.join(',')}]}`;
}

export function importLineCents(price, quantity) {
    try {
        const [integer, fraction = ''] = importPriceText(price).split('.');
        if (!Number.isInteger(quantity) || quantity < 1) return null;
        return (BigInt(integer) * 100n + BigInt(fraction.padEnd(2, '0'))) * BigInt(quantity);
    } catch { return null; }
}

export function formatImportCents(cents) {
    if (cents === null) return '—';
    const fraction = (cents % 100n).toString().padStart(2, '0');
    return (cents / 100n).toLocaleString('vi-VN') + (fraction === '00' ? '' : ',' + fraction);
}
