import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import OpsView from '@/views/OpsView.vue'
import ResearchView from '@/views/ResearchView.vue'
import WorkerView from '@/views/WorkerView.vue'
import type { WorkspaceMode } from '@/types/crowdos'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    workspaceMode?: WorkspaceMode
    mobileCompact?: boolean
  }
}

const routes: RouteRecordRaw[] = [
  {
    path: '/',
    name: 'ops',
    component: OpsView,
    meta: {
      title: '实景采集工作台',
      workspaceMode: 'FIELD_OPS'
    }
  },
  {
    path: '/ops',
    name: 'ops-alias',
    component: OpsView,
    meta: {
      title: '实景采集工作台',
      workspaceMode: 'FIELD_OPS'
    }
  },
  {
    path: '/research',
    name: 'research',
    component: ResearchView,
    meta: {
      title: '科研实验平台',
      workspaceMode: 'RESEARCH'
    }
  },
  {
    path: '/worker',
    name: 'worker',
    component: WorkerView,
    meta: {
      title: '工人采集端',
      workspaceMode: 'WORKER',
      mobileCompact: true
    }
  },
  {
    path: '/worker.html',
    name: 'worker-html',
    component: WorkerView,
    meta: {
      title: '工人采集端',
      workspaceMode: 'WORKER',
      mobileCompact: true
    }
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/'
  }
]

const router = createRouter({
  history: createWebHistory('/'),
  routes
})

router.afterEach((to) => {
  const section = to.meta.title ? `${to.meta.title} · ` : ''
  document.title = `${section}CrowdOS v1.8.1 — 开源物理世界众包采集与群智感知平台`
})

export default router
