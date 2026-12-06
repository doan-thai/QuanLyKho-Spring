import React, { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import {
  PlusCircle,
  Trash2,
  Send,
  Loader2,
  CheckCircle2,
  ClipboardList,
  PackageCheck,
} from "lucide-react";
import PageWrapper from "../../components/layout/PageWrapper";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import CurrencyInput, { parseVndInteger } from "../../components/ui/CurrencyInput";
import Modal from "../../components/ui/Modal";
import AddStockOutItemForm from "./AddStockOutItemForm";
import { stockService } from "../../services/stockService";
import { productService } from "../../services/productService";
import PrintTicketModal from "./PrintTicketModal";
import useAuthStore from "../../lib/authStore";
import { extractUserIdFromToken } from "../../lib/formatters";
import { extractApiErrorMessage } from "../../lib/errorUtils";

const DRAFT_KEY = "stock-out-draft-v1";

const generateTicketCode = (prefix) => {
  const now = new Date();
  const datePart = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(
    2,
    "0"
  )}${String(now.getDate()).padStart(2, "0")}`;
  const timePart = `${String(now.getHours()).padStart(2, "0")}${String(
    now.getMinutes()
  ).padStart(2, "0")}${String(now.getSeconds()).padStart(2, "0")}`;
  const randomPart = Math.floor(100 + Math.random() * 900);
  return `${prefix}-${datePart}${timePart}-${randomPart}`;
};

const getTodayDateString = () => {
  const now = new Date();
  const localNow = new Date(now.getTime() - now.getTimezoneOffset() * 60000);
  return localNow.toISOString().split("T")[0];
};

const readInitialDraft = () => {
  const rawDraft = localStorage.getItem(DRAFT_KEY);
  if (!rawDraft) return null;
  try {
    return JSON.parse(rawDraft);
  } catch {
    localStorage.removeItem(DRAFT_KEY);
    return null;
  }
};

export default function StockOut() {
  const queryClient = useQueryClient();
  const currentUsername = useAuthStore((state) => state.username);
  const authUser = useAuthStore((state) => state.user);
  const authToken = useAuthStore((state) => state.token);
  const fallbackUserId =
    authUser?.id ?? authUser?.userId ?? extractUserIdFromToken(authToken);
  const [initialDraft] = useState(() => readInitialDraft());

  const [items, setItems] = useState(() =>
    Array.isArray(initialDraft?.items) ? initialDraft.items : []
  );
  const [isAddModalOpen, setIsAddModalOpen] = useState(false);
  const [isCancelModalOpen, setIsCancelModalOpen] = useState(false);
  const [customer, setCustomer] = useState(
    () => initialDraft?.customer || ""
  );
  const [exportDate, setExportDate] = useState(() => getTodayDateString());
  const [note, setNote] = useState(() => initialDraft?.note || "");
  const [ticketCode, setTicketCode] = useState(
    () => initialDraft?.ticketCode || generateTicketCode("PX")
  );
  const [printData, setPrintData] = useState(null);

  const { data: products = [], isLoading: isProductsLoading } = useQuery({
    queryKey: ["products-for-stock-out"],
    queryFn: async () => {
      const res = await productService.getAll({
        pageNumber: 1,
        pageSize: 500,
      });
      return res?.data?.data || [];
    },
  });

  const handleSaveDraft = () => {
    const draft = { items, customer, exportDate, note, ticketCode };
    localStorage.setItem(DRAFT_KEY, JSON.stringify(draft));
    toast.success("Đã lưu bản nháp phiếu xuất");
  };

  const performResetDraft = () => {
    setItems([]);
    setCustomer("");
    setExportDate(getTodayDateString());
    setNote("");
    setTicketCode(generateTicketCode("PX"));
    localStorage.removeItem(DRAFT_KEY);
    setIsCancelModalOpen(false);
    toast.info("Đã hủy thao tác xuất kho");
  };

  const handleCancelDraft = () => {
    if (items.length === 0 && !customer.trim() && !note.trim()) {
      performResetDraft();
      return;
    }
    setIsCancelModalOpen(true);
  };

  const handleAddItemToList = (data) => {
    const existingItem = items.find((item) => item.productId === data.productId);
    if (existingItem) {
      const combinedQty =
        Number(existingItem.quantity || 0) + Number(data.quantity || 0);
      const maxStock = Number(data.currentStock ?? existingItem.currentStock ?? 0);
      if (combinedQty > maxStock) {
        toast.warning(
          `Tổng số lượng xuất (${combinedQty}) vượt quá tồn kho (${maxStock}).`
        );
        return;
      }
      setItems((prev) =>
        prev.map((item) =>
          item.productId === data.productId
            ? {
                ...item,
                currentStock: maxStock,
                quantity: combinedQty,
                exportPrice: data.exportPrice,
              }
            : item
        )
      );
    } else {
      setItems((prev) => [
        ...prev,
        {
          ...data,
          currentStock: data.currentStock ?? 0,
          tempId: `${Date.now()}-${Math.random()}`,
        },
      ]);
    }
    setIsAddModalOpen(false);
  };

  const updateItemField = (id, field, value) => {
    setItems((prev) =>
      prev.map((item) =>
        item.tempId === id ? { ...item, [field]: value } : item
      )
    );
  };

  const normalizeQuantityOnBlur = (id, rawVal) => {
    setItems((prev) =>
      prev.map((item) => {
        if (item.tempId !== id) return item;
        const maxStock = Math.max(1, Number(item.currentStock ?? 1));
        const parsed = Number.parseInt(rawVal, 10) || 1;
        return {
          ...item,
          quantity: Math.max(1, Math.min(maxStock, parsed)),
        };
      })
    );
  };

  const removeItem = (id) => {
    setItems((prev) => prev.filter((item) => item.tempId !== id));
  };

  const totalInvoice = items.reduce(
    (sum, item) =>
      sum +
      Math.max(1, Number(item.quantity) || 0) *
        Math.max(0, Number(item.exportPrice) || 0),
    0
  );

  const createTicketMutation = useMutation({
    mutationFn: ({ payload }) => stockService.createOutwardTicket(payload),
    onSuccess: (response, variables) => {
      toast.success("Lưu phiếu xuất kho thành công");

      setPrintData({
        ...variables.printSnapshot,
        code: response?.data?.code || variables.printSnapshot.code,
        createdBy: response?.data?.createdBy || currentUsername || null,
        createdById: response?.data?.createdById ?? fallbackUserId ?? null,
      });

      setItems([]);
      setCustomer("");
      setExportDate(getTodayDateString());
      setNote("");
      setTicketCode(generateTicketCode("PX"));
      localStorage.removeItem(DRAFT_KEY);

      queryClient.invalidateQueries({ queryKey: ["products"] });
      queryClient.invalidateQueries({ queryKey: ["products-for-stock-in"] });
      queryClient.invalidateQueries({ queryKey: ["products-for-stock-out"] });
      queryClient.invalidateQueries({ queryKey: ["dashboard-stats"] });
      queryClient.invalidateQueries({ queryKey: ["stock-history"] });
      queryClient.invalidateQueries({ queryKey: ["report-transactions"] });
      queryClient.invalidateQueries({ queryKey: ["report-business"] });
    },
    onError: (error) => {
      toast.error(
        extractApiErrorMessage(error, "Có lỗi xảy ra khi lưu phiếu xuất")
      );
    },
  });

  const handleSubmit = () => {
    if (items.length === 0) {
      toast.warning("Phiếu xuất cần ít nhất một sản phẩm");
      return;
    }

    const codeForSubmit = ticketCode.trim() || generateTicketCode("PX");
    if (!ticketCode.trim()) {
      setTicketCode(codeForSubmit);
    }

    const formattedItems = items.map((item) => ({
      productId: item.productId,
      quantity: Math.max(1, Number.parseInt(String(item.quantity), 10) || 1),
      price: parseVndInteger(item.exportPrice),
    }));

    const trimmedCustomer = customer.trim();
    const trimmedNote = note.trim();
    const combinedNote = trimmedCustomer
      ? trimmedNote
        ? `Khách: ${trimmedCustomer} — ${trimmedNote}`
        : `Khách: ${trimmedCustomer}`
      : trimmedNote;

    createTicketMutation.mutate({
      payload: {
        code: codeForSubmit,
        reason: trimmedCustomer || undefined,
        note: combinedNote,
        items: formattedItems,
      },
      printSnapshot: {
        code: codeForSubmit,
        date: new Date().toISOString(),
        partnerName: trimmedCustomer || "Khách lẻ",
        note: trimmedNote,
        items: items.map((item) => {
          const matchedProduct = products.find((p) => p.id === item.productId);
          return {
            ...item,
            unit: item.unit || matchedProduct?.unit || "—",
            quantity: Math.max(
              1,
              Number.parseInt(String(item.quantity), 10) || 1
            ),
            unitPrice: parseVndInteger(item.exportPrice),
          };
        }),
      },
    });
  };

  return (
    <PageWrapper>
      <div className="space-y-6">
        <div>
          <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
            Xuất kho hàng hóa
          </h2>
          <p className="text-sm text-slate-500 mt-1">
            Lập phiếu xuất giao hàng và kiểm soát tồn kho thực tế theo thời gian
            thực.
          </p>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
          {/* Left: Product Table */}
          <div className="lg:col-span-8 bg-white rounded-2xl border border-slate-200 shadow-sm flex flex-col overflow-hidden">
            <div className="px-6 py-4 flex items-center justify-between border-b border-slate-100">
              <div className="flex items-center gap-2 text-sm font-bold text-slate-800">
                <ClipboardList size={18} className="text-orange-600" />
                Danh sách hàng xuất ({items.length})
              </div>
              <button
                type="button"
                onClick={() => setIsAddModalOpen(true)}
                className="inline-flex items-center gap-2 text-xs font-semibold text-white bg-blue-600 hover:bg-blue-700 px-3.5 py-2 rounded-xl shadow-sm transition-colors"
              >
                <PlusCircle size={15} />
                Thêm sản phẩm
              </button>
            </div>

            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse min-w-[660px]">
                <thead>
                  <tr className="border-b border-slate-200 bg-slate-50/70 text-xs font-semibold text-slate-500">
                    <th className="px-4 py-3">Mã</th>
                    <th className="px-4 py-3">Sản phẩm</th>
                    <th className="px-4 py-3 text-right">Tồn kho</th>
                    <th className="px-4 py-3 text-center">Số lượng xuất</th>
                    <th className="px-4 py-3 text-right">Đơn giá (đ)</th>
                    <th className="px-4 py-3 text-right">Thành tiền</th>
                    <th className="px-4 py-3 w-12" />
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 text-sm">
                  {items.length === 0 ? (
                    <tr>
                      <td
                        colSpan={7}
                        className="px-6 py-16 text-center text-sm text-slate-400"
                      >
                        Chưa có sản phẩm nào trong phiếu xuất. Nhấn &ldquo;Thêm
                        sản phẩm&rdquo; để chọn hàng.
                      </td>
                    </tr>
                  ) : (
                    items.map((item) => (
                      <tr
                        key={item.tempId}
                        className="hover:bg-slate-50/60 transition-colors"
                      >
                        <td className="px-4 py-3.5 font-mono text-xs font-semibold text-blue-700">
                          {item.sku || `SP-${item.productId}`}
                        </td>
                        <td className="px-4 py-3.5">
                          <p className="font-semibold text-slate-900">
                            {item.name}
                          </p>
                          <p className="text-xs text-slate-500">
                            {item.category}
                          </p>
                        </td>
                        <td className="px-4 py-3.5 text-right tabular-nums text-slate-600 font-medium">
                          {Number(item.currentStock ?? 0).toLocaleString(
                            "vi-VN"
                          )}
                        </td>
                        <td className="px-4 py-3.5 text-center">
                          <Input
                            type="number"
                            min="1"
                            max={item.currentStock ?? undefined}
                            value={item.quantity}
                            onChange={(e) =>
                              updateItemField(
                                item.tempId,
                                "quantity",
                                e.target.value
                              )
                            }
                            onBlur={(e) =>
                              normalizeQuantityOnBlur(
                                item.tempId,
                                e.target.value
                              )
                            }
                            className="w-20 h-9 mx-auto text-center font-semibold tabular-nums"
                          />
                        </td>
                        <td className="px-4 py-3.5 text-right">
                          <CurrencyInput
                            value={item.exportPrice ?? 0}
                            onChange={(val) =>
                              updateItemField(item.tempId, "exportPrice", val)
                            }
                            aria-label={`Đơn giá ${item.name}`}
                            className="w-32 h-9 ml-auto text-right font-medium"
                          />
                        </td>
                        <td className="px-4 py-3.5 text-right font-bold text-slate-900 tabular-nums whitespace-nowrap">
                          {(
                            Math.max(1, Number(item.quantity) || 0) *
                            Math.max(0, Number(item.exportPrice) || 0)
                          ).toLocaleString("vi-VN")}{" "}
                          đ
                        </td>
                        <td className="px-4 py-3.5 text-right">
                          <button
                            type="button"
                            aria-label="Xóa dòng"
                            onClick={() => removeItem(item.tempId)}
                            className="p-1.5 rounded-lg text-slate-400 hover:text-red-600 hover:bg-red-50 transition-colors"
                          >
                            <Trash2 size={16} />
                          </button>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>

            <div className="px-6 py-4 border-t border-slate-100 bg-slate-50/50 flex flex-wrap items-center justify-between gap-3">
              <div className="flex items-center gap-4">
                <button
                  type="button"
                  onClick={handleSaveDraft}
                  className="text-xs font-semibold text-slate-600 hover:text-slate-900 transition-colors"
                >
                  Lưu bản nháp
                </button>
                <button
                  type="button"
                  onClick={handleCancelDraft}
                  className="text-xs font-semibold text-red-600 hover:text-red-700 transition-colors"
                >
                  Hủy bỏ
                </button>
              </div>
              <button
                type="button"
                onClick={handleSubmit}
                disabled={items.length === 0 || createTicketMutation.isPending}
                className="inline-flex items-center gap-2 bg-orange-600 hover:bg-orange-700 text-white px-5 h-10 rounded-xl text-sm font-semibold shadow-sm shadow-orange-600/20 transition-colors disabled:opacity-50"
              >
                {createTicketMutation.isPending ? (
                  <Loader2 size={16} className="animate-spin" />
                ) : (
                  <Send size={16} />
                )}
                {createTicketMutation.isPending
                  ? "Đang xử lý..."
                  : "Xác nhận xuất kho"}
              </button>
            </div>
          </div>

          {/* Right: Ticket Metadata & Summary */}
          <div className="lg:col-span-4 space-y-5 lg:sticky lg:top-24">
            <section className="bg-white p-6 rounded-2xl border border-slate-200 shadow-sm space-y-4">
              <h3 className="text-sm font-bold text-slate-900 pb-3 border-b border-slate-100">
                Thông tin phiếu xuất
              </h3>

              <div className="space-y-1.5">
                <Label htmlFor="ma-xuat">Mã đơn xuất</Label>
                <Input
                  id="ma-xuat"
                  value={ticketCode}
                  readOnly
                  className="bg-slate-50 font-mono text-xs font-semibold text-slate-600"
                />
              </div>

              <div className="space-y-1.5">
                <Label htmlFor="khach-hang">Khách hàng / Dự án</Label>
                <Input
                  id="khach-hang"
                  placeholder="Nhập tên khách hàng hoặc dự án..."
                  value={customer}
                  onChange={(e) => setCustomer(e.target.value)}
                />
              </div>

              <div className="space-y-1.5">
                <Label htmlFor="ngay-xuat">Ngày xuất</Label>
                <Input
                  id="ngay-xuat"
                  type="date"
                  value={exportDate}
                  readOnly
                  disabled
                />
              </div>

              <div className="space-y-1.5">
                <Label htmlFor="ly-do">Ghi chú</Label>
                <textarea
                  id="ly-do"
                  value={note}
                  maxLength={400}
                  onChange={(e) => setNote(e.target.value)}
                  className="w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 resize-none"
                  placeholder="Ghi chú thêm cho phiếu xuất..."
                  rows={3}
                />
              </div>
            </section>

            <div className="bg-gradient-to-br from-slate-800 to-slate-900 text-white p-6 rounded-2xl shadow-lg relative overflow-hidden">
              <PackageCheck
                size={110}
                className="absolute -right-4 -bottom-4 opacity-10"
              />
              <p className="text-xs font-medium text-slate-300 mb-1">
                Tổng giá trị xuất kho
              </p>
              <div className="text-3xl font-bold tabular-nums mb-4">
                {totalInvoice.toLocaleString("vi-VN")}{" "}
                <span className="text-base font-medium text-slate-300">đ</span>
              </div>
              <div className="inline-flex items-center gap-1.5 text-xs bg-white/15 px-3 py-1.5 rounded-full backdrop-blur-sm">
                <CheckCircle2 size={14} className="text-emerald-400" />
                <span>Trạng thái: Đang soạn thảo</span>
              </div>
            </div>
          </div>
        </div>

        <Modal
          isOpen={isAddModalOpen}
          onClose={() => setIsAddModalOpen(false)}
          title="Tìm & Chọn hàng xuất kho"
        >
          <AddStockOutItemForm
            products={products}
            isLoading={isProductsLoading}
            onAdd={handleAddItemToList}
            onClose={() => setIsAddModalOpen(false)}
          />
        </Modal>

        <PrintTicketModal
          isOpen={Boolean(printData)}
          onClose={() => setPrintData(null)}
          ticketData={printData}
          type="OUT"
        />

        <Modal
          isOpen={isCancelModalOpen}
          onClose={() => setIsCancelModalOpen(false)}
          title="Xác nhận hủy phiếu xuất"
          maxWidth="max-w-md"
        >
          <div className="space-y-5">
            <p className="text-sm text-slate-600">
              Bạn có chắc muốn hủy thao tác và xóa toàn bộ bản nháp phiếu xuất
              hiện tại không?
            </p>
            <div className="flex justify-end gap-2.5 pt-3 border-t border-slate-100">
              <button
                type="button"
                onClick={() => setIsCancelModalOpen(false)}
                className="px-4 h-10 rounded-xl text-sm font-semibold text-slate-600 hover:bg-slate-100 transition-colors"
              >
                Tiếp tục soạn
              </button>
              <button
                type="button"
                onClick={performResetDraft}
                className="px-5 h-10 rounded-xl text-sm font-semibold bg-red-600 hover:bg-red-700 text-white transition-colors"
              >
                Xác nhận hủy
              </button>
            </div>
          </div>
        </Modal>
      </div>
    </PageWrapper>
  );
}
