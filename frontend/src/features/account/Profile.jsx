import React from "react";
import { User, Shield, Building2, CheckCircle2, Info } from "lucide-react";
import PageWrapper from "../../components/layout/PageWrapper";
import useAuthStore from "../../lib/authStore";

const ROLE_CONFIG = {
  Admin: {
    title: "Quản trị viên",
    badgeClass: "bg-violet-50 text-violet-700 border-violet-200",
    avatarBg: "bg-violet-600",
    permissions: [
      "Quản lý người dùng & phân quyền tài khoản",
      "Quản lý danh mục sản phẩm, nhập kho & xuất kho",
      "Quản lý nhà cung cấp & phân tích điểm uy tín",
      "Xem báo cáo tài chính & xuất Excel/CSV",
      "Sử dụng trợ lý SyncStock AI",
    ],
  },
  ThuKho: {
    title: "Thủ kho",
    badgeClass: "bg-blue-50 text-blue-700 border-blue-200",
    avatarBg: "bg-blue-600",
    permissions: [
      "Xem & cập nhật danh mục sản phẩm, tải ảnh sản phẩm",
      "Tạo phiếu nhập kho & phiếu xuất kho",
      "Quản lý thông tin nhà cung cấp",
      "Tra cứu nhật ký giao dịch kho & dùng trợ lý AI",
    ],
  },
  KeToan: {
    title: "Kế toán",
    badgeClass: "bg-amber-50 text-amber-700 border-amber-200",
    avatarBg: "bg-amber-600",
    permissions: [
      "Xem báo cáo doanh thu, chi phí & lợi nhuận",
      "Xuất báo cáo tồn kho, nhập/xuất ra Excel (.xlsx) & CSV",
      "Tra cứu sản phẩm, tồn kho, lịch sử & phân tích nhà cung cấp",
      "Sử dụng trợ lý SyncStock AI",
    ],
  },
};

export default function Profile() {
  const { role, username } = useAuthStore();
  const displayName = username || "Không xác định";
  const initial = displayName.charAt(0).toUpperCase();
  const roleInfo = ROLE_CONFIG[role] || {
    title: role || "Người dùng",
    badgeClass: "bg-slate-100 text-slate-700 border-slate-200",
    avatarBg: "bg-slate-700",
    permissions: ["Truy cập hệ thống theo quyền được cấp"],
  };

  return (
    <PageWrapper>
      <div className="max-w-5xl mx-auto space-y-6">
        <div>
          <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
            Hồ sơ tài khoản
          </h2>
          <p className="text-sm text-slate-500 mt-1">
            Thông tin định danh và phạm vi quyền hạn của bạn trên SyncStock.
          </p>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          {/* Identity Card */}
          <div className="lg:col-span-4 bg-white p-6 rounded-2xl border border-slate-200 shadow-sm flex flex-col items-center text-center">
            <div
              className={`w-24 h-24 rounded-full ${roleInfo.avatarBg} text-white text-3xl font-bold flex items-center justify-center shadow-md mb-4`}
            >
              {initial}
            </div>
            <h3 className="text-lg font-bold text-slate-900">{displayName}</h3>
            <p className="text-xs text-slate-500 mt-0.5 mb-4">
              Tài khoản nội bộ SyncStock
            </p>
            <span
              className={`inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full text-xs font-semibold border ${roleInfo.badgeClass}`}
            >
              <Shield size={14} />
              {roleInfo.title}
            </span>
          </div>

          {/* Account Details & Permissions */}
          <div className="lg:col-span-8 space-y-6">
            <div className="bg-white p-6 rounded-2xl border border-slate-200 shadow-sm">
              <h3 className="text-sm font-semibold text-slate-900 pb-3 mb-5 border-b border-slate-100">
                Thông tin định danh
              </h3>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <div>
                  <label className="block text-xs font-semibold text-slate-500 mb-1.5">
                    Tên đăng nhập
                  </label>
                  <div className="relative">
                    <User
                      size={16}
                      className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
                    />
                    <input
                      type="text"
                      value={displayName}
                      readOnly
                      className="w-full h-10 bg-slate-50 border border-slate-200 rounded-xl pl-10 pr-3 text-sm font-medium text-slate-700 outline-none cursor-default"
                    />
                  </div>
                </div>

                <div>
                  <label className="block text-xs font-semibold text-slate-500 mb-1.5">
                    Vai trò hệ thống
                  </label>
                  <div className="relative">
                    <Shield
                      size={16}
                      className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
                    />
                    <input
                      type="text"
                      value={roleInfo.title}
                      readOnly
                      className="w-full h-10 bg-slate-50 border border-slate-200 rounded-xl pl-10 pr-3 text-sm font-medium text-slate-700 outline-none cursor-default"
                    />
                  </div>
                </div>

                <div className="sm:col-span-2">
                  <label className="block text-xs font-semibold text-slate-500 mb-1.5">
                    Đơn vị trực thuộc
                  </label>
                  <div className="relative">
                    <Building2
                      size={16}
                      className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"
                    />
                    <input
                      type="text"
                      value="Hệ thống Kho trung tâm SyncStock"
                      readOnly
                      className="w-full h-10 bg-slate-50 border border-slate-200 rounded-xl pl-10 pr-3 text-sm font-medium text-slate-700 outline-none cursor-default"
                    />
                  </div>
                </div>
              </div>

              <div className="mt-5 p-3.5 rounded-xl bg-blue-50/70 border border-blue-100 flex items-start gap-2.5">
                <Info size={16} className="text-blue-600 shrink-0 mt-0.5" />
                <p className="text-xs text-slate-600 leading-relaxed">
                  Thông tin tài khoản và phân quyền được quản trị viên thiết lập
                  tập trung. Liên hệ Admin nếu bạn cần điều chỉnh vai trò.
                </p>
              </div>
            </div>

            <div className="bg-white p-6 rounded-2xl border border-slate-200 shadow-sm">
              <h3 className="text-sm font-semibold text-slate-900 pb-3 mb-4 border-b border-slate-100">
                Quyền hạn hiện tại
              </h3>
              <ul className="space-y-2.5">
                {roleInfo.permissions.map((perm) => (
                  <li
                    key={perm}
                    className="flex items-start gap-2.5 text-sm text-slate-700"
                  >
                    <CheckCircle2
                      size={16}
                      className="text-emerald-500 shrink-0 mt-0.5"
                    />
                    <span>{perm}</span>
                  </li>
                ))}
              </ul>
            </div>
          </div>
        </div>
      </div>
    </PageWrapper>
  );
}
