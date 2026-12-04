import React, { useMemo, useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { motion as Motion } from "framer-motion";
import {
  Package,
  ArrowDownToLine,
  ArrowUpFromLine,
  ArrowDownLeft,
  ArrowUpRight,
  DownloadCloud,
  Loader2,
  RefreshCw,
  Search,
  TrendingUp,
  Wallet,
  BadgeDollarSign,
} from "lucide-react";
import { toast } from "sonner";
import PageWrapper from "../../components/layout/PageWrapper";
import { TableRowsSkeleton } from "../../components/ui/Skeleton";
import { reportService } from "../../services/reportService";

const toLocalDateStr = (d) => {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
};

const getDefaultDateRange = () => {
  const today = new Date();
  const firstDay = new Date(today.getFullYear(), today.getMonth(), 1);
  return { from: toLocalDateStr(firstDay), to: toLocalDateStr(today) };
};

const formatCurrency = (val) =>
  `${Number(val || 0).toLocaleString("vi-VN")} đ`;

const formatTxDate = (raw) => {
  if (!raw) return "-";
  const d = new Date(raw);
  return Number.isNaN(d.getTime()) ? "-" : d.toLocaleString("vi-VN");
};

export default function Reports() {
  const [dateRange, setDateRange] = useState(getDefaultDateRange);
  const [fileFormat, setFileFormat] = useState("xlsx");
  const [downloadingId, setDownloadingId] = useState(null);
  const [searchTerm, setSearchTerm] = useState("");
  const [activeLogType, setActiveLogType] = useState("ALL");

  const reportTypes = [
    {
      id: "inventory",
      title: "Báo cáo tồn kho tổng thể",
      desc: "Chi tiết số lượng hiện có, định mức tối thiểu và cảnh báo thiếu hàng.",
      icon: Package,
      accentBg: "bg-blue-50 text-blue-600",
    },
    {
      id: "inward",
      title: "Báo cáo nhập kho định kỳ",
      desc: "Tổng hợp các giao dịch nhập hàng từ nhà cung cấp trong kỳ.",
      icon: ArrowDownToLine,
      accentBg: "bg-emerald-50 text-emerald-600",
    },
    {
      id: "outward",
      title: "Phân tích lưu lượng xuất kho",
      desc: "Thống kê hàng hóa xuất kho, giá trị bán ra và biến động kỳ.",
      icon: ArrowUpFromLine,
      accentBg: "bg-orange-50 text-orange-600",
    },
  ];

  const { data: businessReport } = useQuery({
    queryKey: ["report-business", dateRange.from, dateRange.to],
    retry: false,
    placeholderData: keepPreviousData,
    queryFn: async () => {
      const response = await reportService.getBusinessReport({
        from: dateRange.from,
        to: dateRange.to,
      });
      return response?.data || null;
    },
  });

  const { data: transactions = [], isLoading, isFetching } = useQuery({
    queryKey: ["report-transactions", dateRange.from, dateRange.to],
    placeholderData: keepPreviousData,
    queryFn: async () => {
      const response = await reportService.getTransactions({
        from: dateRange.from,
        to: dateRange.to,
        limit: 500,
      });
      return Array.isArray(response?.data) ? response.data : [];
    },
  });

  const filteredLogs = useMemo(() => {
    const keyword = searchTerm.trim().toLowerCase();

    return transactions.filter((transaction) => {
      const rawType = String(
        transaction.type || transaction.transactionType || ""
      ).toUpperCase();
      const txType =
        rawType.includes("IMPORT") ||
        rawType === "IN" ||
        rawType.includes("NHAP")
          ? "IN"
          : "OUT";

      const matchesType = activeLogType === "ALL" || txType === activeLogType;

      const matchesSearch =
        keyword === "" ||
        String(transaction.id || "").includes(keyword) ||
        String(transaction.productName || "").toLowerCase().includes(keyword) ||
        String(transaction.note || "").toLowerCase().includes(keyword);

      return matchesType && matchesSearch;
    });
  }, [transactions, searchTerm, activeLogType]);

  const handleRefresh = () => {
    setDateRange(getDefaultDateRange());
    setFileFormat("xlsx");
    setSearchTerm("");
    setActiveLogType("ALL");
    toast.success("Đã đặt lại bộ lọc báo cáo");
  };

  const handleDownload = async (reportId) => {
    const defaultName = `Bao_cao_${reportId}_${Date.now()}`;

    const triggerDownload = (blobData, extension, contentType) => {
      const blob =
        blobData instanceof Blob
          ? blobData
          : new Blob([blobData], {
              type: contentType || "application/octet-stream",
            });
      const url = window.URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.setAttribute("download", `${defaultName}.${extension}`);
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.URL.revokeObjectURL(url);
    };

    try {
      setDownloadingId(reportId);
      toast.info("Đang trích xuất dữ liệu báo cáo...");

      const response = await reportService.exportExcel({
        from: dateRange.from,
        to: dateRange.to,
        reportType: reportId,
        format: fileFormat,
      });
      triggerDownload(
        response.data,
        fileFormat,
        response?.headers?.["content-type"]
      );
      toast.success("Tải báo cáo thành công");
    } catch {
      try {
        const fallback = await reportService.exportFallbackCsv({
          from: dateRange.from,
          to: dateRange.to,
          reportType: reportId,
        });
        triggerDownload(fallback.blob, fallback.extension || "csv");
        toast.success("Đã tải bản CSV dự phòng");
      } catch {
        toast.error("Không thể tải báo cáo. Vui lòng kiểm tra Report Service.");
      }
    } finally {
      setDownloadingId(null);
    }
  };

  return (
    <PageWrapper>
      <div className="space-y-6">
        <div>
          <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
            Trung tâm báo cáo
          </h2>
          <p className="text-sm text-slate-500 mt-1">
            Theo dõi hiệu quả nhập xuất, xuất tệp Excel/CSV và tra cứu chi tiết
            giao dịch trong kỳ.
          </p>
        </div>

        {/* Filter Toolbar */}
        <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm flex flex-col lg:flex-row lg:items-end gap-4">
          <div className="flex-1 space-y-1.5">
            <label className="block text-xs font-semibold text-slate-500">
              Khoảng thời gian
            </label>
            <div className="flex flex-wrap sm:flex-nowrap items-center gap-2.5">
              <input
                type="date"
                value={dateRange.from}
                onChange={(e) =>
                  setDateRange({ ...dateRange, from: e.target.value })
                }
                className="h-10 bg-slate-50 border border-slate-200 rounded-xl px-3.5 text-sm font-medium text-slate-800 outline-none focus:bg-white focus:border-blue-600 w-full"
              />
              <span className="text-slate-400 text-sm hidden sm:inline">→</span>
              <input
                type="date"
                value={dateRange.to}
                onChange={(e) =>
                  setDateRange({ ...dateRange, to: e.target.value })
                }
                className="h-10 bg-slate-50 border border-slate-200 rounded-xl px-3.5 text-sm font-medium text-slate-800 outline-none focus:bg-white focus:border-blue-600 w-full"
              />
            </div>
          </div>

          <div className="w-full lg:w-60 space-y-1.5">
            <label className="block text-xs font-semibold text-slate-500">
              Định dạng xuất tệp
            </label>
            <select
              value={fileFormat}
              onChange={(e) => setFileFormat(e.target.value)}
              className="h-10 bg-slate-50 border border-slate-200 rounded-xl px-3.5 text-sm font-medium text-slate-800 outline-none focus:bg-white focus:border-blue-600 w-full"
            >
              <option value="xlsx">Excel (.xlsx)</option>
              <option value="csv">CSV UTF-8 (.csv)</option>
            </select>
          </div>

          <button
            type="button"
            onClick={handleRefresh}
            className="h-10 px-5 rounded-xl bg-slate-900 hover:bg-slate-800 text-white text-sm font-semibold inline-flex items-center justify-center gap-2 transition-colors shrink-0"
          >
            <RefreshCw size={15} />
            Đặt lại
          </button>
        </div>

        {/* Business KPI Summary */}
        {businessReport && (
          <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
            <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm">
              <div className="flex items-center justify-between mb-2">
                <span className="text-xs font-semibold text-slate-500">
                  Tổng doanh thu xuất kho
                </span>
                <div className="w-8 h-8 rounded-lg bg-blue-50 text-blue-600 flex items-center justify-center">
                  <BadgeDollarSign size={16} />
                </div>
              </div>
              <div className="text-xl font-bold text-slate-900 tabular-nums">
                {formatCurrency(businessReport.totalRevenue)}
              </div>
            </div>

            <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm">
              <div className="flex items-center justify-between mb-2">
                <span className="text-xs font-semibold text-slate-500">
                  Tổng chi phí nhập kho
                </span>
                <div className="w-8 h-8 rounded-lg bg-orange-50 text-orange-600 flex items-center justify-center">
                  <Wallet size={16} />
                </div>
              </div>
              <div className="text-xl font-bold text-slate-900 tabular-nums">
                {formatCurrency(businessReport.totalCost)}
              </div>
            </div>

            <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm">
              <div className="flex items-center justify-between mb-2">
                <span className="text-xs font-semibold text-slate-500">
                  Chênh lệch thu / chi trong kỳ
                </span>
                <div className="w-8 h-8 rounded-lg bg-emerald-50 text-emerald-600 flex items-center justify-center">
                  <TrendingUp size={16} />
                </div>
              </div>
              <div
                className={`text-xl font-bold tabular-nums ${
                  Number(businessReport.grossProfit || 0) >= 0
                    ? "text-emerald-600"
                    : "text-red-600"
                }`}
              >
                {formatCurrency(businessReport.grossProfit)}
              </div>
            </div>
          </div>
        )}

        {/* Export Cards */}
        <div className="grid grid-cols-1 md:grid-cols-3 gap-5">
          {reportTypes.map((report) => {
            const Icon = report.icon;
            const isDownloading = downloadingId === report.id;
            return (
              <div
                key={report.id}
                className="bg-white p-6 rounded-2xl border border-slate-200 shadow-sm hover:shadow-md transition-shadow flex flex-col justify-between"
              >
                <div>
                  <div
                    className={`w-11 h-11 rounded-xl flex items-center justify-center mb-4 ${report.accentBg}`}
                  >
                    <Icon size={21} />
                  </div>
                  <h3 className="text-base font-bold text-slate-900 mb-1.5">
                    {report.title}
                  </h3>
                  <p className="text-sm text-slate-500 leading-relaxed mb-6">
                    {report.desc}
                  </p>
                </div>

                <button
                  type="button"
                  onClick={() => handleDownload(report.id)}
                  disabled={isDownloading}
                  className="w-full h-10 inline-flex items-center justify-center gap-2 bg-blue-50 hover:bg-blue-600 text-blue-700 hover:text-white px-4 rounded-xl text-xs font-semibold transition-colors disabled:opacity-60"
                >
                  {isDownloading ? (
                    <Loader2 size={15} className="animate-spin" />
                  ) : (
                    <DownloadCloud size={15} />
                  )}
                  {isDownloading
                    ? "Đang xuất tệp..."
                    : `Tải xuống ${fileFormat.toUpperCase()}`}
                </button>
              </div>
            );
          })}
        </div>

        {/* Transaction Preview Table */}
        <div className="bg-white p-6 rounded-2xl border border-slate-200 shadow-sm space-y-5">
          <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
            <div>
              <h3 className="text-base font-bold text-slate-900">
                Giao dịch trong khoảng thời gian đã chọn
              </h3>
              <p className="text-xs text-slate-500 mt-0.5">
                Hiển thị {filteredLogs.length} bản ghi khớp bộ lọc
              </p>
            </div>

            <div className="inline-flex bg-slate-100 p-1 rounded-xl self-start">
              {[
                { key: "ALL", label: "Tất cả" },
                { key: "IN", label: "Nhập kho" },
                { key: "OUT", label: "Xuất kho" },
              ].map((tab) => {
                const isActive = activeLogType === tab.key;
                return (
                  <button
                    key={tab.key}
                    type="button"
                    onClick={() => setActiveLogType(tab.key)}
                    className={`relative z-0 px-3.5 py-1.5 rounded-lg text-xs font-semibold transition-colors ${
                      isActive
                        ? "text-slate-900"
                        : "text-slate-500 hover:text-slate-800"
                    }`}
                  >
                    {isActive && (
                      <Motion.span
                        layoutId="reports-log-tab"
                        transition={{ type: "spring", stiffness: 520, damping: 38 }}
                        className="absolute inset-0 rounded-lg bg-white shadow-sm -z-10"
                      />
                    )}
                    {tab.label}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="relative">
            <Search
              size={17}
              className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
            />
            <input
              type="text"
              value={searchTerm}
              onChange={(e) => setSearchTerm(e.target.value)}
              placeholder="Tìm theo mã giao dịch, tên sản phẩm hoặc ghi chú..."
              className="w-full h-10 pl-10 pr-4 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-800 outline-none focus:bg-white focus:border-blue-600 transition-colors"
            />
          </div>

          <div className="overflow-x-auto">
            <table className="w-full min-w-[780px] text-left border-collapse">
              <thead>
                <tr className="border-b border-slate-200 text-xs font-semibold text-slate-500">
                  <th className="py-3 pr-4">Mã GD</th>
                  <th className="py-3 px-4">Sản phẩm</th>
                  <th className="py-3 px-4 text-center">Loại</th>
                  <th className="py-3 px-4 text-right">Số lượng</th>
                  <th className="py-3 px-4 text-right">Thành tiền</th>
                  <th className="py-3 px-4">Thời gian</th>
                  <th className="py-3 pl-4">Ghi chú</th>
                </tr>
              </thead>
              <tbody
                className={`divide-y divide-slate-100 text-sm transition-opacity duration-150 ${
                  isFetching && !isLoading ? "opacity-65" : "opacity-100"
                }`}
              >
                {isLoading ? (
                  <TableRowsSkeleton rows={6} columns={7} />
                ) : filteredLogs.length === 0 ? (
                  <tr>
                    <td
                      colSpan={7}
                      className="py-12 text-center text-sm text-slate-400"
                    >
                      Không có giao dịch nào phù hợp trong khoảng thời gian này.
                    </td>
                  </tr>
                ) : (
                  filteredLogs.slice(0, 50).map((item, idx) => {
                    const rawType = String(
                      item.type || item.transactionType || ""
                    ).toUpperCase();
                    const isIn =
                      rawType.includes("IMPORT") ||
                      rawType === "IN" ||
                      rawType.includes("NHAP");
                    return (
                      <tr
                        key={item.id ?? idx}
                        className="hover:bg-slate-50/80 transition-colors"
                      >
                        <td className="py-3 pr-4 font-mono text-xs font-semibold text-slate-500">
                          #{item.id}
                        </td>
                        <td className="py-3 px-4 font-semibold text-slate-900">
                          {item.productName || "-"}
                        </td>
                        <td className="py-3 px-4 text-center">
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
                        <td className="py-3 px-4 text-right font-bold tabular-nums text-slate-900">
                          {Number(item.quantity || 0).toLocaleString("vi-VN")}
                        </td>
                        <td className="py-3 px-4 text-right tabular-nums text-slate-700">
                          {formatCurrency(item.totalAmount)}
                        </td>
                        <td className="py-3 px-4 text-xs text-slate-500">
                          {formatTxDate(item.date || item.transactionDate)}
                        </td>
                        <td className="py-3 pl-4 text-xs text-slate-500 max-w-[220px] truncate">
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
      </div>
    </PageWrapper>
  );
}
