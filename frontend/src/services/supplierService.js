import axiosInstance from '../lib/axios';

export const supplierService = {
    getAll: async (params = {}) => await axiosInstance.get('/supplier', { params }),

    create: async (data) => await axiosInstance.post('/supplier', data),

    getById: async (id) => await axiosInstance.get(`/supplier/${id}`),

    update: async (id, data) => await axiosInstance.put(`/supplier/${id}`, data),

    delete: async (id) => await axiosInstance.delete(`/supplier/${id}`),

    getCategories: async () => {
        const response = await axiosInstance.get('/supplier');
        const list = Array.isArray(response.data) ? response.data : [];
        return Array.from(
            new Set(
                list
                    .map((item) => item?.address ?? item?.Address)
                    .filter((value) => typeof value === 'string' && value.trim() !== '')
            )
        );
    },

    getAnalytics: async (params = {}) => await axiosInstance.get('/supplier/analytics', { params })
};
