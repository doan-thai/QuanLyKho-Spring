const VIETNAM_TIMEZONE = "Asia/Ho_Chi_Minh";

const BARE_LOCAL_DATETIME_RE =
  /^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?)?$/;

/**
 * Format ngày giờ chuẩn Việt Nam (dd/MM/yyyy HH:mm:ss hoặc dd/MM/yyyy HH:mm).
 * Chuỗi LocalDateTime từ Backend (không kèm Z/offset) vốn đã ở múi giờ Asia/Ho_Chi_Minh
 * nên được parse trực tiếp theo thành phần lịch, tránh lệch ±7 tiếng.
 * Chuỗi có Z/offset hoặc đối tượng Date sẽ được quy đổi chính xác sang Asia/Ho_Chi_Minh.
 */
export function formatVietnamDateTime(raw, { includeSeconds = true } = {}) {
  if (!raw) return "";

  if (typeof raw === "string") {
    const trimmed = raw.trim();
    if (!trimmed) return "";
    const match = trimmed.match(BARE_LOCAL_DATETIME_RE);
    if (match) {
      const [, year, month, day, hour = "00", minute = "00", second = "00"] =
        match;
      return includeSeconds
        ? `${day}/${month}/${year} ${hour}:${minute}:${second}`
        : `${day}/${month}/${year} ${hour}:${minute}`;
    }
  }

  const date = raw instanceof Date ? raw : new Date(raw);
  if (Number.isNaN(date.getTime())) {
    return typeof raw === "string" ? raw : "";
  }

  const parts = new Intl.DateTimeFormat("en-GB", {
    timeZone: VIETNAM_TIMEZONE,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hour12: false,
  }).formatToParts(date);

  const map = {};
  for (const part of parts) {
    if (part.type !== "literal") {
      map[part.type] = part.value;
    }
  }
  const hour = map.hour === "24" ? "00" : map.hour;

  return includeSeconds
    ? `${map.day}/${map.month}/${map.year} ${hour}:${map.minute}:${map.second}`
    : `${map.day}/${map.month}/${map.year} ${hour}:${map.minute}`;
}

/**
 * Hiển thị tên và ID người lập phiếu theo chuẩn: "thukho (ID: #2)"
 * Trả về "—" nếu dữ liệu cũ chưa có người lập.
 */
export function formatCreatorLabel(createdBy, createdById) {
  const name = typeof createdBy === "string" ? createdBy.trim() : "";
  if (!name || name === "—" || name === "-") {
    return "—";
  }
  if (
    createdById !== null &&
    createdById !== undefined &&
    createdById !== ""
  ) {
    const numericId = Number(createdById);
    if (Number.isFinite(numericId) && numericId > 0) {
      return `${name} (ID: #${numericId})`;
    }
  }
  return name;
}

/**
 * Trích xuất userId từ JWT payload làm fallback trên Frontend khi response thiếu createdById.
 */
export function extractUserIdFromToken(token) {
  if (typeof token !== "string") return null;
  const segments = token.split(".");
  if (segments.length < 2) return null;
  try {
    const base64 = segments[1].replace(/-/g, "+").replace(/_/g, "/");
    const padded = base64.padEnd(
      base64.length + ((4 - (base64.length % 4)) % 4),
      "="
    );
    const payload = JSON.parse(atob(padded));
    const parsedId = Number(payload?.userId);
    return Number.isFinite(parsedId) && parsedId > 0 ? parsedId : null;
  } catch {
    return null;
  }
}
