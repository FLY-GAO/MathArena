import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import { router } from './router'
import { useSession } from './stores/session'
import './styles/base.css'

const app = createApp(App).use(createPinia())
const root = document.getElementById('app')!
root.textContent = '正在恢复登录…'
useSession().restore().then(() => app.use(router).mount(root)).catch(() => {
  root.textContent = '无法连接研数竞技场。'
  const button = document.createElement('button')
  button.textContent = '重新连接'
  button.onclick = () => location.reload()
  root.append(button)
})
