<template>
  <Transition name="dropdown">
    <div v-if="visible && isLoggedIn" ref="menuRef" role="menu" aria-label="更多菜单"
      class="more-menu absolute bottom-[55px] left-4 bg-white rounded-lg w-36 shadow-lg overflow-hidden border border-gray-100 p-1.5"
      style="z-index: 100;">
      <button type="button" role="menuitem"
        class="w-full text-left px-3 py-2 hover:bg-gray-100 text-gray-600 hover:text-gray-800 rounded-md cursor-pointer"
        @click="handleLogout">退出登录</button>
    </div>
  </Transition>
</template>

<script setup>
import { useUserStore } from '@/stores/user'
import { logout } from '@/api/auth'
import { message } from '@/utils/message'
import { useRoute, useRouter } from 'vue-router'
import { computed, ref, onMounted, onUnmounted, watch } from 'vue'

const router = useRouter()
const route = useRoute()
const menuRef = ref(null)
const userStore = useUserStore()

// 使用 store 中的计算属性判断登录状态
const isLoggedIn = computed(() => !!userStore.token)

defineProps({
  visible: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['update:visible'])

const onClose = () => {
  emit('update:visible', false)
}

// 菜单与触发按钮共用父容器；外部点击关闭，同时不拦截页面操作。
const handleOutsidePointer = event => {
  const container = menuRef.value?.parentElement
  if (container && !container.contains(event.target)) onClose()
}
const handleKeydown = event => {
  if (event.key === 'Escape') onClose()
}
onMounted(() => {
  document.addEventListener('pointerdown', handleOutsidePointer, true)
  document.addEventListener('keydown', handleKeydown)
})
onUnmounted(() => {
  document.removeEventListener('pointerdown', handleOutsidePointer, true)
  document.removeEventListener('keydown', handleKeydown)
})
watch(() => route.fullPath, onClose)

const handleLogout = () => {
  logout().then(res => {
    if (res.success) {
      userStore.logout() // 使用 store 的 logout 方法
      message.show('退出登录成功')
      onClose()
      // 跳转首页
      router.push('/')
    }
  })
}
</script>

<style scoped>
.dropdown-enter-active,
.dropdown-leave-active {
  transition: all 0.15s ease-out;
  transform-origin: top center;
}

.dropdown-enter-from,
.dropdown-leave-to {
  opacity: 0;
  transform: translateY(8px);
}
</style>
