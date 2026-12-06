import React, { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { motion as Motion } from "framer-motion";
import {
  Search,
  ArrowDownLeft,
  ArrowUpRight,
  AlertCircle,
  FileText,
} from "lucide-react";
import PageWrapper from "../../components/layout/PageWrapper";
import { TableRowsSkeleton } from "../../components/ui/Skeleton";
import { stockService } from "../../services/stockService";
import { supplierService } from "../../services/supplierService";
import Modal from "../../components/ui/Modal";
import PrintActionButton from "../../components/print/PrintActionButton";
import {
  formatCreatorLabel,
  formatVietnamDateTime,
} from "../../lib/formatters";

const resolveTransactionType = (item) =>
  String(item?.type || item?.transactionType || "").toUpperCase();

const isImportTransaction = (item) => {
  const transactionType = resolveTransactionType(item);
  return (
    transactionType.includes("IMPORT") ||
    transactionType === "IN" ||
    transactionType.includes("NHAP")
  );
};

const formatDateTime = (raw) =>
  formatVietnamDateTime(raw, { includeSeconds: true }) || "-";

const extractPartnerFromNote = (rawNote) => {
  const note = String(rawNote || "").trim();
  const match = note.match(/Khách:\s*([^—]+)/i);
  if (match && match[1]) {
    return match[1].trim();
  }
  return "";
};

export default function StockInHistory() {
  const [activeLogType, setActiveLogType] = useState("ALL");
  const [searchTerm, setSearchTerm] = useState("");
  const [limit, setLimit] = useState(10);
  const [selectedTransaction, setSelectedTransaction] = useState(null);

  const {
    data: history = [],
    isLoading,
    isError,
    refetch,
  } = useQuery({
    queryKey: ["stock-history", limit],
    queryFn: async () => {
      const res = await stockService.getHistory({ limit });
      return Array.isArray(res?.data) ? res.data : [];
    },
  });

  const { data: suppliers = [] } = useQuery({
    queryKey: ["suppliers"],
    queryFn: async () => {
      const res = await supplierService.getAll();
      return Array.isArray(res?.data) ? res.data : [];
    },
  });

  const filteredLogs = history.filter((item) => {
    const isIn = isImportTransaction(item);
    const itemType = isIn ? "IN" : "OUT";
    const matchTab = activeLogType === "ALL" || itemType === activeLogType;
    const searchLower = searchTerm.trim().toLowerCase();
    const matchSearch =
      searchLower === "" ||
      String(item.id || "")
        .toLowerCase()
        .includes(searchLower) ||
      String(item.productName || item.name || "")
        .toLowerCase()
        .includes(searchLower) ||
      formatCreatorLabel(item.createdBy, item.createdById)
        .toLowerCase()
        .includes(searchLower) ||
      String(item.note || "")
        .toLowerCase()
        .includes(searchLower);
    return matchTab && matchSearch;
  });

  const selectedSupplier = selectedTransaction?.supplierId
    ? suppliers.find((s) => s.id === selectedTransaction.supplierId)
    : null;

  return (
    <PageWrapper>
      <div className="space-y-6">
        <div className="flex flex-col sm:flex-row sm:items-end sm:justify-between gap-3">
          <div>
            <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
              Nhật ký giao dịch kho
            </h2>
            <p className="text-sm text-slate-500 mt-1">
              Hiển thị {limit} giao dịch gần nhất — tra cứu lịch sử nhập xuất và
              in lại phiếu chi tiết khi cần thiết.
            </p>
          </div>
          <div className="inline-flex items-center gap-2 self-start sm:self-auto">
            <label
              htmlFor="history-limit-select"
              className="text-xs font-semibold text-slate-500"
            >
              Số dòng:
            </label>
            <select
              id="history-limit-select"
              value={limit}
              onChange={(e) => setLimit(Number(e.target.value) || 10)}
              className="h-9 px-3 rounded-xl border border-slate-200 bg-white text-xs font-semibold text-slate-700 outline-none focus:border-blue-600"
            >
              <option value={10}>10 giao dịch gần nhất</option>
              <option value={20}>20 giao dịch gần nhất</option>
              <option value={50}>50 giao dịch gần nhất</option>
            </select>
          </div>
        </div>

        <div className="bg-white p-6 rounded-2xl border border-slate-200 shadow-sm space-y-5">
          <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
            <div className="relative flex-1 max-w-md">
              <Search
                size={17}
                className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
              />
              <input
                value={searchTerm}
                onChange={(e) => setSearchTerm(e.target.value)}
                placeholder="Tìm theo mã GD, sản phẩm, người lập, ghi chú..."
                className="w-full h-10 pl-10 pr-4 bg-slate-50 border border-slate-200 focus:bg-white focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 rounded-xl text-sm text-slate-900 outline-none transition-colors"
              />
            </div>

            <div className="inline-flex bg-slate-100 p-1 rounded-xl self-start">
              {[
                { key: "ALL", label: "Tất cả", activeText: "text-slate-900" },
                {
                  key: "IN",
                  label: "Nhập kho",
                  icon: ArrowDownLeft,
                  activeText: "text-blue-700",
                },
                {
                  key: "OUT",
                  label: "Xuất kho",
                  icon: ArrowUpRight,
                  activeText: "text-orange-700",
                },
              ].map((tab) => {
                const TabIcon = tab.icon;
                const isActive = activeLogType === tab.key;
                return (
                  <button
                    key={tab.key}
                    type="button"
                    onClick={() => setActiveLogType(tab.key)}
                    className={`relative z-0 px-3.5 py-1.5 text-xs font-semibold rounded-lg inline-flex items-center gap-1.5 transition-colors ${
                      isActive
                        ? tab.activeText
                        : "text-slate-500 hover:text-slate-800"
                    }`}
                  >
                    {isActive && (
                      <Motion.span
                        layoutId="history-log-tab"
                        transition={{ type: "spring", stiffness: 520, damping: 38 }}
                        className="absolute inset-0 rounded-lg bg-white shadow-sm -z-10"
                      />
                    )}
                    {TabIcon && <TabIcon size={14} />}
                    {tab.label}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="overflow-x-auto">
            <table className="w-full min-w-[780px] text-left border-collapse">
              <thead>
                <tr className="border-b border-slate-200 text-xs font-semibold text-slate-500">
                  <th className="py-3 pr-4">Mã GD</th>
                  <th className="py-3 px-4">Sản phẩm</th>
                  <th className="py-3 px-4 text-center">Loại</th>
                  <th className="py-3 px-4 text-right">Số lượng</th>
                  <th className="py-3 px-4 text-right">Đơn giá</th>
                  <th className="py-3 px-4">Người lập</th>
                  <th className="py-3 px-4">Thời gian</th>
                  <th className="py-3 pl-4">Ghi chú</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 text-sm">
                {isLoading ? (
                  <TableRowsSkeleton rows={6} columns={8} />
                ) : isError ? (
                  <tr>
                    <td colSpan={8} className="py-16 text-center text-red-600">
                      <AlertCircle className="mx-auto mb-2" size={28} />
                      <p className="text-sm font-medium mb-3">
                        Không thể tải nhật ký giao dịch.
                      </p>
                      <button
                        type="button"
                        onClick={() => refetch()}
                        className="px-4 py-2 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-semibold"
                      >
                        Thử lại
                      </button>
                    </td>
                  </tr>
                ) : filteredLogs.length === 0 ? (
                  <tr>
                    <td colSpan={8} className="py-16 text-center">
                      <FileText
                        className="mx-auto text-slate-300 mb-2"
                        size={32}
                      />
                      <p className="text-sm font-medium text-slate-500">
                        Chưa có giao dịch nào phù hợp bộ lọc.
                      </p>
                    </td>
                  </tr>
                ) : (
                  filteredLogs.map((item, idx) => {
                    const isIn = isImportTransaction(item);
                    const txDateRaw = item.date || item.transactionDate;
                    return (
                      <tr
                        key={item.id ?? `${item.productId}-${idx}`}
                        onClick={() => setSelectedTransaction(item)}
                        className="hover:bg-blue-50/40 transition-colors cursor-pointer group"
                      >
                        <td className="py-3.5 pr-4 font-mono text-xs font-semibold text-slate-500 group-hover:text-blue-600">
                          #{item.id}
                        </td>
                        <td className="py-3.5 px-4 font-semibold text-slate-900">
                          {item.productName || "-"}
                        </td>
                        <td className="py-3.5 px-4 text-center">
                          <span
                            className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-xs font-semibold ${
                              isIn
                                ? "bg-blue-50 text-blue-700"
                                : "bg-orange-50 text-orange-700"
                            }`}
                          >
                            {isIn ? (
                              <ArrowDownLeft size={12} />
                            ) : (
                              <ArrowUpRight size={12} />
                            )}
                            {isIn ? "Nhập" : "Xuất"}
                          </span>
                        </td>
                        <td className="py-3.5 px-4 text-right font-bold tabular-nums text-slate-900">
                          {Number(item.quantity || 0).toLocaleString("vi-VN")}
                        </td>
                        <td className="py-3.5 px-4 text-right tabular-nums text-slate-600">
                          {Number(item.unitPrice || 0).toLocaleString("vi-VN")} đ
                        </td>
                        <td className="py-3.5 px-4 text-xs font-medium text-slate-700">
                          {formatCreatorLabel(item.createdBy, item.createdById)}
                        </td>
                        <td className="py-3.5 px-4 text-xs text-slate-500">
                          {formatDateTime(txDateRaw)}
                        </td>
                        <td className="py-3.5 pl-4 text-xs text-slate-500 max-w-[220px] truncate">
                          {item.note || "-"}
                        </td>
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </div>

        {/* Transaction Detail Modal */}
        <Modal
          isOpen={Boolean(selectedTransaction)}
          onClose={() => setSelectedTransaction(null)}
          title="Chi tiết giao dịch kho"
        >
          {selectedTransaction && (
            <div className="space-y-5">
              <div className="flex items-start justify-between gap-4 pb-4 border-b border-slate-100">
                <div>
                  <p className="text-xs font-medium text-slate-400">
                    Mã giao dịch
                  </p>
                  <h4 className="text-2xl font-bold text-slate-900 font-mono mt-0.5">
                    #{selectedTransaction.id}
                  </h4>
                  <p className="text-xs text-slate-500 mt-1">
                    {formatDateTime(
                      selectedTransaction.date ||
                        selectedTransaction.transactionDate
                    )}
                  </p>
                </div>

                <div className="flex flex-col items-end gap-2.5">
                  <span
                    className={`px-3 py-1 rounded-full text-xs font-semibold ${
                      isImportTransaction(selectedTransaction)
                        ? "bg-blue-50 text-blue-700"
                        : "bg-orange-50 text-orange-700"
                    }`}
                  >
                    {isImportTransaction(selectedTransaction)
                      ? "Nhập kho"
                      : "Xuất kho"}
                  </span>

                  <PrintActionButton
                    ticketData={{
                      code: `GD-${selectedTransaction.id}`,
                      date:
                        selectedTransaction.date ||
                        selectedTransaction.transactionDate,
                      createdBy: selectedTransaction.createdBy || null,
                      createdById: selectedTransaction.createdById ?? null,
                      partnerName: isImportTransaction(selectedTransaction)
                        ? selectedSupplier?.name ||
                          (selectedTransaction.supplierId
                            ? `NCC #${selectedTransaction.supplierId}`
                            : "Không rõ")
                        : extractPartnerFromNote(selectedTransaction.note) ||
                          "Khách lẻ",
                      partnerPhone: selectedSupplier?.phone || "",
                      partnerAddress: selectedSupplier?.address || "",
                      note: selectedTransaction.note || "Hệ thống ghi nhận",
                      items: [
                        {
                          productId: selectedTransaction.productId,
                          sku: `SP-${selectedTransaction.productId || selectedTransaction.id}`,
                          name: selectedTransaction.productName,
                          unit: selectedTransaction.unit || "—",
                          quantity: selectedTransaction.quantity,
                          unitPrice: selectedTransaction.unitPrice ?? 0,
                        },
                      ],
                    }}
                    type={
                      isImportTransaction(selectedTransaction) ? "IN" : "OUT"
                    }
                    className="bg-slate-100 hover:bg-blue-600 hover:text-white rounded-xl transition-colors px-3 py-2 text-xs font-semibold"
                  />
                </div>
              </div>

              <div className="bg-slate-50 rounded-2xl p-4 space-y-4 border border-slate-200/70">
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  <div>
                    <p className="text-xs font-medium text-slate-500">Sản phẩm</p>
                    <p className="text-base font-bold text-slate-900 mt-0.5">
                      {selectedTransaction.productName || "-"}
                    </p>
                  </div>
                  <div>
                    <p className="text-xs font-medium text-slate-500">
                      Người lập
                    </p>
                    <p className="text-sm font-semibold text-slate-800 mt-0.5">
                      {formatCreatorLabel(
                        selectedTransaction.createdBy,
                        selectedTransaction.createdById
                      )}
                    </p>
                  </div>
                </div>

                <div className="grid grid-cols-3 gap-3 pt-2 border-t border-slate-200/70">
                  <div>
                    <p className="text-xs text-slate-500">Số lượng</p>
                    <p className="text-base font-bold text-slate-900 tabular-nums mt-0.5">
                      {Number(selectedTransaction.quantity || 0).toLocaleString(
                        "vi-VN"
                      )}
                    </p>
                  </div>
                  <div>
                    <p className="text-xs text-slate-500">Đơn giá</p>
                    <p className="text-base font-bold text-slate-900 tabular-nums mt-0.5">
                      {Number(selectedTransaction.unitPrice || 0).toLocaleString(
                        "vi-VN"
                      )}{" "}
                      đ
                    </p>
                  </div>
                  <div>
                    <p className="text-xs text-slate-500">Thành tiền</p>
                    <p className="text-base font-bold text-blue-700 tabular-nums mt-0.5">
                      {Number(
                        selectedTransaction.totalAmount || 0
                      ).toLocaleString("vi-VN")}{" "}
                      đ
                    </p>
                  </div>
                </div>

                <div className="pt-2 border-t border-slate-200/70">
                  <p className="text-xs font-medium text-slate-500">Ghi chú</p>
                  <p className="text-sm text-slate-700 mt-0.5">
                    {selectedTransaction.note || "Không có ghi chú thêm."}
                  </p>
                </div>
              </div>
            </div>
          )}
        </Modal>
      </div>
    </PageWrapper>
  );
}
