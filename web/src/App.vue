<script setup lang="ts">
import { useSession } from './stores/session'
import Brand from './components/Brand.vue'
import './styles/bank.css'
const session = useSession()
</script>
<template>
  <header class="site" v-if="session.me">
    <div class="wrap">
      <Brand/>
      <nav>
        <template v-if="session.me.role === 'STUDENT'">
          <RouterLink to="/bank">题库中心</RouterLink>
          <RouterLink to="/duel">实时 PK</RouterLink>
          <RouterLink to="/learning">学习中心</RouterLink>
          <RouterLink to="/favorites">我的收藏</RouterLink>
          <RouterLink to="/history">答题历史</RouterLink>
        </template>
        <template v-else>
          <RouterLink to="/admin">题库管理</RouterLink>
          <RouterLink to="/admin/failures">结算异常</RouterLink>
        </template>
        <RouterLink to="/me">个人中心</RouterLink>
      </nav>
    </div>
  </header>
  <RouterView :key="$route.path" />
</template>
