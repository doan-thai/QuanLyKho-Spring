import React, { useState, useMemo } from "react";
import { Loader2, Search, PlusCircle } from "lucide-react";
import { toast } from "sonner";

export default function AddStockOutItemForm({
  products = [],
  isLoading,
  onAdd,
  onClose,
}) {
  const [searchTerm, setSearchTerm] = useState("");
  const [selectedProduct, setSelectedProduct] = useState(null);
  const [quantity, setQuantity] = useState("1");
  const [exportPrice, setExportPrice] = useState("0");

  const filteredProducts = useMemo(() => {
    if (!Array.isArray(products)) return [];
    const keyword = searchTerm.trim().toLowerCase();

    return products.filter(
      (product) =>
        product.name?.toLowerCase().includes(keyword) ||
        String(product.id || "").includes(keyword)
    );
  }, [searchTerm, products]);

  const handleSelectProduct = (product) => {
    if ((product.stock || 0) === 0) return;
    setSelectedProduct(product);
    setQuantity("1");
    setExportPrice("0");
  };

  const parsedQty = Math.max(1, Number.parseInt(quantity, 10) || 1);
  const parsedPrice = Math.max(0, Number.parseInt(exportPrice, 10) || 0);

  const handleSubmit = (e) => {
    e.preventDefault();
    if (!selectedProduct) return;

    if (parsedQty > selectedProduct.stock) {
      toast.warning(
        `Số lượng xuất (${parsedQty}) vượt quá tồn kho hiện tại (${selectedProduct.stock}).`
      );
      return;
    }

    onAdd({
      productId: selectedProduct.id,
      sku: `SP-${selectedProduct.id}`,
      name: selectedProduct.name,
      category: selectedProduct.category,
      currentStock: selectedProduct.stock ?? 0,
      quantity: parsedQty,
      exportPrice: parsedPrice,
    });
  };

  return (
    <form onSubmit={handleSubmit} className="space-y-5">
      <div className="space-y-2">
        <label className="block text-xs font-semibold text-slate-600">
          Sản phẩm trong kho
        </label>
        <div className="relative">
          <Search
            size={16}
            className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
          />
          <input
            type="text"
            placeholder="Gõ tên hoặc mã sản phẩm để tìm..."
            value={searchTerm}
            onChange={(e) => setSearchTerm(e.target.value)}
            className="w-full h-10 pl-9 pr-3.5 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-800 outline-none focus:bg-white focus:border-blue-600"
          />
        </div>

        <div className="h-52 overflow-y-auto space-y-1.5 p-2 rounded-xl border border-slate-200 bg-slate-50/40">
          {isLoading ? (
            <div className="h-full flex items-center justify-center text-slate-400">
              <Loader2 size={24} className="animate-spin text-blue-600" />
            </div>
          ) : filteredProducts.length === 0 ? (
            <div className="h-full flex items-center justify-center text-slate-400 text-xs font-medium">
              Không có sản phẩm phù hợp
            </div>
          ) : (
            filteredProducts.map((product) => {
              const outOfStock = (product.stock || 0) === 0;
              return (
                <button
                  type="button"
                  key={product.id}
                  disabled={outOfStock}
                  onClick={() => handleSelectProduct(product)}
                  className={`w-full p-3 rounded-xl border text-left transition-colors flex items-center justify-between gap-3 ${
                    outOfStock
                      ? "opacity-50 cursor-not-allowed bg-slate-100 border-slate-200"
                      : selectedProduct?.id === product.id
                        ? "bg-blue-50/80 border-blue-600 shadow-sm"
                        : "bg-white border-slate-200/80 hover:bg-slate-50"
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
                  <div className="text-right shrink-0">
                    <p className="text-[11px] text-slate-400">Tồn kho</p>
                    <p
                      className={`font-bold text-sm tabular-nums ${
                        outOfStock ? "text-red-500" : "text-blue-700"
                      }`}
                    >
                      {product.stock ?? 0}
                    </p>
                  </div>
                </button>
              );
            })
          )}
        </div>
      </div>

      {selectedProduct && (
        <div className="pt-3 border-t border-slate-100 space-y-3">
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div className="space-y-1.5">
              <label className="block text-xs font-semibold text-slate-600">
                Số lượng xuất (tối đa {selectedProduct.stock})
              </label>
              <input
                type="number"
                min="1"
                max={selectedProduct.stock}
                value={quantity}
                onChange={(e) => setQuantity(e.target.value)}
                className="w-full h-10 px-3.5 bg-slate-50 border border-slate-200 rounded-xl text-sm font-semibold text-slate-900 outline-none focus:bg-white focus:border-blue-600"
              />
            </div>
            <div className="space-y-1.5">
              <label className="block text-xs font-semibold text-slate-600">
                Đơn giá xuất (đ)
              </label>
              <input
                type="number"
                min="0"
                value={exportPrice}
                onChange={(e) => setExportPrice(e.target.value)}
                className="w-full h-10 px-3.5 bg-slate-50 border border-slate-200 rounded-xl text-sm font-semibold text-slate-900 outline-none focus:bg-white focus:border-blue-600"
              />
            </div>
            <div className="bg-slate-50 px-3.5 py-2.5 rounded-xl border border-slate-200 flex flex-col justify-center">
              <p className="text-[11px] font-medium text-slate-500">
                Thành tiền
              </p>
              <p className="text-base font-bold text-blue-700 tabular-nums">
                {(parsedQty * parsedPrice).toLocaleString("vi-VN")} đ
              </p>
            </div>
          </div>
        </div>
      )}

      <div className="flex items-center justify-end gap-2.5 pt-3 border-t border-slate-100">
        <button
          type="button"
          onClick={onClose}
          className="px-4 h-10 rounded-xl text-sm font-semibold text-slate-600 hover:bg-slate-100"
        >
          Hủy
        </button>
        <button
          type="submit"
          disabled={!selectedProduct}
          className="inline-flex items-center gap-2 bg-blue-600 hover:bg-blue-700 text-white px-5 h-10 rounded-xl text-sm font-semibold shadow-sm disabled:opacity-50"
        >
          <PlusCircle size={15} />
          Đưa vào phiếu xuất
        </button>
      </div>
    </form>
  );
}
