import axios from "axios";

const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL || undefined,
  timeout: 15000,
});

api.interceptors.request.use((request) => {
  const token = sessionStorage.getItem("tarpets-session-token");
  const catalogRequest = request.url === "/api/cart-quote" || request.method === "get" && /^\/api\/(products(?:\/|$)|checkout-mode$)/.test(request.url);
  if (token && !catalogRequest && !["/api/login", "/api/register"].includes(request.url)) {
    request.headers.Authorization = `Bearer ${token}`;
  }
  return request;
});

api.interceptors.response.use((response) => response, (error) => {
  const token = sessionStorage.getItem("tarpets-session-token");
  if (token && error.response?.status === 401 && error.config?.headers?.Authorization === "Bearer " + token) {
    window.dispatchEvent(new Event("tarpets-session-expired"));
  }
  return Promise.reject(error);
});

export default api;
