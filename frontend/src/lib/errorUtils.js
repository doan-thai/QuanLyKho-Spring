/**
 * Trích xuất thông báo lỗi thân thiện từ Axios/Spring Boot error response.
 * Hỗ trợ cả ErrorResponse ({ message, title }), Auth/Security ({ message }), và chuỗi thuần.
 */
export function extractApiErrorMessage(
  error,
  fallback = "Đã xảy ra lỗi. Vui lòng thử lại."
) {
  const data = error?.response?.data;

  if (typeof data === "string" && data.trim()) {
    return data.trim();
  }

  if (data && typeof data === "object") {
    if (typeof data.message === "string" && data.message.trim()) {
      return data.message.trim();
    }
    if (typeof data.title === "string" && data.title.trim()) {
      return data.title.trim();
    }
    if (typeof data.error === "string" && data.error.trim()) {
      return data.error.trim();
    }
  }

  if (typeof error?.message === "string" && error.message.trim() && !error.response) {
    return "Không thể kết nối đến máy chủ. Vui lòng kiểm tra lại kết nối.";
  }

  return fallback;
}
