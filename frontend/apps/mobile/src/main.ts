// 移动端（2026-11-26）：PDA、手机、平板共用一个应用；先在浏览器里用（可以"添加到主屏幕"），
// 需要蓝牙打印、扫码广播模式时再用 Capacitor 打 Android 壳。第一版不做离线。
import { createPinia } from 'pinia'
import Vant from 'vant'
import 'vant/lib/index.css'
import { createApp } from 'vue'
import './styles.css'
import App from './App.vue'
import { deviceLocale, i18n, setLocale } from './locales'
import { router } from './router'

setLocale(deviceLocale() ?? 'zh-CN')
createApp(App).use(createPinia()).use(i18n).use(router).use(Vant).mount('#app')
