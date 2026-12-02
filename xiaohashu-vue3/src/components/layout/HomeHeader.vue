<template>
  <header class="home-header">
    <div class="home-header-inner">
      <router-link to="/discover" class="home-brand"><span class="home-mark">◔</span>桔子社区</router-link>
      <nav aria-label="主导航">
        <router-link to="/discover" :class="{active: route.name === 'Discover'}">发现</router-link>
        <router-link v-if="userStore.token && userStore.profile.userId" :class="{active: route.name === 'RelationList'}" :to="`/user/${userStore.profile.userId}/relation?tab=following`">关注</router-link>
        <router-link v-if="userStore.token && userStore.profile.userId" :class="{active: route.name === 'Profile' && String(route.params.userId) === String(userStore.profile.userId)}" :to="`/user/profile/${userStore.profile.userId}`">我</router-link>
        <button v-else type="button" @click="showLoginModal = true">登录</button>
      </nav>
      <div class="home-actions">
        <button type="button" class="home-publish" @click="$emit('publish')">＋ 发布笔记</button>
        <div v-if="userStore.token" class="home-more">
          <button type="button" class="more-trigger" :aria-expanded="showMore" @click="showMore = !showMore">更多</button>
          <MoreMenu v-model:visible="showMore" />
        </div>
        <router-link v-if="userStore.token && userStore.profile.userId" class="header-avatar" :to="`/user/profile/${userStore.profile.userId}`" aria-label="进入我的主页" title="我的主页">
          <img :src="userStore.profile.avatar || defaultAvatar" alt="我的头像" @error="useDefaultAvatar" />
        </router-link>
      </div>
    </div>
  </header>
</template>
<script setup>
import { ref, inject, watch } from 'vue'
import { useUserStore } from '@/stores/user'
import MoreMenu from './MoreMenu.vue'
import { useRoute } from 'vue-router'
import { getUserProfile } from '@/api/user'
import defaultAvatar from '@/assets/avatar.png'
defineEmits(['publish'])
const userStore = useUserStore()
const route = useRoute()
const showLoginModal = inject('showLoginModal')
const showMore = ref(false)
const useDefaultAvatar = event => {
  if (event.target.getAttribute('src') !== defaultAvatar) event.target.src = defaultAvatar
}
// 刷新页面时重新取得私有头像的有效签名地址。
watch(() => userStore.token, async token => {
  if (!token) return
  const previousProfile = userStore.profile
  try {
    const result = await getUserProfile()
    if (userStore.token === token && userStore.profile === previousProfile && result.success && result.data) {
      userStore.setProfile(result.data)
    }
  } catch { /* 资料接口暂不可用时继续展示已有头像或默认头像。 */ }
}, { immediate: true })
</script>
<style scoped>
.home-header{height:72px;background:#fdfcf9;border-bottom:1px solid #e7e4de;position:sticky;top:0;z-index:30;font-family:"Microsoft YaHei","PingFang SC",sans-serif}
.home-header-inner{max-width:1160px;height:100%;margin:auto;display:flex;align-items:center;justify-content:space-between;gap:24px;padding:0 20px}
.home-brand{display:flex;align-items:center;gap:10px;font-size:23px;font-weight:700;color:#303933;white-space:nowrap}.home-mark{background:#dc713d;color:#fff;width:34px;height:34px;border-radius:50%;display:grid;place-items:center;font-size:23px}
nav{display:flex;align-items:center;gap:32px;font-size:15px;color:#656a65}nav .active{font-weight:700;color:#353d36;position:relative}nav .active:after{content:"";position:absolute;width:16px;height:3px;bottom:-15px;left:calc(50% - 8px);background:#d97b45}
.home-actions{display:flex;align-items:center;gap:18px}.home-publish{background:#d27c49;color:white;padding:10px 17px;border-radius:5px;font-size:13px;font-weight:600;cursor:pointer}.home-more{position:relative}.more-trigger{font-size:13px;color:#73786e;cursor:pointer}nav button{cursor:pointer}
.home-more :deep(.more-menu){top:38px;bottom:auto;left:auto;right:0;max-width:calc(100vw - 28px)}
.header-avatar{display:block;width:32px;height:32px;flex-shrink:0;border-radius:50%;overflow:hidden;border:1px solid #e7e4de}
.header-avatar img{display:block;width:100%;height:100%;object-fit:cover}
@media(max-width:600px){.home-header-inner{padding:0 14px;gap:12px}.home-brand{font-size:18px}.home-mark{width:28px;height:28px}nav{gap:16px;font-size:14px}.home-actions{gap:10px}.home-publish{padding:8px;font-size:12px}}
@media(max-width:600px){
  .home-header{height:auto}
  .home-header-inner{display:grid;grid-template-columns:minmax(0,1fr) auto;padding:12px 14px;gap:12px}
  .home-brand{grid-column:1;grid-row:1}
  .home-actions{grid-column:2;grid-row:1}
  nav{grid-column:1 / -1;grid-row:2;justify-content:center;gap:36px;white-space:nowrap;padding-bottom:5px}
  nav .active:after{bottom:-7px}
  .home-publish,.more-trigger{white-space:nowrap}
}
@media(max-width:360px){.home-brand{font-size:16px;gap:8px}.home-mark{width:24px;height:24px;font-size:19px}.home-header-inner{gap:10px}}
</style>
