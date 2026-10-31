import type { components } from './schema'
import { request } from './http'

export type Me = components['schemas']['Me']

export const authApi = {
  login: (username: string, password: string) =>
    request<Me>('POST', '/api/auth/login', { body: { username, password } }),
  me: () => request<Me>('GET', '/api/auth/me'),
  logout: () => request<void>('POST', '/api/auth/logout'),
  changeLocale: (locale: string) => request<void>('PUT', '/api/auth/me/locale', { body: { locale } }),
  changePassword: (currentPassword: string, newPassword: string) =>
    request<void>('PUT', '/api/auth/me/password', { body: { currentPassword, newPassword } }),
}
