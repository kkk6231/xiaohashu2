<template>
  <router-view></router-view>
  
  <!-- 登录模态框 -->
  <Teleport to="body">
    <LoginModal v-model:visible="showLoginModal" />
  </Teleport>
</template>

<script setup>
import { ref, provide, watch } from 'vue'
import LoginModal from '@/components/auth/LoginModal.vue'
import { useChannelStore } from '@/stores/channel'
import { useUserStore } from '@/stores/user'

const showLoginModal = ref(false)
provide('showLoginModal', showLoginModal)

const channelStore = useChannelStore()
const userStore = useUserStore()

watch(() => userStore.token, () => {
  channelStore.loadChannels()
}, { immediate: true })
</script>

<style scoped>
</style>
