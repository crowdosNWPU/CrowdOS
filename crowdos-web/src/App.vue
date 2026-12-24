<script setup lang="ts">
import { computed } from 'vue'
import { RouterView } from 'vue-router'
import {
  NConfigProvider,
  NDialogProvider,
  NMessageProvider,
  darkTheme,
  dateZhCN,
  zhCN,
  type GlobalThemeOverrides
} from 'naive-ui'
import CrowdBotWidget from '@/components/crowdbot/CrowdBotWidget.vue'
import AppShell from '@/layouts/AppShell.vue'
import { useAppStore } from '@/stores/app'

const store = useAppStore()

const naiveTheme = computed(() => (store.theme === 'dark' ? darkTheme : null))

const themeOverrides = computed<GlobalThemeOverrides>(() => ({
  common: {
    primaryColor: '#0284c7',
    primaryColorHover: '#0ea5e9',
    primaryColorPressed: '#0369a1',
    primaryColorSuppl: '#38bdf8',
    borderRadius: '10px'
  }
}))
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
        <AppShell>
          <RouterView />
        </AppShell>
        <CrowdBotWidget />
      </NDialogProvider>
    </NMessageProvider>
  </NConfigProvider>
</template>
