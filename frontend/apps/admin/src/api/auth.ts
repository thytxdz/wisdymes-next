import type { components } from './schema'
import { request } from './http'

/** 生成的类型把可以为空的字段写成了必有的，这里改正：没有提醒时是 null */
export type Me = Omit<components['schemas']['Me'], 'passwordNotice' | 'passwordExpiresInDays'> & {
  passwordNotice: 'EXPIRED' | 'WEAK' | null
  passwordExpiresInDays: number | null
}
export type PasswordRules = components['schemas']['PasswordRules']

export const authApi = {
  login: (username: string, password: string) =>
    request<Me>('POST', '/api/auth/login', { body: { username, password } }),
  me: () => request<Me>('GET', '/api/auth/me'),
  logout: () => request<void>('POST', '/api/auth/logout'),
  passwordRules: () => request<PasswordRules>('GET', '/api/auth/password-rules'),
  changeLocale: (locale: string) => request<void>('PUT', '/api/auth/me/locale', { body: { locale } }),
  changePassword: (currentPassword: string, newPassword: string) =>
    request<void>('PUT', '/api/auth/me/password', { body: { currentPassword, newPassword } }),
}
