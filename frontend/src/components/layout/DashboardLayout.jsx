import React, { useState, useRef, useEffect } from "react";
import { Outlet, Link, useLocation, useNavigate } from "react-router-dom";
import { motion as Motion, AnimatePresence } from "framer-motion";
import {
  LayoutDashboard,
  Package,
  ArrowDownToLine,
  ArrowUpFromLine,
  History,
  Truck,
  BarChart3,
  Users,
  UserCircle2,
  LogOut,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Menu,
  MessageSquare,
  Send,
  X,
  Bot,
  Loader2,
  Sparkles,
  Boxes,
} from "lucide-react";
import useAuthStore from "../../lib/authStore";
import { authService } from "../../services/authService";
import { aiService } from "../../services/aiService";

const ROLE_META = {
  Admin: {
    label: "Quản trị viên",
    badgeClass: "bg-violet-50 text-violet-700 border-violet-200",
  },
  ThuKho: {
    label: "Thủ kho",
    badgeClass: "bg-blue-50 text-blue-700 border-blue-200",
  },
  KeToan: {
    label: "Kế toán",
    badgeClass: "bg-amber-50 text-amber-700 border-amber-200",
  },
};

const NAV_GROUPS = [
  {
    group: "Tổng quan",
    items: [
      {
        name: "Tổng quan",
        path: "/dashboard",
        icon: LayoutDashboard,
        roles: ["Admin", "ThuKho", "KeToan"],
      },
    ],
  },
  {
    group: "Vận hành kho",
    items: [
      {
        name: "Sản phẩm",
        path: "/products",
        icon: Package,
        roles: ["Admin", "ThuKho", "KeToan"],
      },
      {
        name: "Nhập kho",
        path: "/stock-in",
        icon: ArrowDownToLine,
        roles: ["Admin", "ThuKho"],
      },
      {
        name: "Xuất kho",
        path: "/stock-out",
        icon: ArrowUpFromLine,
        roles: ["Admin", "ThuKho"],
      },
      {
        name: "Lịch sử kho",
        path: "/stock-history",
        icon: History,
        roles: ["Admin", "ThuKho", "KeToan"],
      },
    ],
  },
  {
    group: "Đối tác & Báo cáo",
    items: [
      {
        name: "Nhà cung cấp",
        path: "/suppliers",
        icon: Truck,
        roles: ["Admin", "ThuKho", "KeToan"],
      },
      {
        name: "Báo cáo",
        path: "/reports",
        icon: BarChart3,
        roles: ["Admin", "KeToan"],
      },
    ],
  },
  {
    group: "Hệ thống",
    items: [
      {
        name: "Tài khoản",
        path: "/users",
        icon: Users,
        roles: ["Admin"],
      },
    ],
  },
];

const PAGE_TITLES = {
  "/dashboard": "Tổng quan vận hành",
  "/products": "Danh mục sản phẩm",
  "/stock-in": "Lập phiếu nhập kho",
  "/stock-out": "Lập phiếu xuất kho",
  "/stock-history": "Nhật ký giao dịch kho",
  "/suppliers": "Quản lý nhà cung cấp",
  "/reports": "Báo cáo & Thống kê",
  "/users": "Quản lý tài khoản",
  "/profile": "Hồ sơ cá nhân",
};

