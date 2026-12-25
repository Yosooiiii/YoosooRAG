import { createApp } from 'vue'
import { createPinia } from 'pinia'
import TDesign from 'tdesign-vue-next'
import 'tdesign-vue-next/es/style/index.css'
import './styles/tokens.css'
import './styles/monitor.css'
import App from './App.vue'
import router from './router'
import { permDirective } from './directives/perm'

const app = createApp(App)
app.use(createPinia())
app.use(router)
app.use(TDesign)
app.directive('perm', permDirective)
app.mount('#app')
