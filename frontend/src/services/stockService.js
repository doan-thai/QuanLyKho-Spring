import axiosInstance from '../lib/axios';
import useAuthStore from '../lib/authStore';
import { serializeImportReceipt } from '../features/transactions/importPrice';

export function pendingReceipt(operation, draftId) {
    const account = useAuthStore.getState().username;
    const raw = localStorage.getItem(JSON.stringify(['receipt-request-v1', account, operation, draftId]));
    return raw ? JSON.parse(raw).payload : null;
}

// Persist before POST. Draft identity and request key are independent of receipt code.
async function submitReceipt(operation, payload, draftId) {
    const account = useAuthStore.getState().username;
    if (!account || !draftId) throw new Error('Không xác định được người dùng hoặc bản nháp');
    const storageKey = JSON.stringify(['receipt-request-v1', account, operation, draftId]);
    if (!navigator.locks) throw new Error('Trình duyệt cần hỗ trợ Web Locks để gửi phiếu an toàn');
    return navigator.locks.request(storageKey, async () => {
        if (useAuthStore.getState().username !== account) throw new Error('Tài khoản đã thay đổi; chưa gửi phiếu');
        const stored = localStorage.getItem(storageKey);
        const request = stored ? JSON.parse(stored) : {
            key: crypto.randomUUID(), payload: JSON.parse(JSON.stringify(payload)), firstSentAt: Date.now(),
        };
        if (Date.now() - request.firstSentAt >= 7 * 24 * 60 * 60 * 1000) {
            throw new Error('Yêu cầu đã quá 7 ngày. Hãy đối chiếu phiếu trước khi tạo yêu cầu mới.');
        }
        if (JSON.stringify(request.payload) !== JSON.stringify(payload)) {
            throw new Error('Phiếu trước chưa được đối chiếu. Khôi phục nội dung đã gửi để thử lại.');
        }
        let importJson;
        if (operation === 'import') {
            try { importJson = serializeImportReceipt(request.payload); }
            catch (error) {
                // Serialization failed before HTTP; allow correction of an old invalid draft.
                localStorage.removeItem(storageKey);
                throw error;
            }
        }
        localStorage.setItem(storageKey, JSON.stringify(request));
        try {
            const response = await axiosInstance.post('/inventory/' + operation, request.payload, {
                headers: { 'Idempotency-Key': request.key },
                ...(operation === 'import' ? {
                    transformRequest: [(_data, headers) => {
                        headers.setContentType('application/json');
                        return importJson;
                    }],
                } : {}),
            });
            // Keep the identity for another tab that still displays this draft.
            return response;
        } catch (error) {
            if ([400, 404, 422].includes(error.response?.status)) localStorage.removeItem(storageKey);
            throw error;
        }
    });
}


export const stockService = {
    // 1. Xem tồn kho hiện tại - Endpoint: /api/inventory/stock
    getInventory: async () => {
        return await axiosInstance.get('/inventory/stock');
    },

    // 2. Tạo phiếu nhập kho - Endpoint: /api/inventory/import
    createInwardTicket: async (ticketData, draftId) => {
        // Payload: { supplierId, note, items: [{productId, quantity, price}] }
        return await submitReceipt('import', ticketData, draftId);
    },

    // 3. Tạo phiếu xuất kho - Endpoint: /api/inventory/export
    createOutwardTicket: async (ticketData, draftId) => {
        // Payload: { note, items: [{productId, quantity, price}] }
        return await submitReceipt('export', ticketData, draftId);
    },

    // 4. Lấy lịch sử giao dịch từ Inventory Service
    getHistory: async (params) => {
        return await axiosInstance.get('/inventory/history', { params });
    }
};
