<template>
  <div role="status" :aria-label="label" class="py-6" :class="variant === 'profile' ? 'min-h-[280px]' : 'min-h-[240px]'">
    <span class="sr-only">{{ label }}</span>
    <div aria-hidden="true" class="skeleton-content">
      <div v-if="variant === 'profile'" class="flex items-center justify-center gap-8 py-6">
        <div class="h-28 w-28 shrink-0 rounded-full bg-gray-100"></div>
        <div class="w-64 space-y-5">
          <div class="h-6 w-36 rounded bg-gray-100"></div>
          <div class="h-4 w-full rounded bg-gray-100"></div>
          <div class="h-4 w-48 rounded bg-gray-100"></div>
        </div>
      </div>
      <div v-else-if="variant === 'list'" class="space-y-8">
        <div v-for="n in 3" :key="n" class="flex items-center gap-4 px-5">
          <div class="h-16 w-16 shrink-0 rounded-full bg-gray-100"></div>
          <div class="flex-1 space-y-3">
            <div class="h-4 w-28 rounded bg-gray-100"></div>
            <div class="h-3 w-2/3 rounded bg-gray-100"></div>
          </div>
        </div>
      </div>
      <div v-else-if="variant === 'feed'" class="space-y-4 rounded-lg border border-gray-100 bg-white p-5">
        <div class="flex items-center gap-3"><div class="h-10 w-10 rounded-full bg-gray-100"></div><div class="h-4 w-24 rounded bg-gray-100"></div></div>
        <div class="h-5 w-2/3 rounded bg-gray-100"></div>
        <div class="h-56 rounded bg-gray-100"></div>
      </div>
      <div v-else-if="variant === 'profile-cards'" class="grid grid-cols-2 gap-4 sm:grid-cols-3">
        <div v-for="n in 3" :key="n" class="space-y-3">
          <div class="aspect-[4/3] rounded-lg bg-gray-100"></div>
          <div class="h-4 w-3/4 rounded bg-gray-100"></div>
        </div>
      </div>
      <div v-else class="grid grid-cols-2 gap-4 lg:grid-cols-3 xl:grid-cols-5">
        <div v-for="n in 5" :key="n" class="space-y-3">
          <div class="aspect-[3/4] rounded-2xl bg-gray-100"></div>
          <div class="h-4 w-3/4 rounded bg-gray-100"></div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
defineProps({
  variant: { type: String, default: 'cards' },
  label: { type: String, default: '正在加载' },
})
</script>

<style scoped>
/* 保留布局空间，但快速响应时不闪出整块灰色占位。 */
.skeleton-content {
  opacity: 0;
  animation: skeleton-reveal 180ms ease-out 160ms forwards;
}
@keyframes skeleton-reveal {
  to { opacity: 1; }
}
@media (prefers-reduced-motion: reduce) {
  .skeleton-content { animation: none; opacity: 1; }
}
</style>
