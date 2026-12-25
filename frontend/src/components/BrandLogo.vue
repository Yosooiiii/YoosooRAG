<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 64 64"
    fill="none"
    aria-hidden="true"
    class="ys-brand-svg"
  >
    <defs>
      <linearGradient :id="bgId" x1="6" y1="4" x2="58" y2="60" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stop-color="#1464F6" />
        <stop offset="100%" stop-color="#003DA8" />
      </linearGradient>
      <linearGradient :id="goldId" x1="39" y1="12" x2="51" y2="24" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stop-color="#FFD466" />
        <stop offset="100%" stop-color="#E89E16" />
      </linearGradient>
    </defs>
    <rect x="2" y="2" width="60" height="60" rx="15" :fill="`url(#${bgId})`" />
    <rect x="3" y="3" width="58" height="58" rx="14" stroke="#FFFFFF" stroke-opacity="0.18" stroke-width="1.5" />
    <circle cx="32" cy="34" r="14" stroke="#FFFFFF" stroke-opacity="0.14" stroke-width="1.5" stroke-dasharray="3 3" />
    <path d="M19 19 L32 34 L45 19" stroke="#FFFFFF" stroke-width="4.4" stroke-linecap="round" stroke-linejoin="round" />
    <path d="M32 34 L32 47" stroke="#FFFFFF" stroke-width="4.4" stroke-linecap="round" />
    <circle cx="19" cy="19" r="4.5" fill="#0B53D6" stroke="#FFFFFF" stroke-width="3" />
    <circle cx="32" cy="47" r="4.2" fill="#FFFFFF" />
    <circle cx="45" cy="19" r="5.2" :fill="`url(#${goldId})`" stroke="#FFFFFF" stroke-width="2.2" />
  </svg>
</template>

<script setup lang="ts">
import { useId } from 'vue'

withDefaults(defineProps<{ size?: number }>(), { size: 30 })

const uid = useId().replace(/:/g, '')
const bgId = `ys-bg-${uid}`
const goldId = `ys-gold-${uid}`
</script>

<style scoped>
.ys-brand-svg {
  flex-shrink: 0;
  display: block;
}
</style>
