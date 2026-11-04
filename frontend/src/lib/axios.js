import axios from 'axios';
import useAuthStore from './authStore';

const apiBaseUrl = import.meta.env.VITE_API_BASE_URL
  || (import.meta.env.DEV ? 'http://localhost:5000/api' : '/api');

const axiosInstance = axios.create({
  baseURL: apiBaseUrl,
  timeout: 15000,
  withCredentials: false,
  headers: { 'Content-Type': 'application/json' },
});

// Tự động gắn Token từ Zustand store vào Header
axiosInstance.interceptors.request.use(
  (config) => {
    // Never attach the credential to a request outside the configured API.
    const base = new URL(apiBaseUrl.endsWith('/') ? apiBaseUrl : `${apiBaseUrl}/`, window.location.origin);
    const target = new URL((config.url || '').replace(/^\/(?!\/)/, ''), base);
    if ((config.baseURL && config.baseURL !== apiBaseUrl) || target.origin !== base.origin
        || !target.pathname.startsWith(base.pathname)) {
      return Promise.reject(new Error('Request is outside the configured API'));
    }
    const token = useAuthStore.getState().token;
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  },
  (error) => Promise.reject(error)
);

axiosInstance.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response && error.response.status === 401) {
      useAuthStore.getState().logout();
      window.location.href = '/login';
    }
    return Promise.reject(error);
  }
);

export default axiosInstance; // Xuất ra tên axiosInstance cho thống nhất
