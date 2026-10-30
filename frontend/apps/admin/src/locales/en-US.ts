import type zhCN from './zh-CN'

// 英文语言包必须和中文语言包的结构完全一致，少一个键类型检查就会报错
const enUS: typeof zhCN = {
  app: {
    title: 'WisdyMES',
    welcome: 'Welcome to WisdyMES',
  },
}

export default enUS
