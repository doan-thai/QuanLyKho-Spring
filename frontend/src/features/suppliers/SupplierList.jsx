import React, { useState, useMemo } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Search,
  Filter,
  Pencil,
  Trash2,
  ChevronLeft,
  ChevronRight,
  AlertCircle,
  Plus,
  Phone,
  Mail,
  MapPin,
  Truck,
  Award,
} from "lucide-react";
import { toast } from "sonner";
import PageWrapper from "../../components/layout/PageWrapper";
import Modal from "../../components/ui/Modal";
import CreatableCombobox from "../../components/ui/CreatableCombobox";
import { TableRowsSkeleton } from "../../components/ui/Skeleton";
import SupplierFilterForm from "./SupplierFilterForm";
import { supplierService } from "../../services/supplierService";
import useAuthStore from "../../lib/authStore";
import { extractApiErrorMessage } from "../../lib/errorUtils";

const defaultSupplierForm = {
  name: "",
  contactPerson: "",
  phone: "",
  email: "",
  address: "",
  isActive: true,
};

const normalizeStr = (str) =>
  String(str || "")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase();

const phonePattern = /^(0\d{9}|\+84\d{9})$/;
const PAGE_SIZE = 10;

export default function SupplierList() {
  const queryClient = useQueryClient();
  const role = useAuthStore((state) => state.role);
  const canManageSuppliers = role === "Admin" || role === "ThuKho";

  const [isFilterModalOpen, setIsFilterModalOpen] = useState(false);
  const [isCreateModalOpen, setIsCreateModalOpen] = useState(false);
  const [isEditModalOpen, setIsEditModalOpen] = useState(false);
  const [editingSupplier, setEditingSupplier] = useState(null);
  const [searchTerm, setSearchTerm] = useState("");
  const [createForm, setCreateForm] = useState(defaultSupplierForm);
  const [editForm, setEditForm] = useState(defaultSupplierForm);
  const [activeFilters, setActiveFilters] = useState({
    categories: [],
    status: "Tất cả",
    region: "Tất cả",
  });
  const [deleteCandidate, setDeleteCandidate] = useState(null);
  const [currentPage, setCurrentPage] = useState(1);

  const {
    data: suppliers = [],
    isLoading,
    isError,
    refetch,
  } = useQuery({
    queryKey: ["suppliers"],
    queryFn: async () => {
      const response = await supplierService.getAll();
      return Array.isArray(response.data) ? response.data : [];
    },
  });

  const createSupplierMutation = useMutation({
    mutationFn: (payload) => supplierService.create(payload),
    onSuccess: () => {
      toast.success("Thêm nhà cung cấp thành công");
      setCreateForm({ ...defaultSupplierForm });
      setIsCreateModalOpen(false);
      queryClient.invalidateQueries({ queryKey: ["suppliers"] });
      queryClient.invalidateQueries({ queryKey: ["supplier-categories"] });
    },
    onError: (error) => {
      toast.error(extractApiErrorMessage(error, "Không thể thêm nhà cung cấp"));
    },
  });

  const updateSupplierMutation = useMutation({
    mutationFn: ({ id, payload }) => supplierService.update(id, payload),
    onSuccess: () => {
      toast.success("Cập nhật nhà cung cấp thành công");
      setIsEditModalOpen(false);
      setEditingSupplier(null);
      setEditForm({ ...defaultSupplierForm });
      queryClient.invalidateQueries({ queryKey: ["suppliers"] });
      queryClient.invalidateQueries({ queryKey: ["supplier-categories"] });
    },
    onError: (error) => {
      toast.error(
        extractApiErrorMessage(error, "Không thể cập nhật nhà cung cấp")
      );
    },
  });

  const deleteSupplierMutation = useMutation({
    mutationFn: (id) => supplierService.delete(id),
    onSuccess: () => {
      toast.success("Đã xóa nhà cung cấp");
      queryClient.invalidateQueries({ queryKey: ["suppliers"] });
      queryClient.invalidateQueries({ queryKey: ["supplier-categories"] });
    },
    onError: (error) => {
      toast.error(extractApiErrorMessage(error, "Không thể xóa nhà cung cấp"));
    },
  });

  const validateSupplierPayload = (form) => {
    const name = form.name.trim();
    const phone = form.phone.trim();
    const contactPerson = form.contactPerson.trim();
    const email = form.email.trim();
    const address = form.address.trim();

    if (!name) {
      toast.warning("Vui lòng nhập tên nhà cung cấp");
      return null;
    }
    if (name.length > 200) {
      toast.warning("Tên nhà cung cấp tối đa 200 ký tự");
      return null;
    }
    if (!phone) {
      toast.warning("Vui lòng nhập số điện thoại");
      return null;
    }
    if (!phonePattern.test(phone)) {
      toast.warning(
        "Số điện thoại không đúng định dạng (ví dụ: 0901234567 hoặc +84901234567)"
      );
      return null;
    }
    if (contactPerson.length > 50) {
      toast.warning("Tên người liên hệ tối đa 50 ký tự");
      return null;
    }
    if (email.length > 150) {
      toast.warning("Email tối đa 150 ký tự");
      return null;
    }
    if (address.length > 300) {
      toast.warning("Địa chỉ tối đa 300 ký tự");
      return null;
    }

    return {
      name,
      contactPerson: contactPerson || null,
      phone,
      email: email || null,
      address: address || null,
      isActive: Boolean(form.isActive),
    };
  };

  const handleCreateSupplier = (event) => {
    event.preventDefault();
    if (!canManageSuppliers) return;
    const payload = validateSupplierPayload(createForm);
    if (!payload) return;
    createSupplierMutation.mutate(payload);
  };

  const handleUpdateSupplier = (event) => {
    event.preventDefault();
    if (!canManageSuppliers || !editingSupplier?.id) return;
    const payload = validateSupplierPayload(editForm);
    if (!payload) return;
    updateSupplierMutation.mutate({ id: editingSupplier.id, payload });
  };

  const openEditSupplierModal = (supplier) => {
    if (!canManageSuppliers) {
      toast.warning("Bạn không có quyền chỉnh sửa nhà cung cấp");
      return;
    }
    setEditingSupplier(supplier);
    setEditForm({
      name: supplier.name || "",
      contactPerson: supplier.contactPerson || "",
      phone: supplier.phone || "",
      email: supplier.email || "",
      address: supplier.address || "",
      isActive: Boolean(supplier.isActive),
    });
    setIsEditModalOpen(true);
  };

  const addressOptions = useMemo(() => {
    const map = new Map();
    for (const base of [
      "Hà Nội",
      "TP. Hồ Chí Minh",
      "Đà Nẵng",
      "Hải Phòng",
      "Cần Thơ",
      "Bắc Ninh",
      "Bình Dương",
    ]) {
      map.set(base.toLowerCase(), base);
    }
    if (Array.isArray(suppliers)) {
      for (const sup of suppliers) {
        const addr = typeof sup?.address === "string" ? sup.address.trim() : "";
        if (addr && !map.has(addr.toLowerCase())) {
          map.set(addr.toLowerCase(), addr);
        }
      }
    }
    return Array.from(map.values()).sort((a, b) => a.localeCompare(b, "vi"));
  }, [suppliers]);

  const filteredSuppliers = useMemo(() => {
    if (!Array.isArray(suppliers)) return [];

    return suppliers.filter((sup) => {
      const searchLower = normalizeStr(searchTerm);
      const addressNorm = normalizeStr(sup.address);

      const matchesSearch =
        normalizeStr(sup.name).includes(searchLower) ||
        normalizeStr(sup.id).includes(searchLower) ||
        normalizeStr(sup.contactPerson).includes(searchLower) ||
        normalizeStr(sup.phone).includes(searchLower) ||
        normalizeStr(sup.email).includes(searchLower) ||
        addressNorm.includes(searchLower);

      const statusLabel = sup.isActive ? "Đang hợp tác" : "Tạm dừng";
      const matchesStatus =
        activeFilters.status === "Tất cả" ||
        statusLabel === activeFilters.status;

      const matchesRegion =
        activeFilters.region === "Tất cả" ||
        addressNorm.includes(normalizeStr(activeFilters.region));

      const matchesCategory =
        activeFilters.categories.length === 0 ||
        activeFilters.categories.some((c) =>
          addressNorm.includes(normalizeStr(c))
        );

      return (
        matchesSearch && matchesStatus && matchesRegion && matchesCategory
      );
    });
  }, [suppliers, searchTerm, activeFilters]);

  const totalPages = Math.max(
    1,
    Math.ceil(filteredSuppliers.length / PAGE_SIZE)
  );
  const safePage = Math.min(currentPage, totalPages);
  const pagedSuppliers = filteredSuppliers.slice(
    (safePage - 1) * PAGE_SIZE,
    safePage * PAGE_SIZE
  );

  const hasActiveFilter =
    activeFilters.categories.length > 0 ||
    activeFilters.status !== "Tất cả" ||
    activeFilters.region !== "Tất cả";

  return (
    <PageWrapper>
      <div className="space-y-6">
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
          <div>
            <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
              Nhà cung cấp
            </h2>
            <p className="text-sm text-slate-500 mt-1">
              Quản lý thông tin liên hệ, trạng thái hợp tác và độ uy tín đối
              tác.
            </p>
          </div>
          {canManageSuppliers && (
            <button
              type="button"
              onClick={() => {
                setCreateForm({ ...defaultSupplierForm });
                setIsCreateModalOpen(true);
              }}
              className="inline-flex items-center gap-2 bg-blue-600 hover:bg-blue-700 text-white px-4 py-2.5 rounded-xl text-sm font-semibold shadow-sm shadow-blue-600/20 transition-colors self-start sm:self-auto"
            >
              <Plus size={17} /> Thêm nhà cung cấp
            </button>
          )}
        </div>

        {/* Search & Filter */}
        <div className="bg-white p-3 rounded-2xl border border-slate-200 shadow-sm flex flex-col sm:flex-row items-stretch sm:items-center gap-2.5">
          <div className="relative flex-1">
            <Search
              size={16}
              className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
            />
            <input
              type="text"
              value={searchTerm}
              onChange={(e) => {
                setSearchTerm(e.target.value);
                setCurrentPage(1);
              }}
              placeholder="Tìm theo tên đối tác, người liên hệ, số điện thoại, địa chỉ..."
              className="w-full h-10 pl-9 pr-3 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-800 outline-none focus:bg-white focus:border-blue-600 transition-colors"
            />
          </div>
          <button
            type="button"
            onClick={() => setIsFilterModalOpen(true)}
            className={`h-10 px-4 rounded-xl text-xs font-semibold inline-flex items-center justify-center gap-2 border transition-colors shrink-0 ${
              hasActiveFilter
                ? "bg-blue-600 text-white border-blue-600"
                : "bg-white text-slate-700 border-slate-200 hover:bg-slate-50"
            }`}
          >
            <Filter size={15} /> Bộ lọc
          </button>
        </div>

        {/* Table */}
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full min-w-[820px] text-left border-collapse">
              <thead>
                <tr className="border-b border-slate-200 bg-slate-50/70 text-xs font-semibold text-slate-500">
                  <th className="px-6 py-3.5">Nhà cung cấp</th>
                  <th className="px-6 py-3.5">Liên hệ</th>
                  <th className="px-6 py-3.5">Địa chỉ</th>
                  <th className="px-6 py-3.5 text-center">Độ uy tín</th>
                  <th className="px-6 py-3.5 text-center">Trạng thái</th>
                  {canManageSuppliers && (
                    <th className="px-6 py-3.5 text-right">Thao tác</th>
                  )}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 text-sm">
                {isLoading ? (
                  <TableRowsSkeleton
                    rows={6}
                    columns={canManageSuppliers ? 6 : 5}
                  />
                ) : isError ? (
                  <tr>
                    <td
                      colSpan={canManageSuppliers ? 6 : 5}
                      className="py-16 text-center text-red-600"
                    >
                      <AlertCircle className="mx-auto mb-2" size={28} />
                      <p className="text-sm font-medium mb-3">
                        Không thể tải danh sách nhà cung cấp.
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
                ) : pagedSuppliers.length === 0 ? (
                  <tr>
                    <td
                      colSpan={canManageSuppliers ? 6 : 5}
                      className="py-16 text-center"
                    >
                      <Truck
                        className="mx-auto text-slate-300 mb-2"
                        size={32}
                      />
                      <p className="text-sm font-medium text-slate-500">
                        Không tìm thấy nhà cung cấp nào.
                      </p>
                    </td>
                  </tr>
                ) : (
                  pagedSuppliers.map((sup) => {
                    const score = Number(sup.reliabilityScore || 0);
                    return (
                      <tr
                        key={sup.id}
                        className="hover:bg-slate-50/80 transition-colors"
                      >
                        <td className="px-6 py-4">
                          <div className="flex items-center gap-3">
                            <div className="w-10 h-10 rounded-xl bg-blue-50 text-blue-700 font-bold text-sm flex items-center justify-center border border-blue-100 shrink-0">
                              {sup.name?.charAt(0)?.toUpperCase() || "N"}
                            </div>
                            <div>
                              <p className="font-semibold text-slate-900">
                                {sup.name}
                              </p>
                              <p className="text-xs text-slate-400 font-mono">
                                ID: #{sup.id}
                              </p>
                            </div>
                          </div>
                        </td>
                        <td className="px-6 py-4 space-y-1">
                          <p className="font-medium text-slate-800">
                            {sup.contactPerson || "Chưa có người liên hệ"}
                          </p>
                          <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-slate-500">
                            {sup.phone && (
                              <span className="inline-flex items-center gap-1">
                                <Phone size={12} /> {sup.phone}
                              </span>
                            )}
                            {sup.email && (
                              <span className="inline-flex items-center gap-1">
                                <Mail size={12} /> {sup.email}
                              </span>
                            )}
                          </div>
                        </td>
                        <td className="px-6 py-4">
                          <span className="inline-flex items-center gap-1.5 text-slate-600 text-xs">
                            <MapPin
                              size={13}
                              className="text-slate-400 shrink-0"
                            />
                            {sup.address || "Chưa có địa chỉ"}
                          </span>
                        </td>
                        <td className="px-6 py-4 text-center">
                          <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-slate-100 text-slate-700 text-xs font-semibold tabular-nums">
                            <Award size={12} className="text-blue-600" />
                            {score.toFixed(1)}/100
                          </span>
                        </td>
                        <td className="px-6 py-4 text-center">
                          <span
                            className={`inline-flex px-2.5 py-1 rounded-full text-xs font-semibold ${
                              sup.isActive
                                ? "bg-emerald-50 text-emerald-700"
                                : "bg-red-50 text-red-700"
                            }`}
                          >
                            {sup.isActive ? "Đang hợp tác" : "Tạm dừng"}
                          </span>
                        </td>
                        {canManageSuppliers && (
                          <td className="px-6 py-4 text-right">
                            <div className="inline-flex items-center gap-1.5">
                              <button
                                type="button"
                                onClick={() => openEditSupplierModal(sup)}
                                className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-slate-100 hover:bg-blue-50 text-slate-700 hover:text-blue-700 text-xs font-semibold transition-colors"
                              >
                                <Pencil size={13} /> Sửa
                              </button>
                              <button
                                type="button"
                                onClick={() => setDeleteCandidate(sup)}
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

          <div className="px-6 py-4 border-t border-slate-100 bg-slate-50/50 flex flex-wrap items-center justify-between gap-4">
            <p className="text-xs text-slate-500">
              Hiển thị{" "}
              <span className="font-semibold text-slate-800">
                {pagedSuppliers.length}
              </span>{" "}
              /{" "}
              <span className="font-semibold text-slate-800">
                {filteredSuppliers.length}
              </span>{" "}
              đối tác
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
                onClick={() => setCurrentPage((p) => Math.max(1, p - 1))}
                disabled={safePage === 1}
                aria-label="Trang trước"
                className="p-2 rounded-lg border border-slate-200 bg-white hover:bg-slate-50 text-slate-600 disabled:opacity-40"
              >
                <ChevronLeft size={16} />
              </button>
              <button
                type="button"
                onClick={() =>
                  setCurrentPage((p) => Math.min(totalPages, p + 1))
                }
                disabled={safePage === totalPages}
                aria-label="Trang sau"
                className="p-2 rounded-lg border border-slate-200 bg-white hover:bg-slate-50 text-slate-600 disabled:opacity-40"
              >
                <ChevronRight size={16} />
              </button>
            </div>
          </div>
        </div>

        {/* Filter Modal */}
        <Modal
          isOpen={isFilterModalOpen}
          onClose={() => setIsFilterModalOpen(false)}
          title="Lọc nhà cung cấp"
        >
          <SupplierFilterForm
            initialFilters={activeFilters}
            onApply={(f) => {
              setActiveFilters(f);
              setCurrentPage(1);
              setIsFilterModalOpen(false);
            }}
            onReset={() => {
              setActiveFilters({
                categories: [],
                status: "Tất cả",
                region: "Tất cả",
              });
              setCurrentPage(1);
            }}
            onClose={() => setIsFilterModalOpen(false)}
          />
        </Modal>

        {/* Create Modal */}
        <Modal
          isOpen={isCreateModalOpen}
          onClose={() => setIsCreateModalOpen(false)}
          title="Thêm nhà cung cấp mới"
        >
          <form onSubmit={handleCreateSupplier} className="space-y-4">
            <div className="space-y-1.5">
              <label className="block text-xs font-semibold text-slate-600">
                Tên nhà cung cấp *
              </label>
              <input
                value={createForm.name}
                maxLength={200}
                onChange={(e) =>
                  setCreateForm((prev) => ({ ...prev, name: e.target.value }))
                }
                placeholder="Nhập tên nhà cung cấp"
                className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600"
              />
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
              <div className="space-y-1.5">
                <label className="block text-xs font-semibold text-slate-600">
                  Người liên hệ
                </label>
                <input
                  value={createForm.contactPerson}
                  maxLength={50}
                  onChange={(e) =>
                    setCreateForm((prev) => ({
                      ...prev,
                      contactPerson: e.target.value,
                    }))
                  }
                  placeholder="Tên người liên hệ"
                  className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600"
                />
              </div>
              <div className="space-y-1.5">
                <label className="block text-xs font-semibold text-slate-600">
                  Số điện thoại *
                </label>
                <input
                  value={createForm.phone}
                  maxLength={20}
                  onChange={(e) =>
                    setCreateForm((prev) => ({
                      ...prev,
                      phone: e.target.value,
                    }))
                  }
                  placeholder="0901234567"
                  className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600"
                />
              </div>
            </div>

            <div className="space-y-1.5">
              <label className="block text-xs font-semibold text-slate-600">
                Email
              </label>
              <input
                type="email"
                value={createForm.email}
                maxLength={150}
                onChange={(e) =>
                  setCreateForm((prev) => ({ ...prev, email: e.target.value }))
                }
                placeholder="contact@company.com"
                className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600"
              />
            </div>

            <div className="space-y-1.5">
              <label className="block text-xs font-semibold text-slate-600">
                Địa chỉ
              </label>
              <CreatableCombobox
                value={createForm.address}
                maxLength={300}
                options={addressOptions}
                onChange={(val) =>
                  setCreateForm((prev) => ({
                    ...prev,
                    address: val,
                  }))
                }
                placeholder="Chọn hoặc nhập địa chỉ..."
              />
            </div>

            <label className="inline-flex items-center gap-2.5 text-sm font-medium text-slate-700 cursor-pointer">
              <input
                type="checkbox"
                checked={createForm.isActive}
                onChange={(e) =>
                  setCreateForm((prev) => ({
                    ...prev,
                    isActive: e.target.checked,
                  }))
                }
                className="w-4 h-4 accent-blue-600 rounded"
              />
              Đang hợp tác
            </label>

            <div className="flex justify-end gap-2.5 pt-4 border-t border-slate-100">
              <button
                type="button"
                onClick={() => setIsCreateModalOpen(false)}
                className="px-4 h-10 rounded-xl text-sm font-semibold text-slate-600 hover:bg-slate-100"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={createSupplierMutation.isPending}
                className="px-5 h-10 rounded-xl text-sm font-semibold bg-blue-600 hover:bg-blue-700 text-white disabled:opacity-60"
              >
                {createSupplierMutation.isPending
                  ? "Đang lưu..."
                  : "Lưu nhà cung cấp"}
              </button>
            </div>
          </form>
        </Modal>

        {/* Edit Modal */}
        <Modal
          isOpen={isEditModalOpen}
          onClose={() => {
            setIsEditModalOpen(false);
            setEditingSupplier(null);
            setEditForm({ ...defaultSupplierForm });
          }}
          title="Chỉnh sửa nhà cung cấp"
        >
          <form onSubmit={handleUpdateSupplier} className="space-y-4">
            <div className="space-y-1.5">
              <label className="block text-xs font-semibold text-slate-600">
                Tên nhà cung cấp *
              </label>
              <input
                value={editForm.name}
                maxLength={200}
                onChange={(e) =>
                  setEditForm((prev) => ({ ...prev, name: e.target.value }))
                }
                placeholder="Nhập tên nhà cung cấp"
                className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600"
              />
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
              <div className="space-y-1.5">
                <label className="block text-xs font-semibold text-slate-600">
                  Người liên hệ
                </label>
                <input
                  value={editForm.contactPerson}
                  maxLength={50}
                  onChange={(e) =>
                    setEditForm((prev) => ({
                      ...prev,
                      contactPerson: e.target.value,
                    }))
                  }
                  placeholder="Tên người liên hệ"
                  className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600"
                />
              </div>
              <div className="space-y-1.5">
                <label className="block text-xs font-semibold text-slate-600">
                  Số điện thoại *
                </label>
                <input
                  value={editForm.phone}
                  maxLength={20}
                  onChange={(e) =>
                    setEditForm((prev) => ({ ...prev, phone: e.target.value }))
                  }
                  placeholder="0901234567"
                  className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600"
                />
              </div>
            </div>

            <div className="space-y-1.5">
              <label className="block text-xs font-semibold text-slate-600">
                Email
              </label>
              <input
                type="email"
                value={editForm.email}
                maxLength={150}
                onChange={(e) =>
                  setEditForm((prev) => ({ ...prev, email: e.target.value }))
                }
                placeholder="contact@company.com"
                className="w-full h-10 px-3.5 border border-slate-200 rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600"
              />
            </div>

            <div className="space-y-1.5">
              <label className="block text-xs font-semibold text-slate-600">
                Địa chỉ
              </label>
              <CreatableCombobox
                value={editForm.address}
                maxLength={300}
                options={addressOptions}
                onChange={(val) =>
                  setEditForm((prev) => ({ ...prev, address: val }))
                }
                placeholder="Chọn hoặc nhập địa chỉ..."
              />
            </div>

            <label className="inline-flex items-center gap-2.5 text-sm font-medium text-slate-700 cursor-pointer">
              <input
                type="checkbox"
                checked={editForm.isActive}
                onChange={(e) =>
                  setEditForm((prev) => ({
                    ...prev,
                    isActive: e.target.checked,
                  }))
                }
                className="w-4 h-4 accent-blue-600 rounded"
              />
              Đang hợp tác
            </label>

            <div className="flex justify-end gap-2.5 pt-4 border-t border-slate-100">
              <button
                type="button"
                onClick={() => {
                  setIsEditModalOpen(false);
                  setEditingSupplier(null);
                  setEditForm({ ...defaultSupplierForm });
                }}
                className="px-4 h-10 rounded-xl text-sm font-semibold text-slate-600 hover:bg-slate-100"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={updateSupplierMutation.isPending}
                className="px-5 h-10 rounded-xl text-sm font-semibold bg-blue-600 hover:bg-blue-700 text-white disabled:opacity-60"
              >
                {updateSupplierMutation.isPending
                  ? "Đang lưu..."
                  : "Lưu thay đổi"}
              </button>
            </div>
          </form>
        </Modal>

        {/* Delete Confirm Modal */}
        <Modal
          isOpen={Boolean(deleteCandidate)}
          onClose={() => setDeleteCandidate(null)}
          title="Xác nhận xóa nhà cung cấp"
          maxWidth="max-w-md"
        >
          <div className="space-y-5">
            <div className="rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-xs font-medium text-red-700">
              Hành động này sẽ xóa vĩnh viễn nhà cung cấp khỏi hệ thống.
            </div>
            <div>
              <p className="text-sm text-slate-600">
                Bạn có chắc chắn muốn xóa nhà cung cấp này?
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
                  deleteSupplierMutation.mutate(deleteCandidate.id);
                  setDeleteCandidate(null);
                }}
                disabled={deleteSupplierMutation.isPending}
                className="px-5 h-10 rounded-xl text-sm font-semibold bg-red-600 hover:bg-red-700 text-white disabled:opacity-60"
              >
                {deleteSupplierMutation.isPending
                  ? "Đang xóa..."
                  : "Xác nhận xóa"}
              </button>
            </div>
          </div>
        </Modal>
      </div>
    </PageWrapper>
  );
}
