import React, { useMemo, useState } from "react";
import { Loader2, Search } from "lucide-react";

export default function AddStockItemForm({
  products = [],
  isLoading,
  onAdd,
  onClose,
}) {
  const [searchTerm, setSearchTerm] = useState("");
  const [selectedProduct, setSelectedProduct] = useState(null);
  const [quantity, setQuantity] = useState("1");
  const [importPrice, setImportPrice] = useState("0");

  const filteredProducts = useMemo(() => {
    if (!Array.isArray(products)) return [];
    const keyword = searchTerm.trim().toLowerCase();
    return products.filter(
      (product) =>
        product.name?.toLowerCase().includes(keyword) ||
        String(product.id || "").includes(keyword)
    );
  }, [products, searchTerm]);

  const handleSubmit = (e) => {
    e.preventDefault();
    if (!selectedProduct) return;

    const parsedQty = Math.max(1, Number.parseInt(quantity, 10) || 1);
    const parsedPrice = Math.max(0, Number.parseInt(importPrice, 10) || 0);

    onAdd({
      productId: selectedProduct.id,
      sku: `SP-${selectedProduct.id}`,
      name: selectedProduct.name,
      category: selectedProduct.category,
      quantity: parsedQty,
      importPrice: parsedPrice,
    });
  };

  return (
    <form onSubmit={handleSubmit} className="space-y-5">
      <div className="space-y-1.5">
        <label className="block text-xs font-semibold text-slate-600">
          Tìm sản phẩm trong kho
        </label>
        <div className="relative">
          <Search
            size={16}
            className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
          />
          <input
            type="text"
            value={searchTerm}
            onChange={(e) => setSearchTerm(e.target.value)}
            placeholder="Nhập tên hoặc mã sản phẩm..."
            className="w-full h-10 pl-9 pr-3.5 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:bg-white focus:border-blue-600"
          />
        </div>
      </div>

      <div className="h-56 overflow-y-auto border border-slate-200 rounded-xl p-2 space-y-1.5 bg-slate-50/40">
        {isLoading ? (
          <div className="h-full flex items-center justify-center text-slate-400">
            <Loader2 size={24} className="animate-spin text-blue-600" />
          </div>
        ) : filteredProducts.length === 0 ? (
          <div className="h-full flex items-center justify-center text-slate-400 text-xs font-medium">
            Không có sản phẩm phù hợp
          </div>
        ) : (
          filteredProducts.map((product) => (
            <button
              type="button"
              key={product.id}
              onClick={() => setSelectedProduct(product)}
              className={`w-full p-3 rounded-xl border text-left transition-colors flex items-center justify-between gap-3 ${
                selectedProduct?.id === product.id
                  ? "border-blue-600 bg-blue-50/80 shadow-sm"
                  : "border-slate-200/80 bg-white hover:bg-slate-50"
              }`}
            >
              <div className="min-w-0">
                <p className="font-semibold text-sm text-slate-900 truncate">
                  {product.name}
                </p>
                <p className="text-xs text-slate-500 mt-0.5">
                  SP-{product.id} • {product.category}
                </p>
              </div>
              <span className="text-xs font-semibold text-slate-500 tabular-nums shrink-0">
                Tồn: {product.stock ?? 0}
              </span>
            </button>
          ))
        )}
      </div>

      {selectedProduct && (
        <div className="grid grid-cols-2 gap-3.5 pt-2 border-t border-slate-100">
          <div className="space-y-1.5">
            <label className="block text-xs font-semibold text-slate-600">
              Số lượng nhập
            </label>
            <input
              type="number"
              min="1"
              value={quantity}
              onChange={(e) => setQuantity(e.target.value)}
              className="w-full h-10 px-3.5 bg-slate-50 border border-slate-200 rounded-xl text-sm font-semibold text-slate-900 outline-none focus:bg-white focus:border-blue-600"
            />
          </div>
          <div className="space-y-1.5">
            <label className="block text-xs font-semibold text-slate-600">
              Đơn giá nhập (đ)
            </label>
            <input
              type="number"
              min="0"
              value={importPrice}
              onChange={(e) => setImportPrice(e.target.value)}
              className="w-full h-10 px-3.5 bg-slate-50 border border-slate-200 rounded-xl text-sm font-semibold text-slate-900 outline-none focus:bg-white focus:border-blue-600"
            />
          </div>
        </div>
      )}

      <div className="flex items-center justify-end gap-2.5 pt-3 border-t border-slate-100">
        <button
          onClick={onClose}
          type="button"
          className="px-4 h-10 rounded-xl text-sm font-semibold text-slate-600 hover:bg-slate-100"
        >
          Hủy
        </button>
        <button
          type="submit"
          disabled={!selectedProduct}
          className="px-5 h-10 bg-blue-600 hover:bg-blue-700 text-white rounded-xl font-semibold text-sm shadow-sm disabled:opacity-50"
        >
          Đưa vào phiếu
        </button>
      </div>
    </form>
  );
}
