<script setup lang="ts">
// 等距取样，标签与切线均由实际函数确定。
const points = Array.from({length: 481}, (_, i) =>
  (20+i) + ',' + (175 - 55 * Math.sin((i - 160) * Math.PI / 140))).join(' ')
const ticks = ['−π', '−π/2', '0', 'π/2', 'π', '3π/2', '2π']
</script>
<template>
  <svg class="plot" viewBox="0 0 540 300" role="img" aria-label="正弦函数图像与在四分之三π处的切线">
    <g stroke="currentColor" stroke-width="1.4">
      <path d="M5 175H525 M180 246V17" />
      <path d="M519 171L527 175L519 179ZM176 22L180 14L184 22Z" />
      <path d="M222 81 L378 218" stroke-dasharray="7 4" />
      <path d="M285 136L315 99" />
    </g>
    <polyline :points="points" stroke="#1845f8" stroke-width="2.6" fill="none"/>
    <circle cx="285" cy="136.11" r="5" fill="#1845f8" />
    <g font-family="Georgia,serif" font-size="20" fill="currentColor">
      <text v-for="(t,i) in ticks" :key="t" :x="40+i*70" y="268" text-anchor="middle">{{ t }}</text>
      <text x="158" y="124">1</text><text x="142" y="235">−1</text>
      <g font-style="italic">
        <text x="192" y="19">y</text><text x="514" y="201">x</text>
        <text x="316" y="92">P (3π/4, √2/2)</text><text x="421" y="116">y = sin x</text>
        <text x="228" y="47">k = −√2/2</text>
      </g>
    </g>
  </svg>
</template>
