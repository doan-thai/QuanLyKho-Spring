import React, { Suspense, lazy } from "react";
import { BrowserRouter, Navigate, Route, Routes } from "react-router-dom";
import DashboardLayout from "./components/layout/DashboardLayout";
import ProtectedRoute from "./components/auth/ProtectedRoute";
import { Skeleton } from "./components/ui/Skeleton";

const Dashboard = lazy(() => import("./features/dashboard/Dashboard"));
const Reports = lazy(() => import("./features/dashboard/Reports"));
const ProductList = lazy(() => import("./features/inventory/ProductList"));
const SupplierList = lazy(() => import("./features/suppliers/SupplierList"));
const UserManagement = lazy(() => import("./features/admin/UserManagement"));
const StockIn = lazy(() => import("./features/transactions/StockIn"));
const StockInHistory = lazy(() =>
  import("./features/transactions/StockInHistory")
);
const StockOut = lazy(() => import("./features/transactions/StockOut"));
const Profile = lazy(() => import("./features/account/Profile"));
const Login = lazy(() => import("./features/auth/Login"));

function RouteFallback() {
  return (
    <div className="w-full space-y-5 py-2">
      <div className="space-y-2">
        <Skeleton className="h-7 w-52" />
        <Skeleton className="h-4 w-80 max-w-full" />
      </div>
      <div className="bg-white rounded-2xl border border-slate-200 p-6 space-y-4">
        <Skeleton className="h-10 w-full" />
        <Skeleton className="h-64 w-full" />
      </div>
    </div>
  );
}

export default function App() {
  return (
    <BrowserRouter>
      <Suspense fallback={<RouteFallback />}>
        <Routes>
          <Route path="/login" element={<Login />} />

          <Route
            element={
              <ProtectedRoute allowedRoles={["Admin", "ThuKho", "KeToan"]} />
            }
          >
            <Route path="/" element={<DashboardLayout />}>
              <Route index element={<Navigate to="/dashboard" replace />} />

              {/* CÁC TRANG DÙNG CHUNG */}
              <Route path="dashboard" element={<Dashboard />} />
              <Route path="products" element={<ProductList />} />
              <Route path="suppliers" element={<SupplierList />} />
              <Route path="stock-history" element={<StockInHistory />} />
              <Route path="profile" element={<Profile />} />

              {/* CÁC TRANG CỦA ADMIN & THỦ KHO */}
              <Route
                element={<ProtectedRoute allowedRoles={["Admin", "ThuKho"]} />}
              >
                <Route path="stock-in" element={<StockIn />} />
                <Route path="stock-out" element={<StockOut />} />
              </Route>

              {/* TRANG CỦA ADMIN & KẾ TOÁN */}
              <Route
                element={<ProtectedRoute allowedRoles={["Admin", "KeToan"]} />}
              >
                <Route path="reports" element={<Reports />} />
              </Route>

              {/* TRANG CHỈ DÀNH CHO ADMIN */}
              <Route element={<ProtectedRoute allowedRoles={["Admin"]} />}>
                <Route path="users" element={<UserManagement />} />
              </Route>
            </Route>
          </Route>

          <Route path="*" element={<Navigate to="/login" replace />} />
        </Routes>
      </Suspense>
    </BrowserRouter>
  );
}
