import React, { useState } from "react";
import { Check, RotateCcw } from "lucide-react";

const defaultFilters = {
  category: "Tất cả",
  categoryQuery: "",
  status: "Tất cả",
  minStock: "",
};

const fixedCategoryOptions = ["Tất cả", "Điện tử", "Gia dụng", "Thực phẩm"];

export default function ProductFilterForm({
  onApply,
  onReset,
  initialFilters,
}) {
  const [filters, setFilters] = useState({
    ...defaultFilters,
    ...(initialFilters || {}),
  });

  const statuses = ["Tất cả", "Còn hàng", "Sắp hết", "Hết hàng"];

  const handleReset = () => {
    setFilters({ ...defaultFilters });
    onReset?.();
  };

  const handleApply = () => {
    onApply({
      ...filters,
      category: filters.category || "Tất cả",
      categoryQuery: (filters.categoryQuery || "").trim(),
    });
  };

  return (
    <div className="space-y-6">
      <div className="space-y-2.5">
        <label className="block text-xs font-semibold text-slate-600">
          Danh mục hàng hóa
        </label>
        <div className="flex flex-wrap gap-2">
          {fixedCategoryOptions.map((cat) => (
            <button
              key={cat}
              type="button"
              onClick={() => setFilters({ ...filters, category: cat })}
              className={`px-3.5 py-2 rounded-xl text-xs font-semibold transition-colors ${
                filters.category === cat
                  ? "bg-blue-600 text-white shadow-sm"
                  : "bg-slate-100 text-slate-600 hover:bg-slate-200"
              }`}
            >
              {cat}
            </button>
          ))}
        </div>

        <input
          type="text"
          placeholder="Hoặc gõ từ khóa danh mục (ví dụ: thực phẩm)..."
          value={filters.categoryQuery || ""}
          onChange={(e) =>
            setFilters({ ...filters, categoryQuery: e.target.value })
          }
          className="w-full h-10 px-3.5 bg-slate-50 border border-slate-200 rounded-xl focus:bg-white focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 outline-none text-sm text-slate-900 transition-colors"
        />
      </div>

      <div className="space-y-2.5">
        <label className="block text-xs font-semibold text-slate-600">
          Trạng thái tồn kho
        </label>
        <div className="grid grid-cols-2 gap-2.5">
          {statuses.map((status) => (
            <button
              key={status}
              type="button"
              onClick={() => setFilters({ ...filters, status })}
              className={`flex items-center justify-between px-4 py-3 rounded-xl border text-sm font-semibold transition-colors ${
                filters.status === status
                  ? "border-blue-600 bg-blue-50 text-blue-700"
                  : "border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
              }`}
            >
              <span>{status}</span>
              {filters.status === status && <Check size={16} />}
            </button>
          ))}
        </div>
      </div>

      <div className="space-y-2">
        <label className="block text-xs font-semibold text-slate-600">
          Tồn kho tối thiểu từ
        </label>
        <input
          type="number"
          min="0"
          placeholder="Nhập số lượng..."
          value={filters.minStock}
          onChange={(e) => setFilters({ ...filters, minStock: e.target.value })}
          className="w-full h-10 px-3.5 bg-slate-50 border border-slate-200 rounded-xl focus:bg-white focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 outline-none text-sm text-slate-900 transition-colors"
        />
      </div>

      <div className="pt-4 border-t border-slate-100 flex items-center gap-3">
        <button
          type="button"
          onClick={handleReset}
          className="flex-1 h-10 inline-flex items-center justify-center gap-2 text-sm font-semibold text-slate-600 hover:bg-slate-100 rounded-xl transition-colors"
        >
          <RotateCcw size={15} /> Đặt lại
        </button>
        <button
          type="button"
          onClick={handleApply}
          className="flex-[2] h-10 bg-blue-600 hover:bg-blue-700 text-white rounded-xl text-sm font-semibold shadow-sm transition-colors"
        >
          Áp dụng bộ lọc
        </button>
      </div>
    </div>
  );
}
