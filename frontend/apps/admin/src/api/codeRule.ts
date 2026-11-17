// 编码规则接口。规则由各模块在代码里声明，客户只能改格式。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
/** 一段：固定文本用 text；日期用 pattern；流水号用 length、start、reset。用不到的字段为 null */
export interface CodeSegment {
  type: 'TEXT' | 'DATE' | 'SERIAL'
  text?: string | null
  pattern?: string | null
  length?: number | null
  start?: number | null
  reset?: 'NEVER' | 'DAILY' | 'MONTHLY' | 'YEARLY' | null
  separator: string
}
export interface CodeFormat {
  dayStart: string | null
  segments: CodeSegment[]
}
export type CodeRuleView = Omit<Schemas['CodeRuleView'], 'format' | 'defaultFormat' | 'version'> & {
  format: CodeFormat
  defaultFormat: CodeFormat
  version: number | null
}
export type PreviewResult = Schemas['PreviewResult']

export const DATE_PATTERNS = ['yyyyMMdd', 'yyMMdd', 'yyyyMM', 'yyMM', 'yyyy', 'yy', 'MMdd']
export const SEPARATORS = ['', '-', '_', '.', '/']

const BASE = '/api/platform/code-rules'

export const codeRuleApi = {
  list: () => request<CodeRuleView[]>('GET', BASE),
  save: (code: string, format: CodeFormat, version: number | null) =>
    request<CodeRuleView>('PUT', `${BASE}/${code}`, { body: { format, version } }),
  reset: (code: string) => request<CodeRuleView>('POST', `${BASE}/${code}/reset`),
  preview: (code: string, format: CodeFormat) =>
    request<PreviewResult>('POST', `${BASE}/${code}/preview`, { body: { format } }),
}
