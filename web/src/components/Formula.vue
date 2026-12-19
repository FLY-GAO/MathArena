<script setup lang="ts">
import { computed } from 'vue'
import katex from 'katex'
import 'katex/dist/katex.min.css'
const props = defineProps<{ text: string }>()
const parts = computed(() => props.text.split('$').map((raw,i) => {
  if (!(i % 2)) return { raw }
  try {
    return { html: katex.renderToString(raw, { trust:false, throwOnError:true, maxExpand:500, maxSize:10 }) }
  } catch { return { raw: '$'+raw+'$' } }
}))
</script>
<template>
  <span class="formula"><template v-for="(part,index) in parts" :key="index"><span v-if="part.html" v-html="part.html"/><template v-else>{{ part.raw }}</template></template></span>
</template>
