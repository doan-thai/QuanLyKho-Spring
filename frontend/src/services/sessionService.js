import axiosInstance from '../lib/axios';
import useAuthStore from '../lib/authStore';

export async function logoutSession() {
    let revoked = false;
    try {
        // Keep the Bearer credential until the server has processed revocation.
        await axiosInstance.post('/auth/logout');
        revoked = true;
    } catch {
        // The caller must distinguish local logout from confirmed server revocation.
    } finally {
        useAuthStore.getState().logout();
    }
    return revoked;
}
