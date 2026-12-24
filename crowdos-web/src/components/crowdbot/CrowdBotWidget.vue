<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useAppStore } from '@/stores/app'
import type { WorkspaceMode } from '@/types/crowdos'
import CrowdBotDrawer from './CrowdBotDrawer.vue'

const DOCKED_STORAGE_KEY = 'crowdos_crowdbot_docked'

const route = useRoute()
const store = useAppStore()

const docked = ref<boolean>(loadDockedState())
const hovering = ref(false)

function loadDockedState(): boolean {
  try {
    return sessionStorage.getItem(DOCKED_STORAGE_KEY) === '1'
  } catch {
    return false
  }
}

function setDocked(val: boolean): void {
  docked.value = val
  try {
    sessionStorage.setItem(DOCKED_STORAGE_KEY, val ? '1' : '0')
  } catch {
    // Ignore storage errors
  }
}

const workspaceMode = computed<WorkspaceMode>(() => {
  const metaMode = route.meta.workspaceMode
  if (metaMode === 'RESEARCH' || metaMode === 'WORKER' || metaMode === 'FIELD_OPS') {
    return metaMode
  }
  if (route.path.startsWith('/research')) return 'RESEARCH'
  if (route.path.startsWith('/worker')) return 'WORKER'
  return 'FIELD_OPS'
})

// Hide floating mascot on /worker mobile route so mobile buttons are never covered
const showFloatingTrigger = computed<boolean>(
  () => workspaceMode.value !== 'WORKER' && !store.crowdBotOpen
)

const drawerShow = computed<boolean>({
  get: () => store.crowdBotOpen,
  set: (val: boolean) => {
    store.crowdBotOpen = val
  }
})

function openDrawer(): void {
  store.crowdBotOpen = true
}

function collapseToEdge(evt: Event): void {
  evt.stopPropagation()
  setDocked(true)
}

function restoreFromEdge(): void {
  setDocked(false)
}
</script>

<template>
  <!-- Floating 3D Mascot Trigger (Expanded State) -->
  <Transition name="crowdbot-pop">
    <div
      v-if="showFloatingTrigger && !docked"
      class="fixed bottom-6 right-5 z-[1200] flex items-end gap-2 select-none"
      @mouseenter="hovering = true"
      @mouseleave="hovering = false"
    >
      <!-- Cute Hover Speech Bubble -->
      <Transition name="crowdbot-bubble">
        <div
          v-if="hovering"
          class="mb-6 px-3 py-1.5 rounded-2xl rounded-br-sm text-xs font-medium shadow-lg border border-sky-200/90 dark:border-sky-700/70 bg-white/95 dark:bg-slate-900/95 text-slate-800 dark:text-sky-100 whitespace-nowrap pointer-events-none"
        >
          有问题？点我问 CrowdBot～
        </div>
      </Transition>

      <div class="relative group">
        <!-- Top-Right Circular Collapse Button (») -->
        <button
          type="button"
          title="收起到右侧边缘"
          aria-label="收起 CrowdBot 到右侧边缘"
          class="absolute -top-1 -right-1 z-20 w-6 h-6 rounded-full flex items-center justify-center text-xs font-bold bg-white/95 dark:bg-slate-800/95 text-slate-500 dark:text-slate-300 border border-slate-200 dark:border-slate-600 shadow-sm hover:text-sky-500 hover:border-sky-400 transition-colors"
          @click="collapseToEdge"
        >
          »
        </button>

        <!-- Main Clickable 3D Mascot -->
        <button
          type="button"
          aria-label="打开 CrowdBot 智能导游"
          class="relative flex flex-col items-center cursor-pointer bg-transparent border-0 p-0 focus:outline-none"
          @click="openDrawer"
        >
          <!-- Subtle Cyan Aura -->
          <span
            class="crowdbot-aura absolute inset-2 rounded-full pointer-events-none"
            aria-hidden="true"
          />
          <img
            src="/assets/crowdbot-avatar.png"
            alt="CrowdBot 3D AI 导游"
            class="crowdbot-float relative z-10 w-[84px] h-[84px] object-contain drop-shadow-[0_10px_18px_rgba(14,165,233,0.34)] group-hover:scale-105 transition-transform duration-200"
          />
          <span
            class="relative z-10 -mt-1.5 px-2.5 py-0.5 rounded-full text-[11px] font-semibold tracking-tight bg-white/95 dark:bg-slate-900/95 text-sky-600 dark:text-sky-300 border border-sky-200/90 dark:border-sky-700/70 shadow-sm inline-flex items-center gap-1"
          >
            <span class="w-1.5 h-1.5 rounded-full bg-emerald-400 inline-block" />
            <span>CrowdBot</span>
          </span>
        </button>
      </div>
    </div>
  </Transition>

  <!-- Slim Docked Right-Edge Vertical Tab -->
  <Transition name="crowdbot-pop">
    <div
      v-if="showFloatingTrigger && docked"
      class="fixed right-0 bottom-24 z-[1200] flex flex-col items-center rounded-l-2xl border border-r-0 border-sky-300/80 dark:border-sky-700/70 bg-white/95 dark:bg-slate-900/95 shadow-lg overflow-hidden select-none"
    >
      <button
        type="button"
        title="点击打开 CrowdBot 智能导游"
        class="px-1.5 pt-2.5 pb-2 flex flex-col items-center gap-1 hover:bg-sky-50 dark:hover:bg-sky-950/50 transition-colors cursor-pointer bg-transparent border-0"
        @click="openDrawer"
      >
        <img
          src="/assets/crowdbot-avatar.png"
          alt="CrowdBot"
          class="w-7 h-7 object-contain"
        />
        <span class="text-[11px] font-semibold text-sky-600 dark:text-sky-300 [writing-mode:vertical-rl] tracking-widest">
          导游
        </span>
      </button>
      <button
        type="button"
        title="展开 3D 悬浮形象"
        aria-label="展开 CrowdBot 悬浮形象"
        class="w-full py-1 text-xs font-bold text-slate-400 hover:text-sky-500 border-t border-slate-200/80 dark:border-slate-700/80 bg-slate-50/80 dark:bg-slate-800/60 transition-colors cursor-pointer"
        @click="restoreFromEdge"
      >
        «
      </button>
    </div>
  </Transition>

  <!-- Slide-Out Right Drawer -->
  <CrowdBotDrawer
    v-model:show="drawerShow"
    :workspace-mode="workspaceMode"
    :active-route="route.path"
  />
</template>

<style scoped>
@keyframes crowdBotBob {
  0%,
  100% {
    transform: translateY(0);
  }
  50% {
    transform: translateY(-7px);
  }
}

.crowdbot-float {
  animation: crowdBotBob 3.2s ease-in-out infinite;
}

.crowdbot-aura {
  background: radial-gradient(circle, rgba(56, 189, 248, 0.35) 0%, rgba(14, 165, 233, 0.08) 58%, transparent 75%);
  filter: blur(6px);
}

.crowdbot-pop-enter-active,
.crowdbot-pop-leave-active {
  transition: opacity 0.22s ease, transform 0.22s ease;
}

.crowdbot-pop-enter-from,
.crowdbot-pop-leave-to {
  opacity: 0;
  transform: translateY(10px) scale(0.94);
}

.crowdbot-bubble-enter-active,
.crowdbot-bubble-leave-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}

.crowdbot-bubble-enter-from,
.crowdbot-bubble-leave-to {
  opacity: 0;
  transform: translateX(8px);
}
</style>
