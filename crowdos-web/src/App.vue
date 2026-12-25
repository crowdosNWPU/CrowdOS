<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { RouterView, useRoute } from 'vue-router'
import {
  NConfigProvider,
  NDialogProvider,
  NMessageProvider,
  darkTheme,
  dateZhCN,
  zhCN
} from 'naive-ui'
import CrowdBotWidget from '@/components/crowdbot/CrowdBotWidget.vue'
import AppShell from '@/layouts/AppShell.vue'
import { useAppStore } from '@/stores/app'
import { getCrowdOSThemeOverrides } from '@/styles/themeOverrides'

const route = useRoute()
const store = useAppStore()

const naiveTheme = computed(() => (store.theme === 'dark' ? darkTheme : null))
const themeOverrides = computed(() => getCrowdOSThemeOverrides(store.theme))

const isStandaloneMobile = computed<boolean>(
  () =>
    route.meta.mobileCompact === true ||
    route.path === '/worker' ||
    route.path === '/worker.html'
)

onMounted(() => {
  void store.bootstrap()
})

onBeforeUnmount(() => {
  store.disconnectSse()
})
</script>

<template>
  <NConfigProvider
    :theme="naiveTheme"
    :theme-overrides="themeOverrides"
    :locale="zhCN"
    :date-locale="dateZhCN"
  >
    <NMessageProvider>
      <NDialogProvider>
        <!-- Standalone Native-Style Mobile App Shell on /worker (Zero PC Header Clutter) -->
        <template v-if="isStandaloneMobile">
          <div class="min-h-screen bg-[var(--crowdos-bg)] text-[var(--crowdos-text)]">
            <RouterView v-slot="{ Component }">
              <Transition name="crowdos-view" mode="out-in">
                <component :is="Component" />
              </Transition>
            </RouterView>
          </div>
        </template>

        <!-- Clean Desktop Shell with Collapsible Left Sidebar & 56px Topbar -->
        <template v-else>
          <AppShell>
            <RouterView v-slot="{ Component }">
              <Transition name="crowdos-view" mode="out-in">
                <component :is="Component" />
              </Transition>
            </RouterView>
          </AppShell>
          <CrowdBotWidget />
        </template>
      </NDialogProvider>
    </NMessageProvider>
  </NConfigProvider>
</template>
