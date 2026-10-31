// 统一的成功、失败提示。接口出错时显示后端翻译好的说明，表单字段错误交给表单显示。
import { ElMessage } from 'element-plus'
import { ApiError } from '@/api/http'
import { i18n } from '@/locales'

export function showError(error: unknown) {
  const message = error instanceof ApiError ? error.message : i18n.global.t('common.networkError')
  ElMessage.error(message)
}

export function showSuccess(message: string) {
  ElMessage.success(message)
}

/** 把后端返回的字段错误转成 { 字段名: 说明 }，给表单的 error 属性用。 */
export function fieldErrorsOf(error: unknown): Record<string, string> {
  if (!(error instanceof ApiError)) return {}
  return Object.fromEntries(error.fieldErrors.map((f) => [f.field, f.message]))
}
