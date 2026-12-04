import React, { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Check, RotateCcw, Loader2 } from "lucide-react";
import { supplierService } from "../../services/supplierService";

const formatCityLabel = (value) => {
  const normalized = String(value || "").trim().toLowerCase();
  if (normalized === "ha noi") return "Hà Nội";
  if (normalized === "da nang") return "Đà Nẵng";
  if (normalized === "tp hcm") return "TP HCM";
  return value;
};

export default function SupplierFilterForm({
  onApply,
  onReset,
  onClose,
  initialFilters,
}) {
  const [filters, setFilters] = useState(
    initialFilters || {
      categories: [],
      status: "Tất cả",
      region: "Tất cả",
    }
  );

  const { data: dbCategories = [], isLoading } = useQuery({
    queryKey: ["supplier-categories"],
    queryFn: async () => await supplierService.getCategories(),
  });

  const allCategories =
    dbCategories.length > 0 ? dbCategories : ["Ha Noi", "TP HCM", "Da Nang"];

  const statuses = ["Tất cả", "Đang hợp tác", "Tạm dừng"];
  const regions = [
    { value: "Tất cả", label: "Tất cả khu vực" },
    { value: "Ha Noi", label: "Hà Nội" },
    { value: "TP HCM", label: "TP HCM" },
    { value: "Da Nang", label: "Đà Nẵng" },
  ];

  const toggleCategory = (cat) => {
    setFilters((prev) => ({
      ...prev,
      categories: prev.categories.includes(cat)
        ? prev.categories.filter((c) => c !== cat)
        : [...prev.categories, cat],
    }));
  };

  return (
    <div className="space-y-6">
      <div className="space-y-2.5">
        <label className="text-xs font-semibold text-slate-600 flex items-center gap-2">
          Tỉnh / Thành phố
          {isLoading && (
            <Loader2 size={13} className="animate-spin text-blue-600" />
          )}
        </label>
        <div className="flex flex-wrap gap-2">
          {allCategories.map((cat) => (
            <button
              key={cat}
              type="button"
              onClick={() => toggleCategory(cat)}
              className={`px-3.5 py-2 rounded-xl text-xs font-semibold border transition-colors ${
                filters.categories.includes(cat)
                  ? "bg-blue-600 border-blue-600 text-white shadow-sm"
                  : "bg-white border-slate-200 text-slate-600 hover:bg-slate-50"
              }`}
            >
              {formatCityLabel(cat)}
            </button>
          ))}
        </div>
      </div>

      <div className="space-y-2.5">
        <label className="block text-xs font-semibold text-slate-600">
          Trạng thái hợp tác
        </label>
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
          {statuses.map((s) => (
            <button
              key={s}
              type="button"
              onClick={() => setFilters({ ...filters, status: s })}
              className={`flex items-center justify-between px-3.5 py-2.5 rounded-xl border text-xs font-semibold transition-colors ${
                filters.status === s
                  ? "border-blue-600 bg-blue-50 text-blue-700"
                  : "border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
              }`}
            >
              <span>{s}</span>
              {filters.status === s && <Check size={14} />}
            </button>
          ))}
        </div>
      </div>

      <div className="space-y-2">
        <label className="block text-xs font-semibold text-slate-600">
          Khu vực trụ sở
        </label>
        <select
          value={filters.region}
          onChange={(e) => setFilters({ ...filters, region: e.target.value })}
          className="w-full h-10 px-3.5 bg-slate-50 border border-slate-200 rounded-xl outline-none text-sm font-medium text-slate-900 focus:bg-white focus:border-blue-600"
        >
          {regions.map((r) => (
            <option key={r.value} value={r.value}>
              {r.label}
            </option>
          ))}
        </select>
      </div>

      <div className="pt-4 border-t border-slate-100 flex items-center gap-3">
        <button
          type="button"
          onClick={() => {
            onReset();
            onClose();
          }}
          className="flex-1 h-10 inline-flex items-center justify-center gap-2 text-sm font-semibold text-slate-600 hover:bg-slate-100 rounded-xl transition-colors"
        >
          <RotateCcw size={15} /> Đặt lại
        </button>
        <button
          type="button"
          onClick={() => onApply(filters)}
          className="flex-[2] h-10 bg-blue-600 hover:bg-blue-700 text-white rounded-xl text-sm font-semibold shadow-sm transition-colors"
        >
          Áp dụng lọc
        </button>
      </div>
    </div>
  );
}
