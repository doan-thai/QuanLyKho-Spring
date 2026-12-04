import React from "react";
import { Link, useNavigate } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import {
  Boxes,
  AlertTriangle,
  ArrowDownToLine,
  ArrowUpFromLine,
  ArrowDownLeft,
  ArrowUpRight,
  BarChart3,
  ArrowRight,
  PackageCheck,
} from "lucide-react";
import {
  BarChart,
  Bar,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  Legend,
  ResponsiveContainer,
} from "recharts";
import PageWrapper from "../../components/layout/PageWrapper";
import { Skeleton, TableRowsSkeleton } from "../../components/ui/Skeleton";
import { stockService } from "../../services/stockService";
import useAuthStore from "../../lib/authStore";

const toLocalDateStr = (dateObj) => {
  const y = dateObj.getFullYear();
  const m = String(dateObj.getMonth() + 1).padStart(2, "0");
  const d = String(dateObj.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
};

const parseSafeDate = (raw) => {
  if (!raw) return null;
  const d = new Date(raw);
  return Number.isNaN(d.getTime()) ? null : d;
};

const DAYS_LABEL = ["CN", "Th 2", "Th 3", "Th 4", "Th 5", "Th 6", "Th 7"];

export default function Dashboard() {
  const navigate = useNavigate();
  const { role, username } = useAuthStore();

  const canOperateStock = role === "Admin" || role === "ThuKho";
  const canViewReports = role === "Admin" || role === "KeToan";

  const { data: stats, isLoading } = useQuery({
    queryKey: ["dashboard-stats"],
    retry: false,
    queryFn: async () => {
      const stockRes = await stockService.getInventory();
      const inventory = Array.isArray(stockRes?.data) ? stockRes.data : [];

      let history = [];
      try {
        const historyRes = await stockService.getHistory({ limit: 500 });
        history = Array.isArray(historyRes?.data) ? historyRes.data : [];
      } catch {
        history = [];
      }

      const lowStockList = inventory.filter(
        (item) => Boolean(item.isLowStock) || Number(item.stock) < Number(item.minStock)
      );
      const totalStock = inventory.reduce(
        (sum, item) => sum + Number(item.stock || 0),
        0
      );

      const now = new Date();
      let monthlyIn = 0;
      let monthlyOut = 0;

      const chartData = Array.from({ length: 7 }, (_, i) => {
        const d = new Date();
        d.setDate(d.getDate() - (6 - i));
        return {
          dateStr: toLocalDateStr(d),
          day: DAYS_LABEL[d.getDay()],
          in: 0,
          out: 0,
        };
      });

      history.forEach((tx) => {
        const d = parseSafeDate(tx.date || tx.transactionDate);
        const txType = String(tx.type || tx.transactionType || "").toUpperCase();
        const isImport =
          txType.includes("IMPORT") ||
          txType === "IN" ||
          txType.includes("NHAP");
        const isExport =
          txType.includes("EXPORT") ||
          txType === "OUT" ||
          txType.includes("XUAT");
        const qty = Number(tx.quantity || 0);

        if (d) {
          if (
            d.getMonth() === now.getMonth() &&
            d.getFullYear() === now.getFullYear()
          ) {
            if (isImport) monthlyIn += qty;
            if (isExport) monthlyOut += qty;
          }

          const localStr = toLocalDateStr(d);
          const slot = chartData.find((item) => item.dateStr === localStr);
          if (slot) {
            if (isImport) slot.in += qty;
            if (isExport) slot.out += qty;
          }
        }
      });

      const recentActivities = history.slice(0, 6).map((item, idx) => {
        const txType = String(item.type || item.transactionType || "").toUpperCase();
        const isImport =
          txType.includes("IMPORT") ||
          txType === "IN" ||
          txType.includes("NHAP");
        const parsedDate = parseSafeDate(item.date || item.transactionDate);
        return {
          id: item.id ?? `${txType}-${idx}`,
          type: isImport ? "in" : "out",
          productName: item.productName || item.name || "Sản phẩm",
          quantity: Number(item.quantity || 0),
          timeLabel: parsedDate
            ? parsedDate.toLocaleString("vi-VN", {
                day: "2-digit",
                month: "2-digit",
                hour: "2-digit",
                minute: "2-digit",
              })
            : "Vừa xong",
        };
      });

      return {
        inventory,
        lowStockList,
        totalProducts: inventory.length,
        totalStock,
        alertsCount: lowStockList.length,
        monthlyIn,
        monthlyOut,
        chartData,
        recentActivities,
      };
    },
  });

  if (isLoading) {
    return (
      <PageWrapper>
        <div className="space-y-6">
          <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
            <div className="space-y-2">
              <Skeleton className="h-8 w-56" />
              <Skeleton className="h-4 w-80 max-w-full" />
            </div>
            <div className="flex gap-2.5">
              <Skeleton className="h-10 w-28" />
              <Skeleton className="h-10 w-28" />
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
            {Array.from({ length: 4 }, (_, i) => (
              <div
                key={`kpi-skel-${i}`}
                className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm space-y-3"
              >
                <div className="flex items-center justify-between">
                  <Skeleton className="h-3.5 w-24 rounded-md" />
                  <Skeleton className="h-9 w-9 rounded-xl" />
                </div>
                <Skeleton className="h-8 w-28" />
                <Skeleton className="h-3 w-36 rounded-md" />
              </div>
            ))}
          </div>

          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            <div className="lg:col-span-8 bg-white p-6 rounded-2xl border border-slate-200 shadow-sm space-y-4">
              <div className="space-y-1.5">
                <Skeleton className="h-5 w-52" />
                <Skeleton className="h-3.5 w-72 max-w-full" />
              </div>
              <Skeleton className="h-[300px] w-full rounded-2xl" />
            </div>

            <div className="lg:col-span-4 bg-white p-6 rounded-2xl border border-slate-200 shadow-sm space-y-4">
              <div className="flex items-center justify-between">
                <Skeleton className="h-5 w-36" />
                <Skeleton className="h-4 w-14" />
              </div>
              <div className="space-y-3">
                {Array.from({ length: 5 }, (_, i) => (
                  <Skeleton key={`act-skel-${i}`} className="h-14 w-full" />
                ))}
              </div>
            </div>
          </div>

          <div className="bg-white p-6 rounded-2xl border border-slate-200 shadow-sm space-y-4">
            <Skeleton className="h-5 w-48" />
            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse min-w-[640px]">
                <tbody>
                  <TableRowsSkeleton rows={5} columns={5} />
                </tbody>
              </table>
            </div>
          </div>
        </div>
      </PageWrapper>
    );
  }

  return (
    <PageWrapper>
      <div className="space-y-6">
        {/* Welcome Header & Quick Actions */}
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
          <div>
            <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
              Xin chào, {username || "bạn"}
            </h2>
            <p className="text-sm text-slate-500 mt-1">
              Theo dõi biến động nhập xuất và tình trạng tồn kho theo thời gian
              thực.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            {canOperateStock && (
              <>
                <button
                  type="button"
                  onClick={() => navigate("/stock-in")}
                  className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold shadow-sm shadow-blue-600/20 transition-colors"
                >
                  <ArrowDownToLine size={16} />
                  Nhập kho
                </button>
                <button
                  type="button"
                  onClick={() => navigate("/stock-out")}
                  className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-white hover:bg-slate-50 text-slate-700 border border-slate-200 text-sm font-semibold shadow-sm transition-colors"
                >
                  <ArrowUpFromLine size={16} className="text-orange-600" />
                  Xuất kho
                </button>
              </>
            )}
            {canViewReports && (
              <button
                type="button"
                onClick={() => navigate("/reports")}
                className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-white hover:bg-slate-50 text-slate-700 border border-slate-200 text-sm font-semibold shadow-sm transition-colors"
              >
                <BarChart3 size={16} className="text-blue-600" />
                Xuất báo cáo
              </button>
            )}
          </div>
        </div>

        {/* 4 KPI Cards */}
        <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
          <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm hover:shadow-md transition-shadow">
            <div className="flex items-center justify-between mb-3">
              <span className="text-xs font-semibold text-slate-500">
                Tổng tồn kho
              </span>
              <div className="w-9 h-9 rounded-xl bg-blue-50 text-blue-600 flex items-center justify-center">
                <Boxes size={18} />
              </div>
            </div>
            <div className="text-2xl font-bold text-slate-900 tabular-nums">
              {(stats?.totalStock || 0).toLocaleString("vi-VN")}
            </div>
            <p className="text-xs text-slate-500 mt-1">
              Trên {stats?.totalProducts || 0} mặt hàng đang quản lý
            </p>
          </div>

          <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm hover:shadow-md transition-shadow">
            <div className="flex items-center justify-between mb-3">
              <span className="text-xs font-semibold text-slate-500">
                Cảnh báo tồn thấp
              </span>
              <div
                className={`w-9 h-9 rounded-xl flex items-center justify-center ${
                  (stats?.alertsCount || 0) > 0
                    ? "bg-amber-50 text-amber-600"
                    : "bg-emerald-50 text-emerald-600"
                }`}
              >
                {(stats?.alertsCount || 0) > 0 ? (
                  <AlertTriangle size={18} />
                ) : (
                  <PackageCheck size={18} />
                )}
              </div>
            </div>
            <div
              className={`text-2xl font-bold tabular-nums ${
                (stats?.alertsCount || 0) > 0
                  ? "text-amber-600"
                  : "text-slate-900"
              }`}
            >
              {stats?.alertsCount || 0}
            </div>
            <p className="text-xs text-slate-500 mt-1">
              {(stats?.alertsCount || 0) > 0
                ? "Mặt hàng dưới ngưỡng tối thiểu"
                : "Mọi mặt hàng đều đạt ngưỡng an toàn"}
            </p>
          </div>

          <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm hover:shadow-md transition-shadow">
            <div className="flex items-center justify-between mb-3">
              <span className="text-xs font-semibold text-slate-500">
                Nhập kho tháng này
              </span>
              <div className="w-9 h-9 rounded-xl bg-emerald-50 text-emerald-600 flex items-center justify-center">
                <ArrowDownLeft size={18} />
              </div>
            </div>
            <div className="text-2xl font-bold text-emerald-600 tabular-nums">
              +{(stats?.monthlyIn || 0).toLocaleString("vi-VN")}
            </div>
            <p className="text-xs text-slate-500 mt-1">Đơn vị hàng đã nhập</p>
          </div>

          <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm hover:shadow-md transition-shadow">
            <div className="flex items-center justify-between mb-3">
              <span className="text-xs font-semibold text-slate-500">
                Xuất kho tháng này
              </span>
              <div className="w-9 h-9 rounded-xl bg-orange-50 text-orange-600 flex items-center justify-center">
                <ArrowUpRight size={18} />
              </div>
            </div>
            <div className="text-2xl font-bold text-orange-600 tabular-nums">
              -{(stats?.monthlyOut || 0).toLocaleString("vi-VN")}
            </div>
            <p className="text-xs text-slate-500 mt-1">Đơn vị hàng đã xuất</p>
          </div>
        </div>

        {/* Chart & Recent Activities */}
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          <div className="lg:col-span-8 bg-white p-6 rounded-2xl border border-slate-200 shadow-sm">
            <div className="flex items-center justify-between gap-4 mb-6">
              <div>
                <h3 className="text-base font-bold text-slate-900">
                  Lưu lượng nhập & xuất 7 ngày qua
                </h3>
                <p className="text-xs text-slate-500 mt-0.5">
                  So sánh tổng số lượng hàng hóa luân chuyển theo ngày
                </p>
              </div>
            </div>
            <div className="w-full h-[300px]">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={stats?.chartData || []} barGap={6}>
                  <CartesianGrid
                    strokeDasharray="3 3"
                    vertical={false}
                    stroke="#E2E8F0"
                  />
                  <XAxis
                    dataKey="day"
                    axisLine={false}
                    tickLine={false}
                    tick={{ fill: "#64748B", fontSize: 12 }}
                  />
                  <YAxis
                    axisLine={false}
                    tickLine={false}
                    tick={{ fill: "#64748B", fontSize: 12 }}
                  />
                  <Tooltip
                    contentStyle={{
                      borderRadius: "12px",
                      border: "1px solid #E2E8F0",
                      boxShadow: "0 10px 25px -5px rgba(15, 23, 42, 0.1)",
                      fontSize: "13px",
                    }}
                  />
                  <Legend
                    iconType="circle"
                    wrapperStyle={{ fontSize: "13px", paddingTop: "12px" }}
                  />
                  <Bar
                    dataKey="in"
                    name="Nhập kho"
                    fill="#2563EB"
                    radius={[6, 6, 0, 0]}
                    maxBarSize={36}
                  />
                  <Bar
                    dataKey="out"
                    name="Xuất kho"
                    fill="#EA580C"
                    radius={[6, 6, 0, 0]}
                    maxBarSize={36}
                  />
                </BarChart>
              </ResponsiveContainer>
            </div>
          </div>

          <div className="lg:col-span-4 bg-white p-6 rounded-2xl border border-slate-200 shadow-sm flex flex-col">
            <div className="flex items-center justify-between mb-5">
              <h3 className="text-base font-bold text-slate-900">
                Hoạt động gần đây
              </h3>
              <Link
                to="/stock-history"
                className="inline-flex items-center gap-1 text-xs font-semibold text-blue-600 hover:text-blue-700"
              >
                Tất cả <ArrowRight size={13} />
              </Link>
            </div>

            <div className="flex-1 space-y-3.5">
              {stats?.recentActivities?.length > 0 ? (
                stats.recentActivities.map((item) => (
                  <div
                    key={item.id}
                    className="flex items-center gap-3 p-3 rounded-xl bg-slate-50/80 border border-slate-100"
                  >
                    <div
                      className={`w-9 h-9 rounded-xl flex items-center justify-center shrink-0 ${
                        item.type === "in"
                          ? "bg-blue-100 text-blue-700"
                          : "bg-orange-100 text-orange-700"
                      }`}
                    >
                      {item.type === "in" ? (
                        <ArrowDownLeft size={18} />
                      ) : (
                        <ArrowUpRight size={18} />
                      )}
                    </div>
                    <div className="min-w-0 flex-1">
                      <p className="text-sm font-semibold text-slate-900 truncate">
                        {item.productName}
                      </p>
                      <p className="text-xs text-slate-500">
                        {item.type === "in" ? "Nhập" : "Xuất"} • {item.timeLabel}
                      </p>
                    </div>
                    <span
                      className={`text-sm font-bold tabular-nums shrink-0 ${
                        item.type === "in" ? "text-blue-700" : "text-orange-600"
                      }`}
                    >
                      {item.type === "in" ? "+" : "-"}
                      {item.quantity}
                    </span>
                  </div>
                ))
              ) : (
                <div className="py-12 text-center text-sm text-slate-400">
                  Chưa có giao dịch nhập xuất nào.
                </div>
              )}
            </div>
          </div>
        </div>

        {/* Current Stock Snapshot */}
        <div className="bg-white p-6 rounded-2xl border border-slate-200 shadow-sm">
          <div className="flex items-center justify-between gap-4 mb-5">
            <div>
              <h3 className="text-base font-bold text-slate-900">
                Tình trạng tồn kho nổi bật
              </h3>
              <p className="text-xs text-slate-500 mt-0.5">
                So sánh số lượng hiện tại với định mức tồn tối thiểu
              </p>
            </div>
            <Link
              to="/products"
              className="inline-flex items-center gap-1 text-xs font-semibold text-blue-600 hover:text-blue-700"
            >
              Xem toàn bộ kho <ArrowRight size={13} />
            </Link>
          </div>

          <div className="overflow-x-auto">
            <table className="w-full text-left border-collapse min-w-[640px]">
              <thead>
                <tr className="border-b border-slate-200 text-xs font-semibold text-slate-500">
                  <th className="py-3 pr-4">Sản phẩm</th>
                  <th className="py-3 px-4">Danh mục</th>
                  <th className="py-3 px-4 w-48">Mức độ an toàn</th>
                  <th className="py-3 px-4 text-right">Tồn kho</th>
                  <th className="py-3 pl-4 text-right">Tối thiểu</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 text-sm">
                {stats?.inventory?.length > 0 ? (
                  stats.inventory.slice(0, 10).map((item) => {
                    const isLow =
                      Boolean(item.isLowStock) ||
                      Number(item.stock) < Number(item.minStock);
                    const ratio = Math.min(
                      100,
                      Math.round(
                        (Number(item.stock || 0) /
                          Math.max(1, Number(item.minStock || 1) * 2)) *
                          100
                      )
                    );
                    return (
                      <tr
                        key={item.id}
                        className={`hover:bg-slate-50/80 transition-colors ${
                          isLow ? "bg-amber-50/40" : ""
                        }`}
                      >
                        <td className="py-3.5 pr-4 font-semibold text-slate-900">
                          {item.name}
                        </td>
                        <td className="py-3.5 px-4">
                          <span className="inline-flex px-2.5 py-1 rounded-full text-xs font-medium bg-slate-100 text-slate-600">
                            {item.category}
                          </span>
                        </td>
                        <td className="py-3.5 px-4">
                          <div className="w-full h-2 bg-slate-100 rounded-full overflow-hidden">
                            <div
                              className={`h-full rounded-full ${
                                item.stock === 0
                                  ? "bg-red-500"
                                  : isLow
                                    ? "bg-amber-500"
                                    : "bg-emerald-500"
                              }`}
                              style={{ width: `${ratio}%` }}
                            />
                          </div>
                        </td>
                        <td
                          className={`py-3.5 px-4 text-right font-bold tabular-nums ${
                            isLow ? "text-red-600" : "text-slate-900"
                          }`}
                        >
                          {Number(item.stock || 0).toLocaleString("vi-VN")}
                        </td>
                        <td className="py-3.5 pl-4 text-right text-slate-500 tabular-nums">
                          {Number(item.minStock || 0).toLocaleString("vi-VN")}
                        </td>
                      </tr>
                    );
                  })
                ) : (
                  <tr>
                    <td
                      colSpan={5}
                      className="py-10 text-center text-sm text-slate-400"
                    >
                      Chưa có dữ liệu tồn kho
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </PageWrapper>
  );
}
