<template>
  <div class="h-screen max-w-screen-3xl mx-auto" :class="{ 'home-layout': isHome }">
    <div>
      <!-- 顶部导航栏 -->
      <HomeHeader @publish="openPublishNote" />

      <div class="home-layout-body" :class="{ 'inner-layout-body': !isHome }">

        <!-- 右侧内容区域 -->
        <main class="home-main">

          
          <router-view v-slot="{ Component }">
            <component :is="Component" class="route-content" />
          </router-view>
        </main>
      </div>
    </div>
    <PublishModal v-model:visible="showHomePublish" />
  </div>
</template>

<script setup>
import HomeHeader from '@/components/layout/HomeHeader.vue'
import PublishModal from '@/components/note/PublishModal.vue'
import { computed, inject, provide, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useUserStore } from '@/stores/user'
const route = useRoute()
const userStore = useUserStore()
const isHome = computed(() => route.name === 'Discover')
const showHomePublish = ref(false)
const showLoginModal = inject('showLoginModal')
const openPublishNote = () => {
  if (!userStore.token) { showLoginModal.value = true; return }
  showHomePublish.value = true
}
provide('openPublishNote', openPublishNote)

</script>

<style scoped>
.max-w-screen-3xl{background:#f6f4f0;min-height:100vh;height:auto;max-width:none}
.home-layout-body{max-width:1160px;margin:auto;padding:26px 20px;min-height:calc(100vh - 72px)}
.inner-layout-body{max-width:960px}
.home-main{min-width:0}
.route-content {
  animation: page-enter 160ms ease-out;
}
@keyframes page-enter {
  from { opacity: 0.4; }
  to { opacity: 1; }
}
@media (prefers-reduced-motion: reduce) {
  .route-content { animation: none; }
}
</style>
