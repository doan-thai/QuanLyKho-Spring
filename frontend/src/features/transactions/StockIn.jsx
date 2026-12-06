import React, { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import {
  ChevronDown,
  PlusCircle,
  Trash2,
  Save,
  Loader2,
  CheckCircle2,
  ClipboardList,
  Warehouse,
} from "lucide-react";
import PageWrapper from "../../components/layout/PageWrapper";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import CurrencyInput, { parseVndInteger } from "../../components/ui/CurrencyInput";
import Modal from "../../components/ui/Modal";
import AddStockItemForm from "./AddStockItemForm";
import { stockService } from "../../services/stockService";
import { productService } from "../../services/productService";
import { supplierService } from "../../services/supplierService";
import PrintTicketModal from "./PrintTicketModal";
import useAuthStore from "../../lib/authStore";
import { extractUserIdFromToken } from "../../lib/formatters";
import { extractApiErrorMessage } from "../../lib/errorUtils";

const DRAFT_KEY = "stock-in-draft-v1";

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

export default function StockIn() {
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
  const [supplier, setSupplier] = useState(
    () => initialDraft?.supplier || ""
  );
  const [importDate, setImportDate] = useState(() => getTodayDateString());
  const [note, setNote] = useState(() => initialDraft?.note || "");
  const [ticketCode, setTicketCode] = useState(
    () => initialDraft?.ticketCode || generateTicketCode("PN")
  );
  const [printData, setPrintData] = useState(null);

  const { data: products = [], isLoading: isProductsLoading } = useQuery({
    queryKey: ["products-for-stock-in"],
    queryFn: async () => {
      const response = await productService.getAll({
        pageNumber: 1,
        pageSize: 500,
      });
      return response?.data?.data || [];
    },
  });

  const { data: suppliers = [] } = useQuery({
    queryKey: ["suppliers-for-stock-in"],
    queryFn: async () => {
      const response = await supplierService.getAll();
      return Array.isArray(response?.data) ? response.data : [];
    },
  });

  const handleAddItemToList = (data) => {
    const existedProduct = products.find(
      (product) => product.id === data.productId
    );
    if (!existedProduct) {
      toast.error(
        "Sản phẩm không tồn tại trong kho. Vui lòng tạo sản phẩm trước."
      );
      return;
    }

    setItems((prev) => {
      const exists = prev.some((item) => item.productId === data.productId);
      if (exists) {
        return prev.map((item) =>
          item.productId === data.productId
            ? {
                ...item,
                quantity: Number(item.quantity || 0) + data.quantity,
                importPrice: data.importPrice,
              }
            : item
        );
      }
      return [...prev, { ...data, tempId: `${Date.now()}-${Math.random()}` }];
    });
    setIsAddModalOpen(false);
  };

  const updateItem = (id, field, value) => {
    setItems((prev) =>
      prev.map((item) =>
        item.tempId === id ? { ...item, [field]: value } : item
      )
    );
  };

  const removeItem = (id) => {
    setItems((prev) => prev.filter((item) => item.tempId !== id));
  };

  const totalInvoice = items.reduce(
    (sum, item) =>
      sum +
      Math.max(1, Number(item.quantity) || 0) *
        Math.max(0, Number(item.importPrice) || 0),
    0
  );

  const createTicketMutation = useMutation({
    mutationFn: ({ payload }) => stockService.createInwardTicket(payload),
    onSuccess: (response, variables) => {
      toast.success("Lưu phiếu nhập kho thành công");

      setPrintData({
        ...variables.printSnapshot,
        code: response?.data?.code || variables.printSnapshot.code,
        createdBy: response?.data?.createdBy || currentUsername || null,
        createdById: response?.data?.createdById ?? fallbackUserId ?? null,
      });

      setItems([]);
      setSupplier("");
      setImportDate(getTodayDateString());
      setNote("");
      setTicketCode(generateTicketCode("PN"));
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
        extractApiErrorMessage(error, "Có lỗi xảy ra khi lưu phiếu nhập")
      );
    },
  });

  const handleSubmit = () => {
    const codeForSubmit = ticketCode.trim() || generateTicketCode("PN");
    if (!ticketCode.trim()) {
      setTicketCode(codeForSubmit);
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
      quantity: Math.max(1, Number.parseInt(String(item.quantity), 10) || 1),
      price: parseVndInteger(item.importPrice),
    }));

    const selectedSupplier = suppliers.find((s) => s.id === Number(supplier));

    createTicketMutation.mutate({
      payload: {
        code: codeForSubmit,
        supplierId: Number(supplier),
        note,
        items: formattedItems,
      },
      printSnapshot: {
        code: codeForSubmit,
        date: new Date().toISOString(),
        partnerName: selectedSupplier ? selectedSupplier.name : "Không rõ",
        partnerPhone: selectedSupplier?.phone || "",
        partnerAddress: selectedSupplier?.address || "",
        note,
        items: items.map((item) => {
          const matchedProduct = products.find((p) => p.id === item.productId);
          return {
            ...item,
            unit: item.unit || matchedProduct?.unit || "—",
            quantity: Math.max(
              1,
              Number.parseInt(String(item.quantity), 10) || 1
            ),
            unitPrice: parseVndInteger(item.importPrice),
          };
        }),
      },
    });
  };

  const handleSaveDraft = () => {
    const draft = { items, supplier, importDate, note, ticketCode };
    localStorage.setItem(DRAFT_KEY, JSON.stringify(draft));
    toast.success("Đã lưu bản nháp phiếu nhập");
  };

  const performResetDraft = () => {
    setItems([]);
    setSupplier("");
    setImportDate(getTodayDateString());
    setNote("");
    setTicketCode(generateTicketCode("PN"));
    localStorage.removeItem(DRAFT_KEY);
    setIsCancelModalOpen(false);
    toast.info("Đã hủy thao tác nhập kho");
  };

  const handleCancelDraft = () => {
    if (items.length === 0 && !supplier && !note.trim()) {
      performResetDraft();
      return;
    }
    setIsCancelModalOpen(true);
  };

  return (
    <PageWrapper>
      <div className="space-y-6">
        <div>
          <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
            Nhập kho hàng hóa
          </h2>
          <p className="text-sm text-slate-500 mt-1">
            Tạo phiếu nhập từ nhà cung cấp và tự động cập nhật số lượng tồn kho.
          </p>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
          {/* Left: Product Selection & Items Table */}
          <div className="lg:col-span-8 bg-white rounded-2xl border border-slate-200 shadow-sm flex flex-col overflow-hidden">
            <div className="px-6 py-4 flex items-center justify-between border-b border-slate-100">
              <div className="flex items-center gap-2 text-sm font-bold text-slate-800">
                <ClipboardList size={18} className="text-blue-600" />
                Danh sách hàng nhập ({items.length})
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
              <table className="w-full text-left border-collapse min-w-[600px]">
                <thead>
                  <tr className="border-b border-slate-200 bg-slate-50/70 text-xs font-semibold text-slate-500">
                    <th className="px-5 py-3">Mã</th>
                    <th className="px-5 py-3">Sản phẩm</th>
                    <th className="px-5 py-3 text-center">Số lượng</th>
                    <th className="px-5 py-3 text-right">Đơn giá (đ)</th>
                    <th className="px-5 py-3 text-right">Thành tiền</th>
                    <th className="px-5 py-3 w-12" />
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 text-sm">
                  {items.length === 0 ? (
                    <tr>
                      <td
                        colSpan={6}
                        className="px-6 py-16 text-center text-sm text-slate-400"
                      >
                        Chưa có sản phẩm nào trong phiếu. Nhấn &ldquo;Thêm sản
                        phẩm&rdquo; để bắt đầu.
                      </td>
                    </tr>
                  ) : (
                    items.map((item) => (
                      <tr
                        key={item.tempId}
                        className="hover:bg-slate-50/60 transition-colors"
                      >
                        <td className="px-5 py-3.5 font-mono text-xs font-semibold text-blue-700">
                          {item.sku || `SP-${item.productId}`}
                        </td>
                        <td className="px-5 py-3.5">
                          <p className="font-semibold text-slate-900">
                            {item.name}
                          </p>
                          <p className="text-xs text-slate-500">
                            {item.category}
                          </p>
                        </td>
                        <td className="px-5 py-3.5 text-center">
                          <Input
                            type="number"
                            min="1"
                            value={item.quantity}
                            onChange={(e) =>
                              updateItem(item.tempId, "quantity", e.target.value)
                            }
                            onBlur={(e) =>
                              updateItem(
                                item.tempId,
                                "quantity",
                                Math.max(
                                  1,
                                  Number.parseInt(e.target.value, 10) || 1
                                )
                              )
                            }
                            className="w-20 h-9 mx-auto text-center font-semibold tabular-nums"
                          />
                        </td>
                        <td className="px-5 py-3.5 text-right">
                          <CurrencyInput
                            value={item.importPrice ?? 0}
                            onChange={(val) =>
                              updateItem(item.tempId, "importPrice", val)
                            }
                            aria-label={`Đơn giá ${item.name}`}
                            className="w-32 h-9 ml-auto text-right font-medium"
                          />
                        </td>
                        <td className="px-5 py-3.5 text-right font-bold text-slate-900 tabular-nums whitespace-nowrap">
                          {(
                            Math.max(1, Number(item.quantity) || 0) *
                            Math.max(0, Number(item.importPrice) || 0)
                          ).toLocaleString("vi-VN")}{" "}
                          đ
                        </td>
                        <td className="px-5 py-3.5 text-right">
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
                className="inline-flex items-center gap-2 bg-blue-600 hover:bg-blue-700 text-white px-5 h-10 rounded-xl text-sm font-semibold shadow-sm shadow-blue-600/20 transition-colors disabled:opacity-50"
              >
                {createTicketMutation.isPending ? (
                  <Loader2 size={16} className="animate-spin" />
                ) : (
                  <Save size={16} />
                )}
                {createTicketMutation.isPending
                  ? "Đang xử lý..."
                  : "Xác nhận nhập kho"}
              </button>
            </div>
          </div>

          {/* Right: Ticket Metadata & Summary (sticky) */}
          <div className="lg:col-span-4 space-y-5 lg:sticky lg:top-24">
            <section className="bg-white p-6 rounded-2xl border border-slate-200 shadow-sm space-y-4">
              <h3 className="text-sm font-bold text-slate-900 pb-3 border-b border-slate-100">
                Thông tin phiếu nhập
              </h3>

              <div className="space-y-1.5">
                <Label htmlFor="ma-nhap">Mã phiếu nhập</Label>
                <Input
                  id="ma-nhap"
                  value={ticketCode}
                  readOnly
                  className="bg-slate-50 font-mono text-xs font-semibold text-slate-600"
                />
              </div>

              <div className="space-y-1.5">
                <Label htmlFor="nha-cung-cap">Nhà cung cấp *</Label>
                <div className="relative">
                  <select
                    id="nha-cung-cap"
                    value={supplier}
                    onChange={(e) => setSupplier(e.target.value)}
                    className="h-10 w-full rounded-xl border border-slate-200 bg-white pl-3.5 pr-9 text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 appearance-none"
                  >
                    <option value="">Chọn nhà cung cấp...</option>
                    {suppliers.map((sup) => (
                      <option key={sup.id} value={sup.id}>
                        {sup.name}
                      </option>
                    ))}
                  </select>
                  <ChevronDown
                    size={16}
                    className="absolute right-3 top-1/2 -translate-y-1/2 text-slate-400 pointer-events-none"
                  />
                </div>
              </div>

              <div className="space-y-1.5">
                <Label htmlFor="ngay-nhap">Ngày nhập</Label>
                <Input
                  id="ngay-nhap"
                  type="date"
                  value={importDate}
                  readOnly
                  disabled
                />
              </div>

              <div className="space-y-1.5">
                <Label htmlFor="ghi-chu">Ghi chú</Label>
                <textarea
                  id="ghi-chu"
                  value={note}
                  maxLength={450}
                  onChange={(e) => setNote(e.target.value)}
                  className="w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 resize-none"
                  placeholder="Nhập ghi chú về lô hàng..."
                  rows={3}
                />
              </div>
            </section>

            <div className="bg-gradient-to-br from-blue-600 to-indigo-700 text-white p-6 rounded-2xl shadow-lg relative overflow-hidden">
              <Warehouse
                size={110}
                className="absolute -right-4 -bottom-4 opacity-10"
              />
              <p className="text-xs font-medium text-blue-100 mb-1">
                Tổng giá trị nhập kho
              </p>
              <div className="text-3xl font-bold tabular-nums mb-4">
                {totalInvoice.toLocaleString("vi-VN")}{" "}
                <span className="text-base font-medium text-blue-100">đ</span>
              </div>
              <div className="inline-flex items-center gap-1.5 text-xs bg-white/15 px-3 py-1.5 rounded-full backdrop-blur-sm">
                <CheckCircle2 size={14} />
                <span>Trạng thái: Đang soạn thảo</span>
              </div>
            </div>
          </div>
        </div>

        <Modal
          isOpen={isAddModalOpen}
          onClose={() => setIsAddModalOpen(false)}
          title="Chọn sản phẩm nhập kho"
        >
          <AddStockItemForm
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
          type="IN"
        />

        <Modal
          isOpen={isCancelModalOpen}
          onClose={() => setIsCancelModalOpen(false)}
          title="Xác nhận hủy phiếu nhập"
          maxWidth="max-w-md"
        >
          <div className="space-y-5">
            <p className="text-sm text-slate-600">
              Bạn có chắc muốn hủy thao tác và xóa toàn bộ bản nháp phiếu nhập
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
