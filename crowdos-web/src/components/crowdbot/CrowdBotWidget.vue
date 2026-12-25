<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useAppStore } from '@/stores/app'
import type { WorkspaceMode } from '@/types/crowdos'
import CrowdBotDrawer from './CrowdBotDrawer.vue'

const route = useRoute()
const store = useAppStore()

const workspaceMode = computed<WorkspaceMode>(() => {
  const metaMode = route.meta.workspaceMode
  if (metaMode === 'RESEARCH' || metaMode === 'WORKER' || metaMode === 'FIELD_OPS') {
    return metaMode
  }
  if (route.path.startsWith('/research')) return 'RESEARCH'
  if (route.path.startsWith('/worker')) return 'WORKER'
  return 'FIELD_OPS'
})

const drawerShow = computed<boolean>({
  get: () => store.crowdBotOpen,
  set: (val: boolean) => {
    store.crowdBotOpen = val
  }
})
</script>

<template>
  <!-- Trigger is now cleanly docked inside the left sidebar in AppShell.vue so bottom-right forms are never obscured -->
  <CrowdBotDrawer
    v-model:show="drawerShow"
    :workspace-mode="workspaceMode"
    :active-route="route.path"
  />
</template>
