<script setup lang="ts">
import {ref,onMounted,onUnmounted,watch} from 'vue'
import {init,use,type ECharts} from 'echarts/core'
import {LineChart,BarChart} from 'echarts/charts'
import {GridComponent,TooltipComponent,LegendComponent} from 'echarts/components'
import {CanvasRenderer} from 'echarts/renderers'
use([LineChart,BarChart,GridComponent,TooltipComponent,LegendComponent,CanvasRenderer])
const props=defineProps<{days:{day:string;answered:number;correct:number}[]}>()
const target=ref<HTMLElement>()
let chart:ECharts|undefined, observer:ResizeObserver|undefined
function draw(){
  chart?.setOption({
    animation:false,grid:{left:38,right:52,bottom:36,top:45},
    tooltip:{trigger:'axis',renderMode:'richText'},legend:{top:4,left:"center",data:['答题量','正确率']},
    xAxis:{type:'category',data:props.days.map(r=>r.day.slice(5)),axisLabel:{hideOverlap:true}},
    yAxis:[{type:'value',minInterval:1},{type:'value',min:0,max:100,axisLabel:{formatter:'{value}%'},splitLine:{show:false}}],
    series:[{type:'bar',name:'答题量',barMaxWidth:32,color:'#94bbff',data:props.days.map(r=>r.answered)},
      {type:'line',name:'正确率',color:'#087556',symbolSize:8,yAxisIndex:1,
       data:props.days.map(r=>r.answered?Math.round(1000*r.correct/r.answered)/10:null)}]
  })
}
onMounted(()=>{
  chart=init(target.value!)
  observer=new ResizeObserver(()=>chart?.resize())
  observer.observe(target.value!)
  draw()
})
watch(()=>props.days,draw)
onUnmounted(()=>{observer?.disconnect();chart?.dispose()})
</script>
<template><div ref="target" style="height:270px" role="img" aria-label="每日客观题答题量与正确率，数据见下方明细"></div></template>
