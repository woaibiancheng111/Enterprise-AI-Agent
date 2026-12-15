import axios from "axios";

const API_BASE_PATH = import.meta.env.VITE_API_BASE_PATH || "/api";
const TOKEN_STORAGE_KEY = "enterprise_ai_agent_token";

/** 所有业务请求共用的 axios 实例，自动附带 Bearer Token。 */
export const http = axios.create({
  baseURL: API_BASE_PATH,
  timeout: 60000
});

http.interceptors.request.use((config) => {
  const token = getAuthToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

export function getAuthToken(): string {
  return localStorage.getItem(TOKEN_STORAGE_KEY) || "";
}

export function setAuthToken(token: string): void {
  localStorage.setItem(TOKEN_STORAGE_KEY, token);
}

export function clearAuthToken(): void {
  localStorage.removeItem(TOKEN_STORAGE_KEY);
}
