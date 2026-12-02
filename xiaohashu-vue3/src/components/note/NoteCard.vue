<template>
  <div class="note-card" :class="{ 'feed-card': variant === 'feed' }">
    <div v-if="variant === 'feed'" class="feed-author">
      <router-link :to="`/user/profile/${note.creatorId}`"><img :src="note.avatar || defaultAvatar" alt="作者头像" @error="useDefaultAvatar" /></router-link>
      <div><router-link :to="`/user/profile/${note.creatorId}`">{{ note.nickname || '社区用户' }}</router-link><small>{{ note.type === 1 ? '视频笔记' : '图文笔记' }}</small></div>
    </div>
    <button v-if="variant === 'feed'" type="button" class="feed-title" @click="$emit('click', note)">{{ note.title || '未命名笔记' }}</button>
    <div 
      class="relative rounded-lg overflow-hidden note-media"
      @click="$emit('click', note)"
    >
      <img v-if="note.type === 0"
        :src="note.cover" 
        class="w-full object-cover border border-gray-200 rounded-2xl hover:brightness-80 cursor-pointer"
      />
      
      <video v-if="note.type === 1"
          ref="videoRef"
          :src="note.videoUri" 
          class="w-full object-cover border border-gray-200 rounded-2xl hover:brightness-80 cursor-pointer"
          preload="metadata"
          muted
        ></video>

      <div v-if="note.type === 1" class="absolute right-2 top-2 play-icon">
        <svg class="w-3 h-3" viewBox="0 0 24 24" fill="currentColor">
          <path d="M8 5v14l11-7z"/>
        </svg>
      </div>
    </div>

    <div class="p-[12px]">
      <button v-if="variant !== 'feed'" type="button" class="note-title text-left w-full cursor-pointer" @click="$emit('click', note)">{{ note.title }}</button>
      <div class="flex items-center">
        <router-link v-if="variant !== 'feed'" :to="`/user/profile/${note.creatorId}`">
          <img
          :src="note.avatar || defaultAvatar"
          alt="作者头像"
          @error="useDefaultAvatar"
          class="w-[20px] h-[20px] mr-[6px] rounded-full border border-gray-200"
        />
        </router-link>
        <span v-if="variant !== 'feed'" class="text-[12px] text-gray-600 hover:text-gray-800 flex-1 truncate">
          <router-link :to="`/user/profile/${note.creatorId}`">
            {{ note.nickname }}
          </router-link>
        </span>
        <button 
          class="flex items-center transition-colors group"
          @click.stop="toggleLike"
          :disabled="likeBusy"
          :aria-label="isLiked ? '取消卡片点赞' : '点赞卡片'"
          :aria-pressed="isLiked"
        >
          <svg 
            class="w-[16px] h-[16px] transition-all duration-300" 
            :class="{'scale-animation': isLiked}"
            viewBox="0 0 24 24" 
            :style="{
              fill: isLiked ? '#d27c49' : 'none',
              stroke: isLiked ? '#d27c49' : 'currentColor'
            }"
            stroke-width="2"
          >
            <path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"/>
          </svg>
          <span 
            class="ml-1 text-[12px] text-gray-600 transition-all duration-300"
            :class="{'scale-animation': isLiked}"
          >
            {{ likeCount ?? '—' }}
          </span>
        </button>
        <button v-if="variant === 'feed'" type="button" class="feed-detail" @click="$emit('click', note)">查看详情 →</button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, inject, watch } from 'vue'
import { likeNote, unlikeNote } from '@/api/note'
import { message } from '@/utils/message'
import { useUserStore } from '@/stores/user'
import defaultAvatar from '@/assets/avatar.png'

const useDefaultAvatar = event => {
  if (event.target.getAttribute('src') !== defaultAvatar) event.target.src = defaultAvatar
}

const userStore = useUserStore()

const props = defineProps({
  variant: { type: String, default: 'card' },
  note: {
    type: Object,
    required: true
  }
})

const emit = defineEmits(['click', 'like-change'])

// 点赞状态
const isLiked = ref(!!props.note.liked)
const likeCount = ref(props.note.likeTotal ?? null)
const likeBusy = ref(false)
watch(() => [props.note.liked, props.note.likeTotal], ([liked, total]) => {
  isLiked.value = !!liked
  likeCount.value = total ?? null
})


// 登录状态控制
const isLoggedIn = computed(() => !!userStore.token)
const showLoginModal = inject('showLoginModal')

// 切换点赞状态
const toggleLike = async () => {
  if (!isLoggedIn.value) {
    showLoginModal.value = true
    return
  }
  if (likeBusy.value) return
  likeBusy.value = true
  try {
    const wasLiked = isLiked.value
    const res = await (wasLiked ? unlikeNote : likeNote)(props.note.id)
    if (!res.success) { message.show(res.message); return }
    isLiked.value = !wasLiked
    if (likeCount.value !== null) likeCount.value = Math.max(0, Number(likeCount.value) + (wasLiked ? -1 : 1))
    emit('like-change', {liked: isLiked.value, likeTotal: likeCount.value})
  } catch (error) {
    console.error('卡片点赞操作失败', error)
  } finally { likeBusy.value = false }
}
</script>

<style scoped>
.feed-card{background:#fdfcf9;border:1px solid #e8e5de;border-radius:7px;padding:21px;color:#303933}
.feed-author{display:flex;align-items:center;gap:11px;margin-bottom:17px}.feed-author img{width:38px;height:38px;border-radius:50%;object-fit:cover}.feed-author a{font-size:15px;font-weight:600}.feed-author small{display:block;font-size:12px;color:#858980;margin-top:4px}
.feed-title{display:block;text-align:left;font-size:18px;font-weight:700;line-height:1.6;margin-bottom:15px;cursor:pointer;overflow-wrap:anywhere}
.feed-card .note-media{border-radius:5px;background:#f0eee8}.feed-card .note-media>img,.feed-card .note-media>video{width:100%;max-height:380px;object-fit:contain;border:0;border-radius:5px}
.feed-card>div:last-child{padding:16px 0 0;margin-top:16px;border-top:1px solid #ece9e2}.feed-card>div:last-child>div{gap:22px}.feed-detail{margin-left:auto;font-size:13px;color:#717b67;cursor:pointer}
.note-title {
    margin-bottom: 8px;
    word-break: break-all;
    display: -webkit-box;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    overflow: hidden;
    font-weight: 500;
    font-size: 14px;
    line-height: 140%;
    color: #333;
}

/* 点赞动画 */
@keyframes scale {
  0% {
    transform: scale(1);
  }
  50% {
    transform: scale(1.2);
  }
  100% {
    transform: scale(1);
  }
}

.scale-animation {
  animation: scale 0.3s cubic-bezier(0.4, 0, 0.2, 1);
}

/* 悬浮效果 */
button:hover svg {
  transform: scale(1.1);
}

.play-icon {
  display: flex
;
    align-items: center;
    justify-content: center;
    position: absolute;
    right: 14px;
    top: 14px;
    width: 20px;
    height: 20px;
    color: #fff;
    background: rgba(64,64,64,0.25);
    backdrop-filter: saturate(150%) blur(10px);
    border-radius: 20px;
}
</style>
