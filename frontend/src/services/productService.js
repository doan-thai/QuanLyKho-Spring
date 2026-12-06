import axiosInstance from '../lib/axios';

export const productService = {
    // Lấy sản phẩm theo API phân trang: /api/inventory/product
    getAll: async (params = {}) => {
        return await axiosInstance.get('/inventory/product', { params });
    },

    // Lấy danh sách danh mục & đơn vị tính distinct: /api/inventory/product/options
    getOptions: async () => {
        return await axiosInstance.get('/inventory/product/options');
    },
    
    // Thêm sản phẩm mới
    create: async (data) => {
        return await axiosInstance.post('/inventory/product', data);
    },

    // Cập nhật sản phẩm
    update: async (id, data) => {
        return await axiosInstance.put(`/inventory/product/${id}`, data);
    },

    // Xóa sản phẩm
    delete: async (id) => {
        return await axiosInstance.delete(`/inventory/product/${id}`);
    },

    // Upload ảnh sản phẩm: POST /api/inventory/product/upload
    uploadImage: async (file) => {
        const formData = new FormData();
        formData.append('file', file);
        return await axiosInstance.post('/inventory/product/upload', formData, {
            headers: { 'Content-Type': 'multipart/form-data' }
        });
    },
};