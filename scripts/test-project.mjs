// 日常联调与阶段 B 回归各用单独项目，两个测试项目串行使用 18089。
const c2=process.env.MA_C2_TEST==='1'
export const testProject=c2?'matharena-perf-c2-regress':process.env.MA_PHASE_B_TEST==='1'?'matharena-perf-regress':'matharena-test'
export const compose=['compose','--env-file','deploy/test.env','-p',testProject,'-f','docker-compose.yml']
if(c2)compose.push('-f','deploy/compose.c2-regression.yml')
