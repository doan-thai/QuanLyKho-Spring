import React, { useState, useEffect, useRef } from "react";
import { Navigate, useNavigate } from "react-router-dom";
import { toast } from "sonner";
import {
  Boxes,
  User,
  Lock,
  Eye,
  EyeOff,
  ArrowRight,
  AlertCircle,
  ShieldCheck,
  Activity,
  BarChart2,
} from "lucide-react";
import api from "../../lib/axios";
import useAuthStore from "../../lib/authStore";
import { extractApiErrorMessage } from "../../lib/errorUtils";

export default function Login() {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [isLoading, setIsLoading] = useState(false);
  const [errorMessage, setErrorMessage] = useState("");
  const errorAlertRef = useRef(null);

  const navigate = useNavigate();
  const { setAuth, isAuthenticated, role } = useAuthStore();
  const hasExistingSession =
    Boolean(localStorage.getItem("access_token")) &&
    Boolean(isAuthenticated) &&
    Boolean(role);

  useEffect(() => {
    if (errorMessage && errorAlertRef.current) {
      errorAlertRef.current.focus();
    }
  }, [errorMessage]);

  if (hasExistingSession) {
    return <Navigate to="/dashboard" replace />;
  }

  const handleLogin = async (e) => {
    e.preventDefault();
    if (isLoading) return;

    const trimmedUsername = username.trim();
    if (!trimmedUsername || !password) {
      const msg = "Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu.";
      setErrorMessage(msg);
      toast.error(msg);
      return;
    }

    setErrorMessage("");
    setIsLoading(true);

    try {
      const response = await api.post("/auth/login", {
        username: trimmedUsername,
        password,
      });

      const { token, role: userRole, username: responseUsername } = response.data;

      if (token) {
        setAuth(token, userRole, responseUsername || trimmedUsername);
        toast.success("Đăng nhập thành công!");
        navigate("/dashboard", { replace: true });
      }
    } catch (error) {
      const message = extractApiErrorMessage(
        error,
        "Tên đăng nhập hoặc mật khẩu không chính xác."
      );
      setErrorMessage(message);
      toast.error(message);
    } finally {
      setIsLoading(false);
    }
  };

  return (
    <div className="min-h-screen flex items-center justify-center p-4 sm:p-6 bg-[#F8FAFC] relative overflow-hidden">
      {/* Subtle decorative backdrop */}
      <div className="pointer-events-none absolute inset-0 -z-10 overflow-hidden">
        <div className="absolute -top-24 -left-24 w-96 h-96 rounded-full bg-blue-100/80 blur-3xl" />
        <div className="absolute -bottom-24 -right-24 w-[28rem] h-[28rem] rounded-full bg-indigo-100/70 blur-3xl" />
      </div>

      <div className="w-full max-w-5xl grid lg:grid-cols-12 rounded-3xl overflow-hidden bg-white border border-slate-200/90 shadow-xl shadow-slate-200/60">
        {/* Left Brand Panel */}
        <div className="hidden lg:flex lg:col-span-6 flex-col justify-between p-10 xl:p-12 bg-gradient-to-br from-blue-600 via-blue-700 to-indigo-800 text-white relative overflow-hidden">
          <div className="absolute -right-16 -bottom-16 w-72 h-72 rounded-full bg-white/10 blur-2xl" />
          <div className="absolute right-8 top-12 w-32 h-32 rounded-full bg-blue-400/20 blur-xl" />

          <div className="relative z-10">
            <div className="inline-flex items-center gap-3 mb-10">
              <div className="w-10 h-10 rounded-xl bg-white/15 backdrop-blur-md border border-white/25 flex items-center justify-center">
                <Boxes size={22} className="text-white" />
              </div>
              <div>
                <div className="text-xl font-bold tracking-tight leading-none">
                  SyncStock
                </div>
                <div className="text-xs text-blue-100 mt-1">
                  Warehouse & Inventory Platform
                </div>
              </div>
            </div>

            <h1 className="text-3xl xl:text-4xl font-bold leading-tight tracking-tight mb-4">
              Kiểm soát tồn kho chính xác theo thời gian thực.
            </h1>
            <p className="text-blue-100 text-sm xl:text-base leading-relaxed max-w-md">
              Nền tảng điều phối nhập xuất, theo dõi nhà cung cấp và trợ lý AI
              giúp đội ngũ vận hành ra quyết định nhanh và minh bạch.
            </p>
          </div>

          <div className="relative z-10 space-y-3 mt-10">
            <div className="flex items-center gap-3 p-3.5 rounded-2xl bg-white/10 backdrop-blur-md border border-white/15">
              <Activity size={18} className="text-blue-200 shrink-0" />
              <div className="text-xs sm:text-sm">
                <span className="font-semibold">Đồng bộ tồn kho tức thì</span>
                <span className="text-blue-100 block text-xs">
                  Chống âm kho bằng khóa lạc quan đa luồng
                </span>
              </div>
            </div>
            <div className="flex items-center gap-3 p-3.5 rounded-2xl bg-white/10 backdrop-blur-md border border-white/15">
              <BarChart2 size={18} className="text-blue-200 shrink-0" />
              <div className="text-xs sm:text-sm">
                <span className="font-semibold">Báo cáo & Trợ lý AI</span>
                <span className="text-blue-100 block text-xs">
                  Xuất Excel/CSV nhanh và cảnh báo thiếu hàng thông minh
                </span>
              </div>
            </div>
          </div>
        </div>

        {/* Right Form Panel */}
        <div className="lg:col-span-6 p-7 sm:p-10 xl:p-12 flex flex-col justify-center bg-white">
          <div className="max-w-sm mx-auto w-full">
            <div className="lg:hidden flex items-center gap-2.5 mb-8">
              <div className="w-9 h-9 rounded-xl bg-blue-600 text-white flex items-center justify-center">
                <Boxes size={20} />
              </div>
              <span className="text-slate-900 text-xl font-bold tracking-tight">
                SyncStock
              </span>
            </div>

            <div className="mb-7">
              <h2 className="text-2xl font-bold text-slate-900 tracking-tight">
                Đăng nhập hệ thống
              </h2>
              <p className="text-slate-500 text-sm mt-1.5">
                Nhập tài khoản được cấp để truy cập không gian làm việc.
              </p>
            </div>

            {errorMessage && (
              <div
                ref={errorAlertRef}
                role="alert"
                tabIndex={-1}
                className="mb-5 p-3.5 rounded-xl bg-red-50 border border-red-200 text-red-700 text-sm flex items-start gap-2.5 outline-none"
              >
                <AlertCircle size={18} className="shrink-0 mt-0.5 text-red-600" />
                <span>{errorMessage}</span>
              </div>
            )}

            <form className="space-y-5" onSubmit={handleLogin} noValidate>
              <div>
                <label
                  className="block text-xs font-semibold text-slate-600 mb-1.5"
                  htmlFor="username"
                >
                  Tên đăng nhập
                </label>
                <div className="relative group">
                  <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none">
                    <User
                      size={17}
                      className="text-slate-400 group-focus-within:text-blue-600 transition-colors"
                    />
                  </div>
                  <input
                    id="username"
                    type="text"
                    autoComplete="username"
                    placeholder="Ví dụ: admin"
                    value={username}
                    onChange={(e) => {
                      setUsername(e.target.value);
                      if (errorMessage) setErrorMessage("");
                    }}
                    className="w-full h-11 bg-slate-50 border border-slate-200 focus:bg-white focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 rounded-xl pl-10 pr-4 text-sm font-medium text-slate-900 outline-none transition-colors"
                  />
                </div>
              </div>

              <div>
                <label
                  className="block text-xs font-semibold text-slate-600 mb-1.5"
                  htmlFor="password"
                >
                  Mật khẩu
                </label>
                <div className="relative group">
                  <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none">
                    <Lock
                      size={17}
                      className="text-slate-400 group-focus-within:text-blue-600 transition-colors"
                    />
                  </div>
                  <input
                    id="password"
                    type={showPassword ? "text" : "password"}
                    autoComplete="current-password"
                    placeholder="Nhập mật khẩu"
                    value={password}
                    onChange={(e) => {
                      setPassword(e.target.value);
                      if (errorMessage) setErrorMessage("");
                    }}
                    className="w-full h-11 bg-slate-50 border border-slate-200 focus:bg-white focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 rounded-xl pl-10 pr-11 text-sm font-medium text-slate-900 outline-none transition-colors"
                  />
                  <button
                    type="button"
                    aria-label={showPassword ? "Ẩn mật khẩu" : "Hiện mật khẩu"}
                    onClick={() => setShowPassword((prev) => !prev)}
                    className="absolute inset-y-0 right-0 pr-3.5 flex items-center text-slate-400 hover:text-slate-700 transition-colors"
                  >
                    {showPassword ? <EyeOff size={17} /> : <Eye size={17} />}
                  </button>
                </div>
              </div>

              <button
                disabled={isLoading}
                type="submit"
                className="w-full h-11 rounded-xl bg-blue-600 hover:bg-blue-700 active:scale-[0.99] text-white font-semibold text-sm shadow-sm shadow-blue-600/20 transition-colors flex items-center justify-center gap-2 disabled:opacity-60 disabled:cursor-not-allowed"
              >
                <span>{isLoading ? "Đang xác thực..." : "Đăng nhập"}</span>
                {!isLoading && <ArrowRight size={17} />}
              </button>
            </form>

            <div className="mt-8 pt-6 border-t border-slate-100 flex items-center justify-center gap-2 text-xs text-slate-400">
              <ShieldCheck size={15} className="text-emerald-500" />
              <span>Xác thực bảo mật JWT & Phân quyền theo vai trò</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
