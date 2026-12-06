import React, { useMemo, useRef, useState } from "react";
import {
  keepPreviousData,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import {
  AlertCircle,
  Boxes,
  ChevronLeft,
  ChevronRight,
  Filter,
  Loader2,
  PackageOpen,
  Pencil,
  Plus,
  RefreshCw,
  Search,
  Trash2,
  UploadCloud,
  X,
} from "lucide-react";
import { toast } from "sonner";
import PageWrapper from "../../components/layout/PageWrapper";
import Modal from "../../components/ui/Modal";
import CreatableCombobox from "../../components/ui/CreatableCombobox";
import { TableRowsSkeleton } from "../../components/ui/Skeleton";
import ProductFilterForm from "./ProductFilterForm";
import { productService } from "../../services/productService";
import useAuthStore from "../../lib/authStore";
import { extractApiErrorMessage } from "../../lib/errorUtils";
import { useDebouncedValue } from "../../hooks/useDebouncedValue";

const defaultFilters = {
  category: "Tất cả",
  categoryQuery: "",
  status: "Tất cả",
  minStock: "",
};

const normalizeText = (value) =>
  String(value || "")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .trim()
    .toLowerCase();

const defaultForm = {
  name: "",
  category: "",
  unit: "",
  stock: 0,
  minStock: 10,
  imageUrl: "",
};

const PAGE_SIZE = 10;
const MAX_UPLOAD_BYTES = 5 * 1024 * 1024;

const DEFAULT_PRODUCT_CATEGORIES = [
  "Điện tử",
  "Gia dụng",
  "Thực phẩm",
  "Đồ uống",
  "Văn phòng phẩm",
  "Thiết bị mạng",
  "Phụ kiện",
  "Hóa mỹ phẩm",
  "Hàng tiêu dùng",
  "Vật tư kho",
];

const DEFAULT_PRODUCT_UNITS = [
  "Cái",
  "Chiếc",
  "Hộp",
  "Thùng",
  "Chai",
  "Lon",
  "Gói",
  "Túi",
  "Kg",
  "Gram",
  "Lít",
  "Bộ",
  "Cuộn",
  "Quyển",
  "Lốc",
];

const mergeDistinctOptions = (defaults, dynamicList) => {
  const map = new Map();
  for (const item of defaults) {
    const val = typeof item === "string" ? item.trim() : "";
    if (val && !map.has(val.toLowerCase())) {
      map.set(val.toLowerCase(), val);
    }
  }
  if (Array.isArray(dynamicList)) {
    for (const item of dynamicList) {
      const val = typeof item === "string" ? item.trim() : "";
      if (val && !map.has(val.toLowerCase())) {
        map.set(val.toLowerCase(), val);
      }
    }
  }
  return Array.from(map.values()).sort((a, b) => a.localeCompare(b, "vi"));
};

export default function ProductList() {
  const queryClient = useQueryClient();
  const role = useAuthStore((state) => state.role);
  const canManageProducts = role === "Admin" || role === "ThuKho";

  const [isFilterModalOpen, setIsFilterModalOpen] = useState(false);
  const [isProductModalOpen, setIsProductModalOpen] = useState(false);
  const [searchName, setSearchName] = useState("");
  const [searchProductId, setSearchProductId] = useState("");
  const [editingProduct, setEditingProduct] = useState(null);
  const [productForm, setProductForm] = useState(defaultForm);
  const [activeFilters, setActiveFilters] = useState(() => ({
    ...defaultFilters,
  }));
  const [deleteCandidate, setDeleteCandidate] = useState(null);
  const [pendingUpdate, setPendingUpdate] = useState(null);
  const [currentPage, setCurrentPage] = useState(1);
  const [isUploading, setIsUploading] = useState(false);
  const [imagePreview, setImagePreview] = useState(null);
  const [previewError, setPreviewError] = useState(false);
  const [brokenImages, setBrokenImages] = useState(() => new Set());
  const fileInputRef = useRef(null);
  const localObjectUrlRef = useRef(null);

  const debouncedSearchName = useDebouncedValue(searchName, 300);

  const hasClientOnlyFilter = Boolean(
    searchProductId.trim() ||
      activeFilters.categoryQuery.trim() ||
      activeFilters.status !== "Tất cả" ||
      activeFilters.minStock !== ""
  );

  const { data: queryResult, isLoading, isFetching, isError, refetch } = useQuery({
    queryKey: [
      "products",
      hasClientOnlyFilter ? "all" : currentPage,
      debouncedSearchName.trim(),
      activeFilters.category,
      hasClientOnlyFilter,
    ],
    placeholderData: keepPreviousData,
    queryFn: async () => {
      const params = {
        pageNumber: hasClientOnlyFilter ? 1 : currentPage,
        pageSize: hasClientOnlyFilter ? 500 : PAGE_SIZE,
      };
      if (debouncedSearchName.trim()) {
        params.searchName = debouncedSearchName.trim();
      }
      if (activeFilters.category && activeFilters.category !== "Tất cả") {
        params.category = activeFilters.category;
      }
      const response = await productService.getAll(params);
      return (
        response?.data || {
          data: [],
          totalRecords: 0,
          pageNumber: 1,
          pageSize: PAGE_SIZE,
          totalPages: 1,
        }
      );
    },
  });

  const { data: productOptions = { categories: [], units: [] } } = useQuery({
    queryKey: ["product-options"],
    queryFn: async () => {
      const response = await productService.getOptions();
      return response?.data || { categories: [], units: [] };
    },
  });

  const categoryOptions = useMemo(
    () =>
      mergeDistinctOptions(
        DEFAULT_PRODUCT_CATEGORIES,
        productOptions?.categories
      ),
    [productOptions?.categories]
  );

  const unitOptions = useMemo(
    () => mergeDistinctOptions(DEFAULT_PRODUCT_UNITS, productOptions?.units),
    [productOptions?.units]
  );

  const rawProducts = useMemo(
    () => (Array.isArray(queryResult?.data) ? queryResult.data : []),
    [queryResult]
  );

  const filteredProducts = useMemo(() => {
    if (!hasClientOnlyFilter) return rawProducts;

    const lowerProductId = searchProductId.trim().toLowerCase();
    const normalizedCategoryQuery = normalizeText(activeFilters.categoryQuery);
    const parsedMinStock = Number.parseInt(activeFilters.minStock, 10);
    const hasValidMinStock =
      activeFilters.minStock !== "" && !Number.isNaN(parsedMinStock);

    return rawProducts.filter((product) => {
      const matchesProductId =
        lowerProductId === "" ||
        String(product.id || "").toLowerCase().includes(lowerProductId);

      const normalizedProductCategory = normalizeText(product.category);
      const matchesCategoryQuery =
        normalizedCategoryQuery === "" ||
        normalizedProductCategory.includes(normalizedCategoryQuery);

      let matchesStatus = true;
      if (activeFilters.status === "Hết hàng") {
        matchesStatus = product.stock === 0;
      } else if (activeFilters.status === "Sắp hết") {
        matchesStatus = product.stock > 0 && product.stock < product.minStock;
      } else if (activeFilters.status === "Còn hàng") {
        matchesStatus = product.stock >= product.minStock;
      }

      const matchesMinStock =
        !hasValidMinStock || Number(product.stock || 0) >= parsedMinStock;

      return (
        matchesProductId &&
        matchesCategoryQuery &&
        matchesStatus &&
        matchesMinStock
      );
    });
  }, [rawProducts, hasClientOnlyFilter, searchProductId, activeFilters]);

  const totalRecords = hasClientOnlyFilter
    ? filteredProducts.length
    : Number(queryResult?.totalRecords ?? rawProducts.length);
  const totalPages = hasClientOnlyFilter
    ? Math.max(1, Math.ceil(filteredProducts.length / PAGE_SIZE))
    : Math.max(1, Number(queryResult?.totalPages ?? 1));
  const safePage = Math.min(currentPage, totalPages);
  const pagedProducts = hasClientOnlyFilter
    ? filteredProducts.slice((safePage - 1) * PAGE_SIZE, safePage * PAGE_SIZE)
    : rawProducts;

  const revokeLocalObjectUrl = () => {
    if (localObjectUrlRef.current) {
      URL.revokeObjectURL(localObjectUrlRef.current);
      localObjectUrlRef.current = null;
    }
  };

  const closeProductModal = () => {
    revokeLocalObjectUrl();
    setIsProductModalOpen(false);
    setEditingProduct(null);
    setProductForm(defaultForm);
    setPendingUpdate(null);
    setImagePreview(null);
    setPreviewError(false);
  };

  const createMutation = useMutation({
    mutationFn: (payload) => productService.create(payload),
    onSuccess: () => {
      toast.success("Thêm sản phẩm thành công");
      closeProductModal();
      queryClient.invalidateQueries({ queryKey: ["products"] });
      queryClient.invalidateQueries({ queryKey: ["product-options"] });
      queryClient.invalidateQueries({ queryKey: ["dashboard-stats"] });
    },
    onError: (error) =>
      toast.error(extractApiErrorMessage(error, "Không thể thêm sản phẩm")),
  });

  const updateMutation = useMutation({
    mutationFn: ({ id, payload }) => productService.update(id, payload),
    onSuccess: () => {
      toast.success("Cập nhật sản phẩm thành công");
      closeProductModal();
      queryClient.invalidateQueries({ queryKey: ["products"] });
      queryClient.invalidateQueries({ queryKey: ["product-options"] });
      queryClient.invalidateQueries({ queryKey: ["dashboard-stats"] });
    },
    onError: (error) =>
      toast.error(extractApiErrorMessage(error, "Không thể cập nhật sản phẩm")),
  });

  const deleteMutation = useMutation({
    mutationFn: (id) => productService.delete(id),
    onSuccess: () => {
      toast.success("Đã xóa sản phẩm");
      queryClient.invalidateQueries({ queryKey: ["products"] });
      queryClient.invalidateQueries({ queryKey: ["dashboard-stats"] });
    },
    onError: (error) =>
      toast.error(extractApiErrorMessage(error, "Không thể xóa sản phẩm")),
  });

  const openCreateModal = () => {
    if (!canManageProducts) {
      toast.warning("Bạn không có quyền thêm sản phẩm");
      return;
    }
    revokeLocalObjectUrl();
    setEditingProduct(null);
    setProductForm(defaultForm);
    setImagePreview(null);
    setPreviewError(false);
    setIsProductModalOpen(true);
  };

  const openEditModal = (product) => {
    if (!canManageProducts) {
      toast.warning("Bạn không có quyền chỉnh sửa sản phẩm");
      return;
    }
    revokeLocalObjectUrl();
    setEditingProduct(product);
    setProductForm({
      name: product.name || "",
      category: product.category || "",
      unit: product.unit || "",
      stock: Number(product.stock || 0),
      minStock: Number(product.minStock || 0),
      imageUrl: product.imageUrl || "",
    });
    setImagePreview(product.imageUrl || null);
    setPreviewError(false);
    setIsProductModalOpen(true);
  };

  const handleImageUpload = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;

    const allowed = ["image/jpeg", "image/png", "image/webp"];
    if (!allowed.includes(file.type)) {
      toast.error("Chỉ hỗ trợ ảnh JPG, PNG hoặc WEBP");
      return;
    }

    if (file.size > MAX_UPLOAD_BYTES) {
      toast.error("Kích thước ảnh không được vượt quá 5MB");
      return;
    }

    revokeLocalObjectUrl();
    const localUrl = URL.createObjectURL(file);
    localObjectUrlRef.current = localUrl;
    setPreviewError(false);
    setImagePreview(localUrl);

    try {
      setIsUploading(true);
      const response = await productService.uploadImage(file);
      const uploadedUrl =
        response?.data?.url || response?.data?.imageUrl || response?.data;
      if (uploadedUrl) {
        revokeLocalObjectUrl();
        setProductForm((prev) => ({ ...prev, imageUrl: String(uploadedUrl) }));
        setImagePreview(String(uploadedUrl));
        setPreviewError(false);
        toast.success("Tải ảnh lên thành công");
      } else {
        toast.warning("Upload hoàn tất nhưng chưa nhận được đường dẫn ảnh");
      }
    } catch (error) {
      toast.error(extractApiErrorMessage(error, "Không thể tải ảnh lên"));
      setImagePreview(productForm.imageUrl || null);
    } finally {
      setIsUploading(false);
      if (fileInputRef.current) fileInputRef.current.value = "";
    }
  };

  const handleSubmitProduct = (event) => {
    event.preventDefault();
    if (!canManageProducts) return;

    if (
      !productForm.name.trim() ||
      !productForm.category.trim() ||
      !productForm.unit.trim()
    ) {
      toast.warning("Tên, danh mục và đơn vị tính là bắt buộc");
      return;
    }

    const payload = {
      id: editingProduct?.id || 0,
      name: productForm.name.trim(),
      category: productForm.category.trim(),
      unit: productForm.unit.trim(),
      stock: Math.max(0, Number.parseInt(String(productForm.stock), 10) || 0),
      minStock: Math.max(
        0,
        Number.parseInt(String(productForm.minStock), 10) || 0
      ),
      imageUrl: productForm.imageUrl?.trim() || null,
    };

    if (editingProduct) {
      setPendingUpdate({
        id: editingProduct.id,
        name: payload.name,
        payload,
      });
      setIsProductModalOpen(false);
      return;
    }

    createMutation.mutate(payload);
  };

  const hasActiveFilters =
    activeFilters.category !== "Tất cả" ||
    activeFilters.categoryQuery !== "" ||
    activeFilters.status !== "Tất cả" ||
    activeFilters.minStock !== "";

  const isSaving = createMutation.isPending || updateMutation.isPending;
  const tableColumnCount = canManageProducts ? 5 : 4;

  return (
    <PageWrapper>
      <div className="space-y-6">
        {/* Header */}
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
          <div>
            <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
              Danh sách sản phẩm
            </h2>
            <p className="text-sm text-slate-500 mt-1">
              Quản lý tồn kho, định mức cảnh báo và thông tin mặt hàng theo
              thời gian thực.
            </p>
          </div>
          {canManageProducts && (
            <button
              type="button"
              onClick={openCreateModal}
              className="inline-flex items-center justify-center gap-2 bg-blue-600 hover:bg-blue-700 text-white px-4 py-2.5 rounded-xl text-sm font-semibold shadow-sm shadow-blue-600/20 transition-colors self-start sm:self-auto"
            >
              <Plus size={17} /> Thêm sản phẩm
            </button>
          )}
        </div>

        {/* Summary Strip & Search Bar */}
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-stretch">
          <div className="lg:col-span-3 bg-white px-5 py-4 rounded-2xl border border-slate-200 shadow-sm flex items-center justify-between">
            <div>
              <p className="text-xs font-semibold text-slate-500">
                Tổng sản phẩm khớp
              </p>
              <p className="text-2xl font-bold text-slate-900 tabular-nums mt-0.5">
                {totalRecords}
              </p>
            </div>
            <div className="w-10 h-10 rounded-xl bg-blue-50 text-blue-600 flex items-center justify-center">
              <Boxes size={20} />
            </div>
          </div>

          <div className="lg:col-span-9 bg-white p-3 rounded-2xl border border-slate-200 shadow-sm flex flex-col sm:flex-row items-stretch sm:items-center gap-2.5">
            <div className="relative flex-1">
              <Search
                size={16}
                className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
              />
              <input
                type="text"
                placeholder="Tìm theo tên sản phẩm..."
                value={searchName}
                onChange={(e) => {
                  setSearchName(e.target.value);
                  setCurrentPage(1);
                }}
                className="w-full h-10 pl-9 pr-3 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-800 outline-none focus:bg-white focus:border-blue-600 transition-colors"
              />
            </div>

            <div className="relative sm:w-44">
              <span className="absolute left-3 top-1/2 -translate-y-1/2 text-xs font-semibold text-slate-400">
                ID
              </span>
              <input
                type="text"
                placeholder="Mã SP..."
                value={searchProductId}
                onChange={(e) => {
                  setSearchProductId(e.target.value);
                  setCurrentPage(1);
                }}
                className="w-full h-10 pl-9 pr-3 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-800 outline-none focus:bg-white focus:border-blue-600 transition-colors"
              />
            </div>

            <button
              type="button"
              onClick={() => setIsFilterModalOpen(true)}
              className={`h-10 px-4 rounded-xl text-xs font-semibold inline-flex items-center justify-center gap-2 border transition-colors shrink-0 ${
                hasActiveFilters
                  ? "bg-blue-600 text-white border-blue-600"
                  : "bg-white text-slate-700 border-slate-200 hover:bg-slate-50"
              }`}
            >
              <Filter size={15} />
              Bộ lọc
            </button>
          </div>
        </div>

        {/* Table */}
        <div className="relative bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
          {isFetching && !isLoading && (
            <div className="absolute top-0 inset-x-0 h-0.5 bg-blue-600/80 animate-pulse z-10" />
          )}
          <div className="overflow-x-auto">
            <table className="w-full min-w-[760px] text-left border-collapse">
              <thead>
                <tr className="border-b border-slate-200 bg-slate-50/70 text-xs font-semibold text-slate-500">
                  <th className="px-6 py-3.5">Sản phẩm</th>
                  <th className="px-6 py-3.5 text-center">Tồn kho</th>
                  <th className="px-6 py-3.5 text-right">Mức tối thiểu</th>
                  <th className="px-6 py-3.5 text-center">Trạng thái</th>
                  {canManageProducts && (
                    <th className="px-6 py-3.5 text-right">Thao tác</th>
                  )}
                </tr>
              </thead>
              <tbody
                className={`divide-y divide-slate-100 text-sm transition-opacity duration-150 ${
                  isFetching && !isLoading ? "opacity-65" : "opacity-100"
                }`}
              >
                {isLoading ? (
                  <TableRowsSkeleton rows={6} columns={tableColumnCount} />
                ) : isError ? (
                  <tr>
                    <td
                      colSpan={tableColumnCount}
                      className="py-16 text-center text-red-600"
                    >
                      <AlertCircle className="mx-auto mb-2" size={28} />
                      <p className="text-sm font-medium mb-3">
                        Không thể kết nối đến Inventory Service.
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
                ) : pagedProducts.length === 0 ? (
                  <tr>
                    <td colSpan={tableColumnCount} className="py-16 text-center">
                      <PackageOpen
                        className="mx-auto text-slate-300 mb-2"
                        size={32}
                      />
                      <p className="text-sm font-medium text-slate-500">
                        Không có sản phẩm nào phù hợp điều kiện tìm kiếm.
                      </p>
                    </td>
                  </tr>
                ) : (
                  pagedProducts.map((product) => {
                    const showImage =
                      Boolean(product.imageUrl) &&
                      !brokenImages.has(product.id);
                    const isOut = Number(product.stock) === 0;
                    const isLow =
                      !isOut &&
                      Number(product.stock) < Number(product.minStock);

                    return (
                      <tr
                        key={product.id}
                        className="hover:bg-slate-50/80 transition-colors"
                      >
                        <td className="px-6 py-4">
                          <div className="flex items-center gap-3.5">
                            {showImage ? (
                              <img
                                src={product.imageUrl}
                                alt={product.name}
                                onError={() =>
                                  setBrokenImages((prev) =>
                                    new Set(prev).add(product.id)
                                  )
                                }
                                className="w-11 h-11 rounded-xl object-cover border border-slate-200 shrink-0 bg-slate-50"
                              />
                            ) : (
                              <div className="w-11 h-11 rounded-xl bg-blue-50 text-blue-700 font-bold text-sm flex items-center justify-center border border-blue-100 shrink-0">
                                {product.name?.charAt(0)?.toUpperCase() || "S"}
                              </div>
                            )}
                            <div className="min-w-0">
                              <p className="font-semibold text-slate-900 truncate">
                                {product.name}
                              </p>
                              <div className="flex items-center gap-2 mt-0.5 text-xs text-slate-500">
                                <span className="font-mono text-blue-700 font-medium">
                                  #{product.id}
                                </span>
                                <span>•</span>
                                <span>{product.category}</span>
                                <span>•</span>
                                <span>{product.unit}</span>
                              </div>
                            </div>
                          </div>
                        </td>
                        <td className="px-6 py-4 text-center font-bold tabular-nums text-slate-900">
                          {Number(product.stock || 0).toLocaleString("vi-VN")}
                        </td>
                        <td className="px-6 py-4 text-right font-mono tabular-nums text-slate-600">
                          {Number(product.minStock || 0).toLocaleString(
                            "vi-VN"
                          )}
                        </td>
                        <td className="px-6 py-4 text-center">
                          <span
                            className={`inline-flex px-2.5 py-1 rounded-full text-xs font-semibold ${
                              isOut
                                ? "bg-red-50 text-red-700"
                                : isLow
                                  ? "bg-amber-50 text-amber-700"
                                  : "bg-emerald-50 text-emerald-700"
                            }`}
                          >
                            {isOut
                              ? "Hết hàng"
                              : isLow
                                ? "Sắp hết"
                                : "Đủ hàng"}
                          </span>
                        </td>
                        {canManageProducts && (
                          <td className="px-6 py-4 text-right">
                            <div className="inline-flex items-center gap-1.5">
                              <button
                                type="button"
                                onClick={() => openEditModal(product)}
                                className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-slate-100 hover:bg-blue-50 text-slate-700 hover:text-blue-700 text-xs font-semibold transition-colors"
                              >
                                <Pencil size={13} /> Sửa
                              </button>
                              <button
                                type="button"
                                onClick={() =>
                                  setDeleteCandidate({
                                    id: product.id,
                                    name: product.name,
                                  })
                                }
                                className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-slate-100 hover:bg-red-50 text-slate-700 hover:text-red-700 text-xs font-semibold transition-colors"
                              >
                                <Trash2 size={13} /> Xóa
                              </button>
                            </div>
                          </td>
                        )}
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>

          {/* Pagination Footer */}
          <div className="px-6 py-4 border-t border-slate-100 bg-slate-50/50 flex flex-wrap items-center justify-between gap-4">
            <p className="text-xs text-slate-500">
              Hiển thị{" "}
              <span className="font-semibold text-slate-800">
                {pagedProducts.length}
              </span>{" "}
              /{" "}
              <span className="font-semibold text-slate-800">
                {totalRecords}
              </span>{" "}
              sản phẩm
              {totalPages > 1 && (
                <span>
                  {" "}
                  — Trang{" "}
                  <span className="font-semibold text-slate-800">
                    {safePage}
                  </span>{" "}
                  / {totalPages}
                </span>
              )}
            </p>

            <div className="flex items-center gap-1.5">
              <button
                type="button"
                onClick={() => refetch()}
                aria-label="Làm mới dữ liệu"
                className="p-2 rounded-lg border border-slate-200 bg-white hover:bg-slate-50 text-slate-600 transition-colors"
              >
                <RefreshCw size={15} />
              </button>

              {totalPages > 1 && (
                <>
                  <button
                    type="button"
                    onClick={() =>
                      setCurrentPage((p) => Math.max(1, p - 1))
                    }
                    disabled={safePage === 1}
                    className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg border border-slate-200 bg-white text-xs font-semibold text-slate-700 disabled:opacity-40 hover:bg-slate-50"
                  >
                    <ChevronLeft size={14} /> Trước
                  </button>
                  {Array.from({ length: totalPages }, (_, i) => i + 1).map(
                    (p) => (
                      <button
                        key={p}
                        type="button"
                        onClick={() => setCurrentPage(p)}
                        className={`w-8 h-8 rounded-lg text-xs font-semibold border transition-colors ${
                          p === safePage
                            ? "bg-blue-600 text-white border-blue-600"
                            : "bg-white text-slate-600 border-slate-200 hover:bg-slate-50"
                        }`}
                      >
                        {p}
                      </button>
                    )
                  )}
                  <button
                    type="button"
                    onClick={() =>
                      setCurrentPage((p) => Math.min(totalPages, p + 1))
                    }
                    disabled={safePage === totalPages}
                    className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg border border-slate-200 bg-white text-xs font-semibold text-slate-700 disabled:opacity-40 hover:bg-slate-50"
                  >
                    Tiếp <ChevronRight size={14} />
                  </button>
                </>
              )}
            </div>
          </div>
        </div>

        {/* Advanced Filter Modal */}
        <Modal
          isOpen={isFilterModalOpen}
          onClose={() => setIsFilterModalOpen(false)}
          title="Bộ lọc nâng cao"
        >
          <ProductFilterForm
            initialFilters={activeFilters}
            onApply={(filters) => {
              setActiveFilters({ ...defaultFilters, ...filters });
              setCurrentPage(1);
              setIsFilterModalOpen(false);
            }}
            onReset={() => {
              setActiveFilters({ ...defaultFilters });
              setCurrentPage(1);
            }}
          />
        </Modal>

        {/* Add / Edit Product Modal */}
        <Modal
          isOpen={isProductModalOpen}
          onClose={closeProductModal}
          title={editingProduct ? "Chỉnh sửa sản phẩm" : "Thêm sản phẩm mới"}
        >
          <form onSubmit={handleSubmitProduct} className="space-y-4">
            <div className="space-y-1.5">
              <label className="block text-xs font-semibold text-slate-600">
                Tên sản phẩm *
              </label>
              <input
                value={productForm.name}
                maxLength={255}
                onChange={(e) =>
                  setProductForm((prev) => ({ ...prev, name: e.target.value }))
                }
                className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15"
                placeholder="Nhập tên sản phẩm"
              />
            </div>

            <div className="grid grid-cols-2 gap-3.5">
              <div className="space-y-1.5">
                <label className="block text-xs font-semibold text-slate-600">
                  Danh mục *
                </label>
                <CreatableCombobox
                  value={productForm.category}
                  maxLength={100}
                  options={categoryOptions}
                  onChange={(val) =>
                    setProductForm((prev) => ({
                      ...prev,
                      category: val,
                    }))
                  }
                  placeholder="Chọn hoặc nhập danh mục..."
                />
              </div>
              <div className="space-y-1.5">
                <label className="block text-xs font-semibold text-slate-600">
                  Đơn vị tính *
                </label>
                <CreatableCombobox
                  value={productForm.unit}
                  maxLength={50}
                  options={unitOptions}
                  onChange={(val) =>
                    setProductForm((prev) => ({
                      ...prev,
                      unit: val,
                    }))
                  }
                  placeholder="Chọn hoặc nhập đơn vị..."
                />
              </div>
            </div>

            <div className="grid grid-cols-2 gap-3.5">
              <div className="space-y-1.5">
                <label className="block text-xs font-semibold text-slate-600">
                  Tồn kho
                </label>
                <input
                  type="number"
                  min="0"
                  value={productForm.stock}
                  onChange={(e) =>
                    setProductForm((prev) => ({
                      ...prev,
                      stock: e.target.value,
                    }))
                  }
                  className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15"
                />
                {editingProduct && (
                  <p className="text-[11px] text-slate-400">
                    Nếu SP đã có giao dịch, tồn kho sẽ được bảo vệ bởi phiếu
                    nhập/xuất.
                  </p>
                )}
              </div>
              <div className="space-y-1.5">
                <label className="block text-xs font-semibold text-slate-600">
                  Mức tối thiểu
                </label>
                <input
                  type="number"
                  min="0"
                  value={productForm.minStock}
                  onChange={(e) =>
                    setProductForm((prev) => ({
                      ...prev,
                      minStock: e.target.value,
                    }))
                  }
                  className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15"
                />
              </div>
            </div>

            <div className="space-y-2">
              <label className="block text-xs font-semibold text-slate-600">
                Ảnh sản phẩm (tùy chọn)
              </label>

              {imagePreview && !previewError && (
                <div className="relative inline-block">
                  <img
                    src={imagePreview}
                    alt="Xem trước ảnh sản phẩm"
                    className="h-20 w-20 object-cover rounded-xl border border-slate-200"
                    onError={() => setPreviewError(true)}
                  />
                  <button
                    type="button"
                    aria-label="Xóa ảnh"
                    onClick={() => {
                      revokeLocalObjectUrl();
                      setImagePreview(null);
                      setPreviewError(false);
                      setProductForm((prev) => ({ ...prev, imageUrl: "" }));
                    }}
                    className="absolute -top-2 -right-2 w-5 h-5 bg-red-600 text-white rounded-full flex items-center justify-center shadow"
                  >
                    <X size={11} />
                  </button>
                </div>
              )}

              <div className="flex gap-2">
                <input
                  value={productForm.imageUrl}
                  maxLength={500}
                  onChange={(e) => {
                    const val = e.target.value;
                    setProductForm((prev) => ({ ...prev, imageUrl: val }));
                    setPreviewError(false);
                    setImagePreview(val || null);
                  }}
                  className="flex-1 h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600"
                  placeholder="Dán URL hoặc tải ảnh từ máy"
                />
                <button
                  type="button"
                  onClick={() => fileInputRef.current?.click()}
                  disabled={isUploading}
                  className="inline-flex items-center gap-1.5 px-3.5 h-10 rounded-xl border border-slate-200 bg-slate-50 text-slate-700 hover:bg-blue-50 hover:text-blue-700 hover:border-blue-300 text-xs font-semibold transition-colors disabled:opacity-60"
                >
                  {isUploading ? (
                    <Loader2 size={14} className="animate-spin" />
                  ) : (
                    <UploadCloud size={14} />
                  )}
                  {isUploading ? "Đang tải..." : "Tải ảnh"}
                </button>
              </div>
              <input
                ref={fileInputRef}
                type="file"
                accept=".jpg,.jpeg,.png,.webp"
                onChange={handleImageUpload}
                className="hidden"
              />
              <p className="text-[11px] text-slate-400">
                Định dạng hỗ trợ: JPG, PNG, WEBP (tối đa 5MB).
              </p>
            </div>

            <div className="flex justify-end gap-2.5 pt-4 border-t border-slate-100">
              <button
                type="button"
                onClick={closeProductModal}
                className="px-4 h-10 rounded-xl text-sm font-semibold text-slate-600 hover:bg-slate-100 transition-colors"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={isSaving}
                className="px-5 h-10 rounded-xl text-sm font-semibold bg-blue-600 hover:bg-blue-700 text-white transition-colors disabled:opacity-60"
              >
                {isSaving
                  ? "Đang lưu..."
                  : editingProduct
                    ? "Lưu thay đổi"
                    : "Thêm mới"}
              </button>
            </div>
          </form>
        </Modal>

        {/* Delete Confirm Modal */}
        <Modal
          isOpen={Boolean(deleteCandidate)}
          onClose={() => setDeleteCandidate(null)}
          title="Xác nhận xóa sản phẩm"
          maxWidth="max-w-md"
        >
          <div className="space-y-5">
            <div className="rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-xs font-medium text-red-700">
              Sản phẩm sẽ bị xóa khỏi hệ thống (không thể xóa nếu đã phát sinh
              lịch sử giao dịch).
            </div>
            <div>
              <p className="text-sm text-slate-600">
                Bạn chắc chắn muốn xóa sản phẩm này?
              </p>
              <p className="mt-1.5 text-base font-bold text-slate-900">
                {deleteCandidate?.name || "-"}
              </p>
            </div>
            <div className="flex justify-end gap-2.5 pt-3 border-t border-slate-100">
              <button
                type="button"
                onClick={() => setDeleteCandidate(null)}
                className="px-4 h-10 rounded-xl text-sm font-semibold text-slate-600 hover:bg-slate-100"
              >
                Hủy
              </button>
              <button
                type="button"
                onClick={() => {
                  if (!deleteCandidate) return;
                  deleteMutation.mutate(deleteCandidate.id);
                  setDeleteCandidate(null);
                }}
                className="px-5 h-10 rounded-xl text-sm font-semibold bg-red-600 hover:bg-red-700 text-white"
              >
                Xác nhận xóa
              </button>
            </div>
          </div>
        </Modal>

        {/* Update Confirm Modal */}
        <Modal
          isOpen={Boolean(pendingUpdate)}
          onClose={() => {
            setPendingUpdate(null);
            setIsProductModalOpen(true);
          }}
          title="Xác nhận lưu thay đổi"
          maxWidth="max-w-md"
        >
          <div className="space-y-5">
            <div>
              <p className="text-sm text-slate-600">
                Xác nhận lưu cập nhật cho sản phẩm:
              </p>
              <p className="mt-1.5 text-base font-bold text-slate-900">
                {pendingUpdate?.name || "-"}
              </p>
            </div>
            <div className="flex justify-end gap-2.5 pt-3 border-t border-slate-100">
              <button
                type="button"
                onClick={() => {
                  setPendingUpdate(null);
                  setIsProductModalOpen(true);
                }}
                className="px-4 h-10 rounded-xl text-sm font-semibold text-slate-600 hover:bg-slate-100"
              >
                Quay lại
              </button>
              <button
                type="button"
                onClick={() => {
                  if (!pendingUpdate) return;
                  updateMutation.mutate({
                    id: pendingUpdate.id,
                    payload: pendingUpdate.payload,
                  });
                  setPendingUpdate(null);
                }}
                className="px-5 h-10 rounded-xl text-sm font-semibold bg-blue-600 hover:bg-blue-700 text-white"
              >
                Lưu thay đổi
              </button>
            </div>
          </div>
        </Modal>
      </div>
    </PageWrapper>
  );
}
