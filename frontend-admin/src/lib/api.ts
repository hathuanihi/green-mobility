import axios, { AxiosRequestConfig } from "axios";

export const API_BASE_URL =
  process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080/api/v1";

export function getFullMediaUrl(path?: string): string {
  if (!path) return "";
  if (path.startsWith("http://") || path.startsWith("https://")) {
    return path;
  }
  return `${API_BASE_URL}${path.startsWith("/") ? "" : "/"}${path}`;
}

const apiClient = axios.create({
  baseURL: API_BASE_URL,
  headers: {
    "Content-Type": "application/json",
  },
  timeout: 15000,
});

apiClient.interceptors.request.use((config) => {
  if (typeof window !== "undefined") {
    const token = localStorage.getItem("gm_admin_token");
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
  }
  return config;
});

// Single-flight refresh promise so concurrent expired requests only trigger 1 rotation call
let refreshPromise: Promise<string | null> | null = null;

async function refreshAccessToken(): Promise<string | null> {
  if (typeof window === "undefined") return null;
  const refreshToken = localStorage.getItem("gm_admin_refresh_token");
  if (!refreshToken) return null;

  try {
    const res = await axios.post(
      `${API_BASE_URL}/auth/refresh`,
      { refreshToken },
      { headers: { "Content-Type": "application/json" }, timeout: 10000 }
    );
    const data = res.data?.data;
    if (res.data?.success && data?.token) {
      localStorage.setItem("gm_admin_token", data.token);
      if (data.refreshToken) {
        localStorage.setItem("gm_admin_refresh_token", data.refreshToken);
      }
      return data.token as string;
    }
  } catch {
    // Refresh token expired or invalid
  }
  return null;
}

function redirectToLogin() {
  if (typeof window === "undefined") return;
  localStorage.removeItem("gm_admin_token");
  localStorage.removeItem("gm_admin_refresh_token");
  localStorage.removeItem("gm_admin_user");
  if (!window.location.pathname.startsWith("/login")) {
    window.location.href = "/login";
  }
}

apiClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    const status = error.response?.status;
    const originalRequest = error.config as (AxiosRequestConfig & { _retry?: boolean }) | undefined;
    const requestUrl = originalRequest?.url || "";
    const isAuthEndpoint = requestUrl.includes("/auth/login") || requestUrl.includes("/auth/refresh");

    // Spring Security 6 returns 401 (or 403 before AuthenticationEntryPoint) when JWT expires
    if (
      typeof window !== "undefined" &&
      originalRequest &&
      !originalRequest._retry &&
      !isAuthEndpoint &&
      (status === 401 || status === 403)
    ) {
      originalRequest._retry = true;

      if (!refreshPromise) {
        refreshPromise = refreshAccessToken().finally(() => {
          refreshPromise = null;
        });
      }

      const newToken = await refreshPromise;
      if (newToken) {
        originalRequest.headers = {
          ...(originalRequest.headers || {}),
          Authorization: `Bearer ${newToken}`,
        };
        return apiClient(originalRequest);
      }

      redirectToLogin();
    }

    return Promise.reject(error);
  }
);

export default apiClient;
