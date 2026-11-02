import React from 'react';
import { Navigate, Outlet } from 'react-router-dom';
import useAuthStore from '../../lib/authStore';

const ProtectedRoute = ({ allowedRoles = [] }) => {
  const token = useAuthStore((state) => state.token);
  const effectiveRole = useAuthStore((state) => state.role);

  if (!token) {
    return <Navigate to="/login" replace />;
  }

  if (allowedRoles.length > 0 && !effectiveRole) {
    return <Navigate to="/login" replace />;
  }

  if (allowedRoles.length > 0 && !allowedRoles.includes(effectiveRole)) {
    return <Navigate to="/dashboard" replace />;
  }

  return <Outlet />;
};

export default ProtectedRoute;
