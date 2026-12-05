import React, { useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { motion as Motion } from "framer-motion";
import {
  ChevronDown,
  Loader2,
  Plus,
  Search,
  Trash2,
  UserPlus,
  AlertCircle,
} from "lucide-react";
import { toast } from "sonner";
import PageWrapper from "../../components/layout/PageWrapper";
import { TableRowsSkeleton } from "../../components/ui/Skeleton";
import { authService } from "../../services/authService";
import Modal from "../../components/ui/Modal";
import useAuthStore from "../../lib/authStore";
import { extractApiErrorMessage } from "../../lib/errorUtils";

const defaultForm = {
  username: "",
  password: "",
  role: "ThuKho",
  isActive: true,
};

const roleFilterOptions = ["Tất cả", "Admin", "ThuKho", "KeToan"];

const roleLabelMap = {
  Admin: "Quản trị viên",
  ThuKho: "Thủ kho",
  KeToan: "Kế toán",
};

const roleBadgeClassMap = {
  Admin: "bg-violet-50 text-violet-700 border-violet-200",
  ThuKho: "bg-blue-50 text-blue-700 border-blue-200",
  KeToan: "bg-amber-50 text-amber-700 border-amber-200",
};

const normalizeText = (value) =>
  String(value || "")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .trim()
    .toLowerCase();

export default function UserManagement() {
  const queryClient = useQueryClient();
  const currentUsername = useAuthStore((state) => state.username);

  const [form, setForm] = useState(defaultForm);
  const [searchKeyword, setSearchKeyword] = useState("");
  const [searchRole, setSearchRole] = useState("Tất cả");
  const [deleteCandidate, setDeleteCandidate] = useState(null);
  const [roleChangeTarget, setRoleChangeTarget] = useState(null);

  const {
    data: users = [],
    isLoading,
    isError,
    refetch,
  } = useQuery({
    queryKey: ["admin-users"],
    queryFn: async () => {
      const response = await authService.getUsers();
      return Array.isArray(response?.data) ? response.data : [];
    },
  });

  const createUserMutation = useMutation({
    mutationFn: (payload) => authService.createUser(payload),
    onSuccess: () => {
      toast.success("Tạo tài khoản thành công");
      setForm(defaultForm);
      queryClient.invalidateQueries({ queryKey: ["admin-users"] });
    },
    onError: (error) => {
      toast.error(extractApiErrorMessage(error, "Không thể tạo tài khoản"));
    },
  });

  const updateStatusMutation = useMutation({
    mutationFn: ({ id, isActive }) =>
      authService.updateUserStatus(id, { isActive }),
    onMutate: async ({ id, isActive }) => {
      await queryClient.cancelQueries({ queryKey: ["admin-users"] });
      const previousUsers = queryClient.getQueryData(["admin-users"]);
      queryClient.setQueryData(["admin-users"], (old = []) =>
        old.map((u) => (u.id === id ? { ...u, isActive } : u))
      );
      return { previousUsers };
    },
    onSuccess: () => {
      toast.success("Cập nhật trạng thái thành công");
    },
    onError: (error, _, context) => {
      if (context?.previousUsers) {
        queryClient.setQueryData(["admin-users"], context.previousUsers);
      }
      toast.error(
        extractApiErrorMessage(error, "Không thể cập nhật trạng thái")
      );
    },
    onSettled: () => {
      queryClient.invalidateQueries({ queryKey: ["admin-users"] });
    },
  });

  const updateRoleMutation = useMutation({
    mutationFn: ({ id, role }) => authService.updateUserRole(id, { role }),
    onSuccess: () => {
      toast.success("Đổi vai trò thành công");
      setRoleChangeTarget(null);
      queryClient.invalidateQueries({ queryKey: ["admin-users"] });
    },
    onError: (error) => {
      toast.error(extractApiErrorMessage(error, "Không thể đổi vai trò"));
    },
  });

  const deleteUserMutation = useMutation({
    mutationFn: (id) => authService.deleteUser(id),
    onSuccess: () => {
      toast.success("Đã xóa tài khoản");
      setDeleteCandidate(null);
      queryClient.invalidateQueries({ queryKey: ["admin-users"] });
    },
    onError: (error) => {
      toast.error(extractApiErrorMessage(error, "Không thể xóa tài khoản"));
    },
  });

  const filteredUsers = useMemo(() => {
    const keyword = searchKeyword.trim().toLowerCase();

    return users
      .filter((user) => {
        const matchesKeyword =
          keyword === "" ||
          String(user?.id || "").toLowerCase().includes(keyword) ||
          String(user?.username || "").toLowerCase().includes(keyword);

        const matchesRole =
          searchRole === "Tất cả" ||
          normalizeText(user?.role) === normalizeText(searchRole);

        return matchesKeyword && matchesRole;
      })
      .sort((a, b) =>
        String(a?.username || "")
          .toLowerCase()
          .localeCompare(String(b?.username || "").toLowerCase())
      );
  }, [users, searchKeyword, searchRole]);

  const handleCreateUser = (event) => {
    event.preventDefault();

    const username = form.username.trim();
    const password = form.password;

    if (username.length < 3 || username.length > 50) {
      toast.warning("Tên đăng nhập phải từ 3 đến 50 ký tự");
      return;
    }

    if (password.length < 6 || password.length > 100) {
      toast.warning("Mật khẩu phải từ 6 đến 100 ký tự");
      return;
    }

    createUserMutation.mutate({
      username,
      password,
      role: form.role,
      isActive: form.isActive,
    });
  };

  const handleToggleStatus = (user) => {
    if (
      String(user.role) === "Admin" ||
      user.username === currentUsername
    ) {
      toast.warning("Không thể khóa tài khoản Quản trị viên");
      return;
    }
    updateStatusMutation.mutate({
      id: user.id,
      isActive: !user.isActive,
    });
  };

  const handleDeleteUser = (user) => {
    if (String(user.role) === "Admin") {
      toast.warning("Không thể xóa tài khoản Admin");
      return;
    }
    setDeleteCandidate(user);
  };

  const handleRoleChange = (user, newRole) => {
    if (String(user.role) === "Admin" || newRole === user.role) return;
    setRoleChangeTarget({ user, newRole });
  };

  return (
    <PageWrapper>
      <div className="space-y-6">
        <div>
          <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
            Quản lý tài khoản
          </h2>
          <p className="text-sm text-slate-500 mt-1">
            Tạo tài khoản nhân viên, điều chỉnh vai trò (Thủ kho / Kế toán) và
            kiểm soát trạng thái truy cập.
          </p>
        </div>

        {/* Create User Form */}
        <form
          onSubmit={handleCreateUser}
          className="bg-white rounded-2xl border border-slate-200 shadow-sm p-6 space-y-4"
        >
          <div className="flex items-center gap-2 text-sm font-bold text-slate-900">
            <UserPlus size={18} className="text-blue-600" />
            <span>Tạo tài khoản nhân viên mới</span>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-4 gap-3.5">
            <input
              type="text"
              placeholder="Tên đăng nhập (3-50 ký tự)"
              maxLength={50}
              value={form.username}
              onChange={(event) =>
                setForm((prev) => ({
                  ...prev,
                  username: event.target.value,
                }))
              }
              className="h-10 bg-slate-50 border border-slate-200 rounded-xl px-3.5 text-sm text-slate-900 outline-none focus:bg-white focus:border-blue-600"
            />
            <input
              type="password"
              placeholder="Mật khẩu (>= 6 ký tự)"
              maxLength={100}
              value={form.password}
              onChange={(event) =>
                setForm((prev) => ({
                  ...prev,
                  password: event.target.value,
                }))
              }
              className="h-10 bg-slate-50 border border-slate-200 rounded-xl px-3.5 text-sm text-slate-900 outline-none focus:bg-white focus:border-blue-600"
            />
            <select
              value={form.role}
              onChange={(event) =>
                setForm((prev) => ({
                  ...prev,
                  role: event.target.value,
                }))
              }
              className="h-10 bg-slate-50 border border-slate-200 rounded-xl px-3.5 text-sm font-medium text-slate-800 outline-none focus:bg-white focus:border-blue-600"
            >
              <option value="ThuKho">Thủ kho</option>
              <option value="KeToan">Kế toán</option>
            </select>
            <button
              type="submit"
              disabled={createUserMutation.isPending}
              className="h-10 inline-flex justify-center items-center gap-2 bg-blue-600 hover:bg-blue-700 text-white px-5 rounded-xl text-sm font-semibold shadow-sm shadow-blue-600/20 transition-colors disabled:opacity-60"
            >
              {createUserMutation.isPending ? (
                <Loader2 size={16} className="animate-spin" />
              ) : (
                <Plus size={16} />
              )}
              Tạo tài khoản
            </button>
          </div>
        </form>

        {/* Filter Bar */}
        <div className="bg-white p-3 rounded-2xl border border-slate-200 shadow-sm flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="relative flex-1 max-w-md">
            <Search
              size={16}
              className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
            />
            <input
              className="w-full h-10 pl-9 pr-3 bg-slate-50 border border-slate-200 rounded-xl text-sm text-slate-800 outline-none focus:bg-white focus:border-blue-600"
              placeholder="Tìm theo ID hoặc tên đăng nhập..."
              value={searchKeyword}
              onChange={(event) => setSearchKeyword(event.target.value)}
            />
          </div>

          <div className="inline-flex bg-slate-100 p-1 rounded-xl self-start">
            {roleFilterOptions.map((r) => {
              const isActive = searchRole === r;
              return (
                <button
                  key={r}
                  type="button"
                  onClick={() => setSearchRole(r)}
                  className={`relative z-0 px-3 py-1.5 rounded-lg text-xs font-semibold transition-colors ${
                    isActive
                      ? "text-slate-900"
                      : "text-slate-500 hover:text-slate-800"
                  }`}
                >
                  {isActive && (
                    <Motion.span
                      layoutId="users-role-tab"
                      transition={{ type: "spring", stiffness: 520, damping: 38 }}
                      className="absolute inset-0 rounded-lg bg-white shadow-sm -z-10"
                    />
                  )}
                  {r === "Tất cả" ? "Tất cả" : roleLabelMap[r] || r}
                </button>
              );
            })}
          </div>
        </div>

        {/* Users Table */}
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full min-w-[680px] text-left border-collapse">
              <thead>
                <tr className="border-b border-slate-200 bg-slate-50/70 text-xs font-semibold text-slate-500">
                  <th className="px-6 py-3.5">Tài khoản</th>
                  <th className="px-6 py-3.5">Vai trò</th>
                  <th className="px-6 py-3.5">Trạng thái</th>
                  <th className="px-6 py-3.5 text-right">Thao tác</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 text-sm">
                {isLoading ? (
                  <TableRowsSkeleton rows={6} columns={4} />
                ) : isError ? (
                  <tr>
                    <td colSpan={4} className="py-16 text-center text-red-600">
                      <AlertCircle className="mx-auto mb-2" size={28} />
                      <p className="text-sm font-medium mb-3">
                        Không tải được danh sách tài khoản.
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
                ) : filteredUsers.length === 0 ? (
                  <tr>
                    <td
                      colSpan={4}
                      className="py-14 text-center text-sm text-slate-400"
                    >
                      Không có tài khoản nào phù hợp bộ lọc.
                    </td>
                  </tr>
                ) : (
                  filteredUsers.map((user) => {
                    const isAdmin = String(user.role) === "Admin";
                    const isSelf = user.username === currentUsername;
                    const busy =
                      updateStatusMutation.isPending ||
                      deleteUserMutation.isPending ||
                      updateRoleMutation.isPending;
                    const roleClass =
                      roleBadgeClassMap[user.role] ||
                      "bg-slate-100 text-slate-700 border-slate-200";
                    const roleLabel =
                      roleLabelMap[user.role] ||
                      String(user.role || "Không xác định");
                    const initial = String(user.username || "U")
                      .charAt(0)
                      .toUpperCase();

                    return (
                      <tr
                        key={user.id}
                        className="hover:bg-slate-50/80 transition-colors"
                      >
                        <td className="px-6 py-4">
                          <div className="flex items-center gap-3">
                            <div className="w-9 h-9 rounded-full bg-slate-100 text-slate-700 font-bold text-xs flex items-center justify-center border border-slate-200 shrink-0">
                              {initial}
                            </div>
                            <div>
                              <p className="font-semibold text-slate-900">
                                {user.username}
                                {isSelf && (
                                  <span className="ml-2 text-[11px] font-medium text-blue-600">
                                    (Bạn)
                                  </span>
                                )}
                              </p>
                              <p className="text-xs text-slate-400 font-mono">
                                ID: #{user.id}
                              </p>
                            </div>
                          </div>
                        </td>
                        <td className="px-6 py-4">
                          {isAdmin ? (
                            <span
                              className={`inline-flex items-center px-2.5 py-1 rounded-full text-xs font-semibold border ${roleClass}`}
                            >
                              {roleLabel}
                            </span>
                          ) : (
                            <div className="relative inline-block">
                              <select
                                value={user.role}
                                disabled={busy}
                                onChange={(e) =>
                                  handleRoleChange(user, e.target.value)
                                }
                                className={`appearance-none pl-3 pr-7 py-1 rounded-full text-xs font-semibold border cursor-pointer outline-none transition-colors disabled:opacity-60 ${roleClass}`}
                              >
                                <option value="ThuKho">Thủ kho</option>
                                <option value="KeToan">Kế toán</option>
                              </select>
                              <ChevronDown
                                size={12}
                                className="absolute right-2.5 top-1/2 -translate-y-1/2 pointer-events-none opacity-70"
                              />
                            </div>
                          )}
                        </td>
                        <td className="px-6 py-4">
                          <button
                            type="button"
                            disabled={busy || isAdmin || isSelf}
                            onClick={() => handleToggleStatus(user)}
                            title={
                              isAdmin || isSelf
                                ? "Không thể khóa tài khoản Quản trị viên"
                                : "Nhấn để đổi trạng thái"
                            }
                            className={`px-3 py-1.5 rounded-lg text-xs font-semibold transition-colors disabled:opacity-60 disabled:cursor-not-allowed ${
                              user.isActive
                                ? "bg-emerald-50 text-emerald-700 hover:bg-emerald-100"
                                : "bg-amber-50 text-amber-700 hover:bg-amber-100"
                            }`}
                          >
                            {user.isActive ? "Đang hoạt động" : "Đã khóa"}
                          </button>
                        </td>
                        <td className="px-6 py-4 text-right">
                          <button
                            type="button"
                            onClick={() => handleDeleteUser(user)}
                            disabled={busy || isAdmin || isSelf}
                            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-xs font-semibold bg-slate-100 hover:bg-red-50 text-slate-700 hover:text-red-700 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
                          >
                            <Trash2 size={13} /> Xóa
                          </button>
                        </td>
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </div>

        {/* Delete Modal */}
        <Modal
          isOpen={Boolean(deleteCandidate)}
          onClose={() => setDeleteCandidate(null)}
          title="Xác nhận xóa tài khoản"
          maxWidth="max-w-md"
        >
          <div className="space-y-5">
            <div className="rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-xs font-medium text-red-700">
              Hành động này sẽ xóa vĩnh viễn tài khoản khỏi hệ thống.
            </div>
            <div>
              <p className="text-sm text-slate-600">
                Bạn có chắc chắn muốn xóa tài khoản?
              </p>
              <p className="mt-1.5 text-base font-bold text-slate-900">
                {deleteCandidate?.username || "-"}
              </p>
              <p className="text-xs text-slate-400 font-mono mt-0.5">
                ID: #{deleteCandidate?.id}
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
                  deleteUserMutation.mutate(deleteCandidate.id);
                }}
                disabled={deleteUserMutation.isPending}
                className="px-5 h-10 rounded-xl text-sm font-semibold bg-red-600 hover:bg-red-700 text-white disabled:opacity-60"
              >
                {deleteUserMutation.isPending ? "Đang xóa..." : "Xác nhận xóa"}
              </button>
            </div>
          </div>
        </Modal>

        {/* Role Change Modal */}
        <Modal
          isOpen={Boolean(roleChangeTarget)}
          onClose={() => setRoleChangeTarget(null)}
          title="Xác nhận đổi vai trò"
          maxWidth="max-w-md"
        >
          <div className="space-y-5">
            <div>
              <p className="text-sm text-slate-600">
                Thay đổi quyền truy cập cho tài khoản:
              </p>
              <p className="mt-1 text-base font-bold text-slate-900">
                {roleChangeTarget?.user?.username}
              </p>
              <div className="mt-3 flex items-center gap-2.5 text-xs font-semibold">
                <span
                  className={`px-2.5 py-1 rounded-full border ${
                    roleBadgeClassMap[roleChangeTarget?.user?.role] ||
                    "bg-slate-100 text-slate-700 border-slate-200"
                  }`}
                >
                  {roleLabelMap[roleChangeTarget?.user?.role] ||
                    roleChangeTarget?.user?.role}
                </span>
                <span className="text-slate-400">→</span>
                <span
                  className={`px-2.5 py-1 rounded-full border ${
                    roleBadgeClassMap[roleChangeTarget?.newRole] ||
                    "bg-slate-100 text-slate-700 border-slate-200"
                  }`}
                >
                  {roleLabelMap[roleChangeTarget?.newRole] ||
                    roleChangeTarget?.newRole}
                </span>
              </div>
            </div>
            <div className="flex justify-end gap-2.5 pt-3 border-t border-slate-100">
              <button
                type="button"
                onClick={() => setRoleChangeTarget(null)}
                className="px-4 h-10 rounded-xl text-sm font-semibold text-slate-600 hover:bg-slate-100"
              >
                Hủy
              </button>
              <button
                type="button"
                onClick={() => {
                  if (!roleChangeTarget) return;
                  updateRoleMutation.mutate({
                    id: roleChangeTarget.user.id,
                    role: roleChangeTarget.newRole,
                  });
                }}
                disabled={updateRoleMutation.isPending}
                className="px-5 h-10 rounded-xl text-sm font-semibold bg-blue-600 hover:bg-blue-700 text-white disabled:opacity-60"
              >
                {updateRoleMutation.isPending
                  ? "Đang lưu..."
                  : "Xác nhận đổi vai trò"}
              </button>
            </div>
          </div>
        </Modal>
      </div>
    </PageWrapper>
  );
}
