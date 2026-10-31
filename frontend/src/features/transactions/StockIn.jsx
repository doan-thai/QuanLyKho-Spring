import { warehouseNow, warehouseDate, receiptPrintDate } from '../../lib/warehouseTime';
import React, { useEffect, useState, useRef } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import Modal from "../../components/ui/Modal";
import AddStockItemForm from "./AddStockItemForm";
import useAuthStore from '../../lib/authStore';
import { stockService, pendingReceipt } from "../../services/stockService";
import { productService } from "../../services/productService";
import { supplierService } from "../../services/supplierService";
import PrintTicketModal from "./PrintTicketModal";

const generateTicketCode = (prefix) => {
    const now = warehouseNow();
    const datePart = now.slice(0, 10).replaceAll('-', '');
    const timePart = now.slice(11, 19).replaceAll(':', '');
    const randomPart = Math.floor(100 + Math.random() * 900);
    return `${prefix}-${datePart}${timePart}-${randomPart}`;
};

const getTodayDateString = () => warehouseDate(warehouseNow());

export default function StockIn() {
    const queryClient = useQueryClient();
    const account = useAuthStore(state => state.username);
    const DRAFT_KEY = `stock-in-draft-v1:${account}`;
    const submitting = useRef(false);
    const draftId = useRef(crypto.randomUUID());

    const [items, setItems] = useState([]);
    const [isAddModalOpen, setIsAddModalOpen] = useState(false);
    const [supplier, setSupplier] = useState("");
    const [importDate, setImportDate] = useState(() => getTodayDateString());
    const [note, setNote] = useState("");
    const [ticketCode, setTicketCode] = useState(() => generateTicketCode("PN"));
    const [printData, setPrintData] = useState(null);

    useEffect(() => {
        const rawDraft = localStorage.getItem(DRAFT_KEY);
        if (!rawDraft) return;

        try {
            const draft = JSON.parse(rawDraft);
            draftId.current = draft.draftId || draftId.current;
            setItems(Array.isArray(draft.items) ? draft.items : []);
            setSupplier(draft.supplier || "");
            setImportDate(getTodayDateString());
            setNote(draft.note || "");
            setTicketCode(draft.ticketCode || generateTicketCode("PN"));
        } catch {
            localStorage.removeItem(DRAFT_KEY);
            setImportDate(getTodayDateString());
        }
    }, []);

    const { data: products = [], isLoading: isProductsLoading } = useQuery({
        queryKey: ["products"],
        queryFn: async () => {
            const response = await productService.getAll({
                pageNumber: 1,
                pageSize: 100,
            });
            return response?.data?.data || [];
        },
    });

    const { data: suppliers = [] } = useQuery({
        queryKey: ["suppliers-for-stock-in"],
        queryFn: async () => {
            const response = await supplierService.getAll();
            return Array.isArray(response?.data) ? response.data : (response?.data?.data || []);
        },
    });

    const handleAddItemToList = (data) => {
        const existedProduct = products.find(
            (product) => product.id === data.productId,
        );
        if (!existedProduct) {
            toast.error(
                "Sản phẩm không tồn tại trong danh sách sản phẩm. Vui lòng tạo sản phẩm trước.",
            );
            return;
        }

        const existingItemIndex = items.findIndex(
            (item) => item.productId === data.productId,
        );

        if (existingItemIndex >= 0) {
            const newItems = [...items];
            newItems[existingItemIndex].quantity += data.quantity;
            newItems[existingItemIndex].importPrice = data.importPrice;
            setItems(newItems);
        } else {
            setItems([...items, { ...data, tempId: Date.now() }]);
        }
        setIsAddModalOpen(false);
    };

    const updateItem = (id, field, value) => {
        setItems(
            items.map((item) => {
                if (item.tempId === id) {
                    return { ...item, [field]: value };
                }
                return item;
            }),
        );
    };

    const removeItem = (id) => {
        setItems(items.filter((item) => item.tempId !== id));
    };

    const totalInvoice = items.reduce(
        (sum, item) => sum + item.quantity * item.importPrice,
        0,
    );

    const createTicketMutation = useMutation({
        mutationFn: (newTicket) => stockService.createInwardTicket(newTicket, draftId.current),
        onSuccess: (response, variables) => {
            const completedDraftId = draftId.current;
            toast.success("Lưu phiếu nhập kho thành công");

            const selectedSupplier = suppliers.find(s => s.id === Number(variables.supplierId));

            // Lưu dữ liệu vào state để gọi Modal in
            setPrintData({
                code: variables?.code || ticketCode,
                date: receiptPrintDate(response),
                partnerName: selectedSupplier ? selectedSupplier.name : 'Không rõ',
                reason: variables.note,
                items: variables.items.map(item => ({ ...items.find(row => row.productId === item.productId), ...item, importPrice: item.price, exportPrice: item.price }))
            });

            draftId.current = crypto.randomUUID();
            setItems([]);
            setSupplier("");
            setImportDate(getTodayDateString());
            setNote("");
            setTicketCode(generateTicketCode("PN"));
            const savedDraft = localStorage.getItem(DRAFT_KEY);
            if (savedDraft && JSON.parse(savedDraft).draftId === completedDraftId) localStorage.removeItem(DRAFT_KEY);
            queryClient.invalidateQueries({ queryKey: ["dashboard-stats"] });
            queryClient.invalidateQueries({ queryKey: ["stock-history"] });
            queryClient.invalidateQueries({ queryKey: ["products"] });
        },
        onSettled: () => { submitting.current = false; },
        onError: (error) => {
            const message =
                error?.response?.data?.message ||
                error?.response?.data ||
                error?.message ||
                "Có lỗi xảy ra khi lưu phiếu nhập";
            toast.error(String(message));
        },
    });

    const handleSubmit = () => {
        if (submitting.current || createTicketMutation.isPending) return;
        const codeForSubmit = ticketCode.trim() || generateTicketCode("PN");
        if (!ticketCode.trim()) {
            setTicketCode(codeForSubmit);
        }

        const pending = pendingReceipt('import', draftId.current);
        if (pending) {
            setTicketCode(pending.code);
            setNote(pending.note || "");
            setItems(pending.items.map((item, index) => ({ ...items.find(row => row.productId === item.productId), ...item, tempId: index, importPrice: item.price || 0 })));
            setSupplier(String(pending.supplierId));
            submitting.current = true;
            createTicketMutation.mutate(pending);
            return;
        }

        if (!supplier) {
            toast.warning("Vui lòng chọn nhà cung cấp");
            return;
        }

        if (items.length === 0) {
            toast.warning("Phiếu nhập cần ít nhất một sản phẩm");
            return;
        }

        const formattedItems = items.map((item) => ({
            productId: item.productId,
            quantity: item.quantity,
            price: Math.max(0, Number(item.importPrice) || 0),
        }));

        try {
            localStorage.setItem(DRAFT_KEY, JSON.stringify({ draftId: draftId.current, items, supplier, importDate, note, ticketCode: codeForSubmit }));

        } catch {
            toast.error("Không thể lưu bản nháp; chưa gửi phiếu.");
            return;
        }
        submitting.current = true;
        createTicketMutation.mutate({
            code: codeForSubmit,
            supplierId: Number(supplier),
            note,
            items: formattedItems,
        });
    };

    const handleSaveDraft = () => {
        if (pendingReceipt('import', draftId.current)) {
            toast.warning("Bản nháp đã gửi được giữ nguyên để thử lại.");
            return;
        }
        const draft = { draftId: draftId.current, items, supplier, importDate, note, ticketCode }; // Lưu thêm ticketCode
        localStorage.setItem(DRAFT_KEY, JSON.stringify(draft));
        toast.success("Đã lưu bản nháp phiếu nhập");
    };

    const handleCancelDraft = () => {
        if (submitting.current) {
            toast.warning("Phiếu đang gửi. Vui lòng chờ kết quả.");
            return;
        }
        const accepted = window.confirm(
            pendingReceipt('import', draftId.current)
                ? "Phiếu có thể đã được tạo. Bạn đã đối chiếu lịch sử và muốn bỏ bản nháp này? Thao tác này không hủy phiếu đã lưu."
                : "Bạn có chắc muốn hủy thao tác và xóa bản nháp hiện tại?",
        );
        if (!accepted) return;

        draftId.current = crypto.randomUUID();
        setItems([]);
        setSupplier("");
        setImportDate(getTodayDateString());
        setNote("");
        setTicketCode(generateTicketCode("PN"));
        localStorage.removeItem(DRAFT_KEY);
        toast.info("Đã hủy thao tác nhập kho");
    };

    return (
        <div className="max-w-7xl mx-auto">
            <div className="mb-10">
                <h2 className="text-4xl font-black tracking-tight text-slate-900 mb-3 uppercase">
                    Nhập kho hàng hóa
                </h2>
                <p className="text-slate-500 text-base max-w-lg font-medium">
                    Khởi tạo quy trình nhập hàng mới và cập nhật số lượng tồn
                    kho thực tế.
                </p>
            </div>

            <fieldset disabled={createTicketMutation.isPending} className="grid grid-cols-12 gap-8">
                <div className="col-span-12 lg:col-span-4 flex flex-col gap-6">
                    <section className="bg-surface-container-lowest p-8 rounded-xl shadow-sm border border-outline-variant/10 relative overflow-hidden">
                        <div className="absolute top-0 left-0 w-1.5 h-full bg-primary"></div>
                        <h3 className="text-sm font-bold uppercase tracking-[0.1em] text-primary mb-8">
                            Thông tin chung
                        </h3>

                        <div className="space-y-6">
                            <div className="space-y-2.5">
                                <Label
                                    htmlFor="ma-nhap"
                                    className="text-xs font-bold uppercase tracking-wider text-outline"
                                >
                                    Mã phiếu nhập
                                </Label>
                                <Input
                                    id="ma-nhap"
                                    placeholder="Mã phiếu được tạo tự động"
                                    value={ticketCode}
                                    readOnly
                                    className="bg-surface-container-low border-outline-variant/30 focus-visible:ring-primary font-mono text-base h-12 shadow-sm"
                                />
                            </div>
                            <div className="space-y-2.5">
                                <Label
                                    htmlFor="nha-cung-cap"
                                    className="text-xs font-bold uppercase tracking-wider text-outline"
                                >
                                    Nhà cung cấp
                                </Label>
                                <div className="relative">
                                    <select
                                        id="nha-cung-cap"
                                        value={supplier}
                                        onChange={(e) =>
                                            setSupplier(e.target.value)
                                        }
                                        className="flex h-12 w-full rounded-md border border-outline-variant/30 bg-surface-container-low px-4 py-3 text-base shadow-sm transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-primary cursor-pointer appearance-none"
                                    >
                                        <option value="">
                                            Chọn đối tác...
                                        </option>
                                        {suppliers.map((sup) => (
                                            <option key={sup.id} value={sup.id}>
                                                {sup.name}
                                            </option>
                                        ))}
                                    </select>
                                    <span className="material-symbols-outlined absolute right-3 top-1/2 -translate-y-1/2 text-slate-400 text-lg pointer-events-none">
                                        expand_more
                                    </span>
                                </div>
                            </div>
                            <div className="space-y-2.5">
                                <Label
                                    htmlFor="ngay-nhap"
                                    className="text-xs font-bold uppercase tracking-wider text-outline"
                                >
                                    Ngày nhập
                                </Label>
                                <Input
                                    id="ngay-nhap"
                                    type="date"
                                    value={importDate}
                                    readOnly
                                    disabled
                                    className="bg-slate-100 border-outline-variant/30 text-base h-12 shadow-sm block cursor-not-allowed"
                                />
                            </div>
                            <div className="space-y-2.5">
                                <Label
                                    htmlFor="ghi-chu"
                                    className="text-xs font-bold uppercase tracking-wider text-outline"
                                >
                                    Ghi chú
                                </Label>
                                <textarea
                                    id="ghi-chu"
                                    value={note}
                                    onChange={(e) => setNote(e.target.value)}
                                    className="flex w-full rounded-md border border-outline-variant/30 bg-surface-container-low px-4 py-3 text-base shadow-sm transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-primary resize-none"
                                    placeholder="Nhập ghi chú chi tiết về lô hàng..."
                                    rows="4"
                                ></textarea>
                            </div>
                        </div>
                    </section>

                    <div className="bg-primary text-white p-8 rounded-xl shadow-lg relative overflow-hidden flex-1">
                        <div className="absolute -right-4 -bottom-4 opacity-10">
                            <span className="material-symbols-outlined text-9xl">
                                warehouse
                            </span>
                        </div>
                        <p className="text-xs font-bold uppercase tracking-widest opacity-80 mb-2">
                            Tổng giá trị nhập kho
                        </p>
                        <h4 className="text-4xl font-black mb-6 truncate">
                            {totalInvoice.toLocaleString()}{" "}
                            <span className="text-xl font-medium opacity-60">
                                đ
                            </span>
                        </h4>
                        <div className="flex items-center gap-2 text-sm bg-white/10 w-fit px-4 py-2 rounded-full backdrop-blur-md">
                            <span className="material-symbols-outlined text-sm">
                                verified
                            </span>
                            <span>Trạng thái: Đang soạn thảo</span>
                        </div>
                    </div>
                </div>

                <div className="col-span-12 lg:col-span-8">
                    <div className="bg-surface-container-lowest rounded-xl shadow-sm border border-outline-variant/10 flex flex-col h-full overflow-hidden">
                        <div className="p-8 flex justify-between items-center border-b border-outline-variant/10">
                            <h3 className="text-sm font-bold uppercase tracking-[0.1em] text-slate-500 flex items-center gap-2">
                                <span className="material-symbols-outlined text-lg">
                                    list_alt
                                </span>{" "}
                                Danh sách sản phẩm
                            </h3>
                            <button
                                onClick={() => setIsAddModalOpen(true)}
                                className="flex items-center gap-2 text-sm font-black uppercase tracking-wider text-white bg-[#003d9b] hover:bg-blue-700 px-4 py-2.5 rounded-xl transition-all shadow-lg shadow-blue-900/20"
                            >
                                <span className="material-symbols-outlined text-base">
                                    add_circle
                                </span>{" "}
                                Thêm sản phẩm
                            </button>
                        </div>

                        <div className="flex-1 overflow-x-auto">
                            <table className="w-full text-left border-collapse min-w-[600px]">
                                <thead>
                                    <tr>
                                        <th className="px-8 py-5 text-xs font-bold text-slate-400 uppercase tracking-wider">
                                            Mã
                                        </th>
                                        <th className="px-8 py-5 text-xs font-bold text-slate-400 uppercase tracking-wider">
                                            Tên sản phẩm
                                        </th>
                                        <th className="px-8 py-5 text-xs font-bold text-slate-400 uppercase tracking-wider text-center">
                                            Số lượng
                                        </th>
                                        <th className="px-8 py-5 text-xs font-bold text-slate-400 uppercase tracking-wider text-right">
                                            Đơn giá
                                        </th>
                                        <th className="px-8 py-5 text-xs font-bold text-slate-400 uppercase tracking-wider text-right">
                                            Thành tiền
                                        </th>
                                        <th className="px-8 py-5"></th>
                                    </tr>
                                </thead>
                                <tbody className="divide-y divide-outline-variant/10">
                                    {items.length === 0 ? (
                                        <tr>
                                            <td
                                                colSpan="6"
                                                className="px-8 py-20 text-center text-slate-400 font-bold uppercase tracking-widest text-xs"
                                            >
                                                Chưa có sản phẩm nào trong phiếu
                                            </td>
                                        </tr>
                                    ) : (
                                        items.map((item) => (
                                            <tr
                                                key={item.tempId}
                                                className="hover:bg-surface-container-low/40 transition-colors"
                                            >
                                                <td className="px-8 py-6 font-mono text-sm font-bold text-primary">
                                                    {item.sku ||
                                                        `SP-${item.productId}`}
                                                </td>
                                                <td className="px-8 py-6">
                                                    <p className="text-base font-bold text-slate-900 mb-1">
                                                        {item.name}
                                                    </p>
                                                    <p className="text-xs text-slate-400 uppercase">
                                                        {item.category}
                                                    </p>
                                                </td>
                                                <td className="px-8 py-6 text-center">
                                                    <Input
                                                        type="number"
                                                        min="1"
                                                        value={item.quantity}
                                                        onChange={(e) =>
                                                            updateItem(
                                                                item.tempId,
                                                                "quantity",
                                                                Math.max(
                                                                    1,
                                                                    parseInt(
                                                                        e.target
                                                                            .value,
                                                                        10,
                                                                    ) || 1,
                                                                ),
                                                            )
                                                        }
                                                        className="w-24 h-10 mx-auto text-center bg-surface-container-low border-outline-variant/30 focus-visible:ring-primary font-bold text-base shadow-sm"
                                                    />
                                                </td>
                                                <td className="px-8 py-6 text-right">
                                                    <Input
                                                        type="number"
                                                        min="0"
                                                        value={item.importPrice}
                                                        onChange={(e) =>
                                                            updateItem(
                                                                item.tempId,
                                                                "importPrice",
                                                                Math.max(
                                                                    0,
                                                                    parseInt(
                                                                        e.target
                                                                            .value,
                                                                        10,
                                                                    ) || 0,
                                                                ),
                                                            )
                                                        }
                                                        className="w-32 h-10 ml-auto text-right bg-surface-container-low border-outline-variant/30 focus-visible:ring-primary font-medium text-slate-700 text-base shadow-sm"
                                                    />
                                                </td>
                                                <td className="px-8 py-6 text-right font-bold text-primary whitespace-nowrap">
                                                    {(
                                                        item.quantity *
                                                        item.importPrice
                                                    ).toLocaleString()}{" "}
                                                    đ
                                                </td>
                                                <td className="px-8 py-6 text-right">
                                                    <button
                                                        onClick={() =>
                                                            removeItem(
                                                                item.tempId,
                                                            )
                                                        }
                                                        className="text-error/50 hover:text-error transition-colors"
                                                    >
                                                        <span className="material-symbols-outlined text-xl">
                                                            delete
                                                        </span>
                                                    </button>
                                                </td>
                                            </tr>
                                        ))
                                    )}
                                </tbody>
                            </table>
                        </div>

                        <div className="p-8 border-t border-outline-variant/10 flex items-center justify-between mt-auto">
                            <div className="flex items-center gap-6">
                                <button
                                    onClick={handleSaveDraft}
                                    className="text-base font-bold text-slate-600 hover:text-slate-900 transition-colors"
                                >
                                    Lưu bản nháp
                                </button>
                                <button
                                    onClick={handleCancelDraft}
                                    className="text-base font-bold text-error hover:text-red-700 transition-colors"
                                >
                                    Hủy bỏ
                                </button>
                            </div>
                            <button
                                onClick={handleSubmit}
                                disabled={
                                    items.length === 0 ||
                                    createTicketMutation.isPending
                                }
                                className="bg-primary text-white px-8 py-4 rounded-xl text-base font-bold shadow-lg shadow-primary/30 flex items-center gap-3 hover:scale-[1.02] active:scale-95 transition-all disabled:opacity-50 disabled:active:scale-100"
                            >
                                {createTicketMutation.isPending
                                    ? "Đang xử lý..."
                                    : "Xác nhận nhập kho"}
                                <span className="material-symbols-outlined text-xl">
                                    {createTicketMutation.isPending
                                        ? "sync"
                                        : "save"}
                                </span>
                            </button>
                        </div>
                    </div>
                </div>
            </fieldset>

            <Modal
                isOpen={isAddModalOpen}
                onClose={() => setIsAddModalOpen(false)}
                title="Lựa chọn sản phẩm nhập kho"
            >
                <AddStockItemForm
                    products={products}
                    isLoading={isProductsLoading}
                    onAdd={handleAddItemToList}
                    onClose={() => setIsAddModalOpen(false)}
                />
            </Modal>

            {/* Modal hiển thị báo thành công & in phiếu */}
            <PrintTicketModal 
                isOpen={!!printData} 
                onClose={() => setPrintData(null)} 
                ticketData={printData} 
                type="IN" 
            />
        </div>
    );
}
