<template>
  <div class="lc" :style="{ height: `${height}px` }">
    <svg v-if="n > 0" :viewBox="`0 0 ${W} ${height}`" preserveAspectRatio="none" class="lc-svg">
      <template v-if="!compact">
        <line v-for="g in 3" :key="g" :x1="padL" :x2="W - padR" :y1="gy(g)" :y2="gy(g)" class="lc-grid" />
      </template>
      <g v-for="s in series" :key="s.name">
        <path v-if="s.fill" :d="`${path(s)} L${x(n - 1)},${bottom} L${x(0)},${bottom} Z`" :fill="s.color" opacity="0.1" />
        <path :d="path(s)" fill="none" :stroke="s.color" stroke-width="1.8" stroke-linejoin="round" vector-effect="non-scaling-stroke" />
        <template v-if="!compact">
          <circle v-for="(v, i) in s.values" :key="i" :cx="x(i)" :cy="y(s, v)" r="2.4" :fill="s.color" />
        </template>
      </g>
    </svg>
    <div v-else class="lc-empty">暂无数据</div>
    <div v-if="!compact && n > 0" class="lc-axis tabular-nums">
      <span v-for="(l, i) in labels" :key="i">{{ l }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

interface Series {
  name: string
  color: string
  values: number[]
  fill?: boolean
  max?: number
}

const props = withDefaults(defineProps<{ series: Series[]; labels?: string[]; height?: number; compact?: boolean }>(), {
  labels: () => [],
  height: 140,
  compact: false
})

const W = 600
const padL = 4
const padR = 4
const padT = 8
const axisH = computed(() => (props.compact ? 0 : 18))
const bottom = computed(() => props.height - axisH.value - 4)
const n = computed(() => Math.max(0, ...props.series.map((s) => s.values.length)))

function maxOf(s: Series) {
  return s.max ?? (Math.max(...s.values, 0) || 1)
}
function x(i: number) {
  return n.value <= 1 ? W / 2 : padL + (i * (W - padL - padR)) / (n.value - 1)
}
function y(s: Series, v: number) {
  return bottom.value - (v / maxOf(s)) * (bottom.value - padT)
}
function gy(g: number) {
  return bottom.value - (g * (bottom.value - padT)) / 3
}
function path(s: Series) {
  return s.values.map((v, i) => `${i ? 'L' : 'M'}${x(i)},${y(s, v)}`).join(' ')
}
</script>

<style scoped>
.lc { position: relative; width: 100%; display: flex; flex-direction: column; }
.lc-svg { flex: 1; width: 100%; min-height: 0; display: block; }
.lc-grid { stroke: var(--ys-border); stroke-width: 1; vector-effect: non-scaling-stroke; }
.lc-axis { display: flex; justify-content: space-between; height: 18px; font-size: 11px; color: var(--ys-ink-muted); }
.lc-empty { flex: 1; display: flex; align-items: center; justify-content: center; font-size: 12px; color: var(--ys-ink-muted); }
</style>
