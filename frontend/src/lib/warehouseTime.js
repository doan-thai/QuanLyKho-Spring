// API local timestamps already mean Vietnam wall time. Never add seven hours to them.
export const WAREHOUSE_ZONE = 'Asia/Ho_Chi_Minh';

export const warehouseNow = (instant = new Date()) => {
    const parts = Object.fromEntries(new Intl.DateTimeFormat('en-GB', {
        timeZone: WAREHOUSE_ZONE, year: 'numeric', month: '2-digit', day: '2-digit',
        hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
    }).formatToParts(instant).map(({ type, value }) => [type, value]));
    return `${parts.year}-${parts.month}-${parts.day}T${parts.hour}:${parts.minute}:${parts.second}`;
};

export const localTimestamp = (raw) => {
    if (typeof raw !== 'string') return null;
    if (/^\d{4}-\d{2}-\d{2}(?:T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?)?$/.test(raw)) return raw;
    // Offset-bearing input is an instant: convert once, at this boundary only.
    if (/(?:Z|[+-]\d{2}:\d{2})$/.test(raw)) {
        const instant = new Date(raw);
        if (!Number.isNaN(instant.getTime())) return warehouseNow(instant);
    }
    return null;
};

export const warehouseDate = (raw) => localTimestamp(raw)?.slice(0, 10) || '';

export const addCalendarDays = (date, amount) => {
    const calendar = new Date(`${date}T00:00:00Z`);
    calendar.setUTCDate(calendar.getUTCDate() + amount);
    return calendar.toISOString().slice(0, 10);
};

export const calendarWeekday = (date) => new Date(`${date}T00:00:00Z`).getUTCDay();

export const formatWarehouseDate = (raw, withTime = false) => {
    const local = localTimestamp(raw);
    if (!local) return '-';
    const [year, month, day] = local.slice(0, 10).split('-');
    return `${day}/${month}/${year}${withTime && local.length > 10 ? ` ${local.slice(11, 19)}` : ''}`;
};

export const inWarehouseDateRange = (raw, from, to) => {
    const local = localTimestamp(raw);
    if (!local) return false;
    return (!from || local >= `${from}T00:00:00`)
        && (!to || local < `${addCalendarDays(to, 1)}T00:00:00`);
};

export const receiptPrintDate = (response) => formatWarehouseDate(response?.data?.date);
