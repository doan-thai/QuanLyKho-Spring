import { create } from 'zustand';

// Remove credentials persisted by older releases; never hydrate them into memory.
try {
  localStorage.removeItem('syncstock-auth-storage');
} catch {
  // Authentication still works when browser storage is unavailable.
}

const useAuthStore = create((set) => ({
  token: null,
  role: null,
  username: null,
  user: null,
  isAuthenticated: false,

  setAuth: (token, role, username = null, user = null) => {
    set({ token, role, username, user, isAuthenticated: true });
  },

  logout: () => {
    set({ token: null, role: null, username: null, user: null, isAuthenticated: false });
  },
}));

export default useAuthStore;
