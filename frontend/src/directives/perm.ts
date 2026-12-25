import type { Directive } from 'vue'
import { useAuthStore } from '@/stores/auth'

const originalDisplayMap = new WeakMap<HTMLElement, string>()

function applyPerm(el: HTMLElement, value?: string | string[]) {
  if (!originalDisplayMap.has(el)) {
    originalDisplayMap.set(el, el.style.display || '')
  }
  const authStore = useAuthStore()
  const allowed = authStore.hasPerm(value)
  el.style.display = allowed ? originalDisplayMap.get(el) || '' : 'none'
}

export const permDirective: Directive<HTMLElement, string | string[]> = {
  mounted(el, binding) {
    applyPerm(el, binding.value)
  },
  updated(el, binding) {
    applyPerm(el, binding.value)
  }
}
