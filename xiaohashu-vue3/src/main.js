import '@/assets/main.css'
import '@/assets/community.css'

import { createApp } from 'vue'
import App from '@/App.vue'

// 导入路由
import router from '@/router'

// 引入全局状态管理 Pinia
import pinia from '@/stores'

const app = createApp(App)

// 应用路由
app.use(router)
// 应用 Pinia
app.use(pinia)

// 首个路由组件准备好再替换 HTML 占位，避免挂载后出现空路由视图。
router.isReady().then(() => app.mount('#app'))