export default function DashboardLayout() {
  const location = useLocation();
  const navigate = useNavigate();
  const { logout, role, username } = useAuthStore();

  const [isSidebarCollapsed, setIsSidebarCollapsed] = useState(false);
  const [isMobileMenuOpen, setIsMobileMenuOpen] = useState(false);
  const [isProfileOpen, setIsProfileOpen] = useState(false);
  const profileRef = useRef(null);

  // AI Chatbot state
  const [isChatOpen, setIsChatOpen] = useState(false);
  const [chatInput, setChatInput] = useState("");
  const [isAsking, setIsAsking] = useState(false);
  const [chatMessages, setChatMessages] = useState([
    {
      id: "welcome-msg",
      role: "assistant",
      text: "Xin chào! Tôi là trợ lý SyncStock AI. Bạn cần kiểm tra tồn kho, cảnh báo thiếu hàng hay tóm tắt nhanh?",
    },
  ]);
  const scrollRef = useRef(null);
  const isMountedRef = useRef(true);

  useEffect(() => {
    isMountedRef.current = true;
    return () => {
      isMountedRef.current = false;
    };
  }, []);

  useEffect(() => {
    if (scrollRef.current) {
      scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
    }
  }, [chatMessages, isChatOpen]);

  useEffect(() => {
    const handleClickOutside = (event) => {
      if (profileRef.current && !profileRef.current.contains(event.target)) {
        setIsProfileOpen(false);
      }
    };
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        setIsProfileOpen(false);
        setIsMobileMenuOpen(false);
        setIsChatOpen(false);
      }
    };
    document.addEventListener("mousedown", handleClickOutside);
    window.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("mousedown", handleClickOutside);
      window.removeEventListener("keydown", handleKeyDown);
    };
  }, []);

  const appendMessage = (msgRole, text) => {
    setChatMessages((prev) => [
      ...prev,
      { id: `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`, role: msgRole, text },
    ]);
  };

  const handleAskAi = async (event) => {
    event.preventDefault();
    const question = chatInput.trim();
    if (!question || isAsking) return;

    appendMessage("user", question);
    setChatInput("");
    setIsAsking(true);

    try {
      const response = await aiService.ask(question);
      const answer =
        response?.data?.answer ||
        "Tôi chưa thể xử lý yêu cầu lúc này, bạn thử hỏi lại nhé!";
      if (isMountedRef.current) {
        appendMessage("assistant", answer);
      }
    } catch {
      if (isMountedRef.current) {
        appendMessage("assistant", "Không thể kết nối đến AI Service lúc này.");
      }
    } finally {
      if (isMountedRef.current) {
        setIsAsking(false);
      }
    }
  };

  const handleQuickSummary = async () => {
    if (isAsking) return;
    appendMessage("user", "Tóm tắt tình hình tồn kho hiện tại");
    setIsAsking(true);

    try {
      const response = await aiService.summary();
      const answer =
        response?.data?.answer || "Chưa nhận được tóm tắt từ hệ thống AI.";
      if (isMountedRef.current) {
        appendMessage("assistant", answer);
      }
    } catch {
      if (isMountedRef.current) {
        appendMessage("assistant", "Không thể lấy tóm tắt tồn kho từ AI Service.");
      }
    } finally {
      if (isMountedRef.current) {
        setIsAsking(false);
      }
    }
  };

  const handleLogout = async () => {
    setIsProfileOpen(false);
    try {
      await authService.logout();
    } catch {
      // Vẫn tiếp tục xóa phiên phía client ngay cả khi request logout lỗi
    }
    logout();
    navigate("/login", { replace: true });
  };

  const visibleGroups = NAV_GROUPS.map((group) => ({
    ...group,
    items: group.items.filter((item) => role && item.roles.includes(role)),
  })).filter((group) => group.items.length > 0);

  const roleMeta = ROLE_META[role] || {
    label: role || "Nhân viên",
    badgeClass: "bg-slate-100 text-slate-700 border-slate-200",
  };
  const displayUsername = username || "Người dùng";
  const avatarInitial = displayUsername.charAt(0).toUpperCase();
  const currentPageTitle = PAGE_TITLES[location.pathname] || "SyncStock";

  const renderNavContent = (collapsed = false, layoutPrefix = "desktop") => (
    <div className="flex flex-col h-full">
      {/* Brand */}
      <div
        className={`h-16 flex items-center border-b border-slate-200/80 px-4 ${
          collapsed ? "justify-center" : "justify-between"
        }`}
      >
        <Link
          to="/dashboard"
          onClick={() => setIsMobileMenuOpen(false)}
          className="flex items-center gap-3 min-w-0"
        >
          <div className="w-9 h-9 rounded-xl bg-gradient-to-br from-blue-600 to-indigo-600 text-white flex items-center justify-center shadow-sm shrink-0">
            <Boxes size={19} />
          </div>
          {!collapsed && (
            <div className="min-w-0">
              <div className="text-base font-bold tracking-tight text-slate-900 leading-none">
                SyncStock
              </div>
              <div className="text-[11px] font-medium text-slate-500 mt-1 truncate">
                Quản lý kho thông minh
              </div>
            </div>
          )}
        </Link>

        <button
          type="button"
          onClick={() => setIsSidebarCollapsed((prev) => !prev)}
          aria-label={collapsed ? "Mở rộng thanh bên" : "Thu gọn thanh bên"}
          className="hidden lg:inline-flex p-1.5 rounded-lg text-slate-400 hover:text-slate-700 hover:bg-slate-100 transition-colors"
        >
          {collapsed ? <ChevronRight size={16} /> : <ChevronLeft size={16} />}
        </button>
      </div>

      {/* Navigation Groups */}
      <nav className="flex-1 overflow-y-auto py-4 px-3 space-y-5">
        {visibleGroups.map((group) => (
          <div key={group.group}>
            {!collapsed && (
              <div className="px-3 mb-1.5 text-[11px] font-semibold text-slate-400 tracking-wide">
                {group.group}
              </div>
            )}
            <div className="space-y-1">
              {group.items.map((item) => {
                const Icon = item.icon;
                const isActive = location.pathname === item.path;
                return (
                  <Link
                    key={item.path}
                    to={item.path}
                    onClick={() => setIsMobileMenuOpen(false)}
                    title={collapsed ? item.name : undefined}
                    className={`relative z-0 group flex items-center gap-3 px-3 py-2.5 rounded-xl text-sm font-medium transition-colors duration-150 ${
                      collapsed ? "justify-center" : ""
                    } ${
                      isActive
                        ? "text-blue-700 font-semibold"
                        : "text-slate-600 hover:bg-slate-100/80 hover:text-slate-900"
                    }`}
                  >
                    {isActive && (
                      <Motion.span
                        layoutId={`${layoutPrefix}-nav-pill`}
                        transition={{ type: "spring", stiffness: 520, damping: 38 }}
                        className="absolute inset-0 rounded-xl bg-blue-50 ring-1 ring-blue-600/15 shadow-sm -z-10"
                      />
                    )}
                    <Icon
                      size={18}
                      className={`shrink-0 transition-colors ${
                        isActive
                          ? "text-blue-600"
                          : "text-slate-400 group-hover:text-slate-700"
                      }`}
                    />
                    {!collapsed && <span className="truncate">{item.name}</span>}
                  </Link>
                );
              })}
            </div>
          </div>
        ))}
      </nav>

      {/* Sidebar footer user pill */}
      {!collapsed && (
        <div className="p-3 border-t border-slate-200/80">
          <Link
            to="/profile"
            onClick={() => setIsMobileMenuOpen(false)}
            className="flex items-center gap-3 p-2.5 rounded-xl bg-slate-50 hover:bg-slate-100 transition-colors border border-slate-200/70"
          >
            <div className="w-8 h-8 rounded-full bg-blue-600 text-white text-xs font-bold flex items-center justify-center shrink-0">
              {avatarInitial}
            </div>
            <div className="min-w-0 flex-1">
              <p className="text-xs font-semibold text-slate-900 truncate">
                {displayUsername}
              </p>
              <p className="text-[11px] text-slate-500 truncate">
                {roleMeta.label}
              </p>
            </div>
          </Link>
        </div>
      )}
    </div>
  );

  return (
    <div className="flex min-h-screen bg-[#F8FAFC] text-slate-900">
      {/* Desktop Sidebar */}
      <aside
        className={`hidden lg:flex flex-col fixed inset-y-0 left-0 z-40 bg-white border-r border-slate-200/90 transition-[width] duration-200 ease-out ${
          isSidebarCollapsed ? "w-20" : "w-64"
        }`}
      >
        {renderNavContent(isSidebarCollapsed, "desktop")}
      </aside>

      {/* Mobile Drawer Backdrop & Sidebar */}
      <AnimatePresence>
        {isMobileMenuOpen && (
          <Motion.div
            key="mobile-drawer"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.16, ease: "easeOut" }}
            className="fixed inset-0 z-50 lg:hidden flex"
          >
            <div
              onClick={() => setIsMobileMenuOpen(false)}
              className="fixed inset-0 bg-slate-900/45"
            />
            <Motion.aside
              initial={{ x: -280 }}
              animate={{ x: 0 }}
              exit={{ x: -280 }}
              transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
              className="transform-gpu will-change-transform relative w-64 max-w-[80vw] bg-white h-full shadow-2xl border-r border-slate-200 z-10"
            >
              {renderNavContent(false, "mobile")}
            </Motion.aside>
          </Motion.div>
        )}
      </AnimatePresence>

      {/* Main Content */}
      <div
        className={`flex-1 flex flex-col min-w-0 transition-[margin-left] duration-200 ease-out ${
          isSidebarCollapsed ? "lg:ml-20" : "lg:ml-64"
        }`}
      >
        <header className="sticky top-0 z-30 h-16 glass-surface border-b border-slate-200/80 px-4 sm:px-6 lg:px-8 flex items-center justify-between gap-4">
          <div className="flex items-center gap-3 min-w-0">
            <button
              type="button"
              onClick={() => setIsMobileMenuOpen(true)}
              aria-label="Mở menu điều hướng"
              className="lg:hidden p-2 rounded-xl text-slate-600 hover:bg-slate-100 transition-colors"
            >
              <Menu size={20} />
            </button>
            <h1 className="text-base sm:text-lg font-bold text-slate-900 tracking-tight truncate">
              {currentPageTitle}
            </h1>
          </div>

          {/* Profile Menu */}
          <div className="relative" ref={profileRef}>
            <button
              type="button"
              onClick={() => setIsProfileOpen((prev) => !prev)}
              className="flex items-center gap-2.5 py-1.5 pl-2 pr-3 rounded-full bg-white hover:bg-slate-50 border border-slate-200/90 shadow-sm transition-colors duration-150"
            >
              <div className="w-7 h-7 rounded-full bg-blue-600 text-white text-xs font-bold flex items-center justify-center">
                {avatarInitial}
              </div>
              <div className="hidden sm:flex items-center gap-2">
                <span className="text-xs font-semibold text-slate-800 max-w-[120px] truncate">
                  {displayUsername}
                </span>
                <span
                  className={`text-[11px] font-semibold px-2 py-0.5 rounded-full border ${roleMeta.badgeClass}`}
                >
                  {roleMeta.label}
                </span>
              </div>
              <ChevronDown
                size={15}
                className={`text-slate-400 transition-transform duration-150 ${
                  isProfileOpen ? "rotate-180" : ""
                }`}
              />
            </button>

            <AnimatePresence>
              {isProfileOpen && (
                <Motion.div
                  key="profile-dropdown"
                  initial={{ opacity: 0, scale: 0.98, y: -4 }}
                  animate={{ opacity: 1, scale: 1, y: 0 }}
                  exit={{ opacity: 0, scale: 0.98, y: -4 }}
                  transition={{ duration: 0.12, ease: "easeOut" }}
                  className="transform-gpu will-change-transform origin-top-right absolute right-0 mt-2 w-56 bg-white rounded-2xl shadow-xl border border-slate-200/90 py-1.5 z-50"
                >
                  <div className="px-4 py-2.5 border-b border-slate-100 sm:hidden">
                    <p className="text-xs font-semibold text-slate-900 truncate">
                      {displayUsername}
                    </p>
                    <p className="text-[11px] text-slate-500">{roleMeta.label}</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => {
                      setIsProfileOpen(false);
                      navigate("/profile");
                    }}
                    className="w-full flex items-center gap-2.5 px-4 py-2.5 text-sm font-medium text-slate-700 hover:bg-slate-50 text-left transition-colors"
                  >
                    <UserCircle2 size={16} className="text-slate-400" />
                    Hồ sơ cá nhân
                  </button>
                  <button
                    type="button"
                    onClick={handleLogout}
                    className="w-full flex items-center gap-2.5 px-4 py-2.5 text-sm font-medium text-red-600 hover:bg-red-50 text-left transition-colors"
                  >
                    <LogOut size={16} />
                    Đăng xuất
                  </button>
                </Motion.div>
              )}
            </AnimatePresence>
          </div>
        </header>

        <main className="flex-1 p-4 sm:p-6 lg:p-8 max-w-[1600px] w-full mx-auto">
          <Outlet />
        </main>
      </div>

      {/* Floating AI Assistant */}
      <div className="fixed bottom-5 right-5 z-50 flex flex-col items-end gap-3">
        <AnimatePresence>
          {isChatOpen && (
            <Motion.div
              key="ai-chat-panel"
              initial={{ opacity: 0, scale: 0.98, y: 8 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.98, y: 6 }}
              transition={{ duration: 0.15, ease: [0.16, 1, 0.3, 1] }}
              className="transform-gpu will-change-transform origin-bottom-right w-[360px] max-w-[calc(100vw-2.5rem)] h-[500px] max-h-[75vh] bg-white rounded-2xl shadow-2xl border border-slate-200 flex flex-col overflow-hidden"
            >
            {/* Chat Header */}
            <div className="bg-gradient-to-r from-blue-600 to-indigo-600 px-4 py-3.5 text-white flex items-center justify-between">
              <div className="flex items-center gap-3">
                <div className="w-9 h-9 bg-white/20 rounded-full flex items-center justify-center">
                  <Bot size={20} />
                </div>
                <div>
                  <p className="font-semibold text-sm leading-none">
                    SyncStock AI
                  </p>
                  <div className="flex items-center gap-1.5 mt-1">
                    <span className="w-2 h-2 bg-emerald-400 rounded-full" />
                    <span className="text-[11px] text-blue-100 font-medium">
                      Trợ lý kho thời gian thực
                    </span>
                  </div>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setIsChatOpen(false)}
                aria-label="Đóng trợ lý AI"
                className="hover:bg-white/15 p-1.5 rounded-lg transition-colors"
              >
                <X size={18} />
              </button>
            </div>

            {/* Quick action chips */}
            <div className="px-3 py-2 bg-slate-50 border-b border-slate-100 flex items-center gap-2 overflow-x-auto">
              <button
                type="button"
                disabled={isAsking}
                onClick={handleQuickSummary}
                className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-white border border-slate-200 hover:border-blue-300 hover:bg-blue-50 text-xs font-medium text-slate-700 whitespace-nowrap transition-colors disabled:opacity-50"
              >
                <Sparkles size={12} className="text-blue-600" />
                Tóm tắt tồn kho
              </button>
              <button
                type="button"
                disabled={isAsking}
                onClick={() => setChatInput("Sản phẩm nào đang sắp hết hàng?")}
                className="inline-flex items-center px-2.5 py-1 rounded-full bg-white border border-slate-200 hover:border-blue-300 hover:bg-blue-50 text-xs font-medium text-slate-700 whitespace-nowrap transition-colors disabled:opacity-50"
              >
                Hàng sắp hết?
              </button>
            </div>

            {/* Messages */}
            <div
              ref={scrollRef}
              className="flex-1 p-4 overflow-y-auto space-y-3 bg-slate-50/70"
            >
              {chatMessages.map((msg) => (
                <div
                  key={msg.id}
                  className={`flex ${
                    msg.role === "user" ? "justify-end" : "justify-start"
                  }`}
                >
                  <div
                    className={`max-w-[85%] px-3.5 py-2.5 rounded-2xl text-sm leading-relaxed whitespace-pre-line ${
                      msg.role === "user"
                        ? "bg-blue-600 text-white rounded-br-sm shadow-sm"
                        : "bg-white text-slate-700 border border-slate-200/80 rounded-bl-sm shadow-sm"
                    }`}
                  >
                    {msg.text}
                  </div>
                </div>
              ))}
              {isAsking && (
                <div className="flex justify-start">
                  <div className="bg-white px-3.5 py-2.5 rounded-2xl rounded-bl-sm border border-slate-200/80 shadow-sm flex items-center gap-2 text-xs text-slate-500">
                    <Loader2 size={15} className="animate-spin text-blue-600" />
                    Đang phân tích dữ liệu kho...
                  </div>
                </div>
              )}
            </div>

            {/* Chat Form */}
            <form
              onSubmit={handleAskAi}
              className="p-3 bg-white border-t border-slate-100 flex items-center gap-2"
            >
              <input
                value={chatInput}
                onChange={(e) => setChatInput(e.target.value)}
                placeholder="Hỏi AI về tồn kho, mã hàng..."
                className="flex-1 h-10 bg-slate-50 border border-slate-200 rounded-xl px-3.5 text-sm text-slate-800 outline-none focus:bg-white focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 transition-colors"
              />
              <button
                disabled={isAsking || !chatInput.trim()}
                type="submit"
                aria-label="Gửi câu hỏi"
                className="h-10 w-10 bg-blue-600 text-white rounded-xl flex items-center justify-center hover:bg-blue-700 transition-colors disabled:opacity-50 shrink-0"
              >
                <Send size={16} />
              </button>
            </form>
            </Motion.div>
          )}
        </AnimatePresence>

        <button
          type="button"
          onClick={() => setIsChatOpen((prev) => !prev)}
          aria-label={isChatOpen ? "Đóng trợ lý AI" : "Mở trợ lý AI"}
          className={`relative w-14 h-14 rounded-full shadow-lg flex items-center justify-center transition-[transform,background-color,color,box-shadow] duration-200 hover:scale-105 active:scale-95 ${
            isChatOpen
              ? "bg-slate-800 text-white"
              : "bg-blue-600 hover:bg-blue-700 text-white shadow-blue-600/30"
          }`}
        >
          {isChatOpen ? <X size={22} /> : <MessageSquare size={22} />}
          {!isChatOpen && (
            <span className="absolute top-0.5 right-0.5 inline-flex rounded-full h-3 w-3 bg-orange-500 border-2 border-white" />
          )}
        </button>
      </div>
    </div>
  );
}
