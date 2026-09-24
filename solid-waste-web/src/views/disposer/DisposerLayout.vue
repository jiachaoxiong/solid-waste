<template>
  <el-container class="dashboard-layout">
    <!-- 可折叠侧边栏 -->
    <el-aside :width="sidebarWidth" class="sidebar">
      <div class="logo-area">
        <span v-if="!appStore.sidebarCollapsed" class="logo-text">♻️ 处置企业端</span>
        <span v-else class="logo-icon">♻️</span>
      </div>
      <el-menu
        :default-active="activeMenu"
        :collapse="appStore.sidebarCollapsed"
        router
        background-color="var(--sidebar-bg)"
        text-color="var(--sidebar-text)"
        active-text-color="var(--sidebar-active-text)"
        class="sidebar-menu"
      >
        <el-menu-item index="/disposer/dashboard">
          <el-icon><DataAnalysis /></el-icon>
          <template #title>工作台</template>
        </el-menu-item>
        <el-menu-item index="/disposer/enterprise">
          <el-icon><OfficeBuilding /></el-icon>
          <template #title>企业信息</template>
        </el-menu-item>
        <el-menu-item index="/disposer/products">
          <el-icon><Goods /></el-icon>
          <template #title>再生产品</template>
        </el-menu-item>
        <el-menu-item index="/disposer/market">
          <el-icon><ShoppingCart /></el-icon>
          <template #title>固废市场</template>
        </el-menu-item>
        <el-menu-item index="/disposer/plans">
          <el-icon><Tickets /></el-icon>
          <template #title>处置方案</template>
        </el-menu-item>
        <el-menu-item index="/disposer/orders">
          <el-icon><Document /></el-icon>
          <template #title>处置订单</template>
        </el-menu-item>
      </el-menu>
      <div class="collapse-btn" @click="appStore.toggleSidebar()">
        <el-icon :size="18">
          <Fold v-if="!appStore.sidebarCollapsed" />
          <Expand v-else />
        </el-icon>
      </div>
    </el-aside>

    <el-container>
      <el-header class="topbar">
        <div class="topbar-left"><AppBreadcrumb /></div>
        <div class="topbar-right">
          <AppNotification />
          <ThemeToggle />
          <el-dropdown @command="handleCmd" trigger="click">
            <span class="user-avatar">
              <el-icon><UserFilled /></el-icon>
              <span class="user-name">{{ authStore.userInfo?.username || '用户' }}</span>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="portal">返回前台</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>
      <el-main class="main-content"><router-view /></el-main>
    </el-container>
    <AiChatWidget />
  </el-container>
</template>

<script setup>
/**
 * 处置企业后台布局 —— 侧边栏 + 顶栏 + 主内容区 + AI 客服悬浮按钮
 *
 * 侧边栏菜单：工作台、企业信息、再生产品、固废市场、处置方案、处置订单
 * 顶栏：面包屑、通知铃铛、主题切换、用户下拉菜单
 */
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/useAuthStore'
import { useAppStore } from '@/stores/useAppStore'
import AppBreadcrumb from '@/components/AppBreadcrumb.vue'
import AppNotification from '@/components/AppNotification.vue'
import ThemeToggle from '@/components/ThemeToggle.vue'
import AiChatWidget from '@/views/components/AiChatWidget.vue'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const appStore = useAppStore()

/**
 * 子页面 → 所属菜单项
 *
 * 「提交处置方案」(/disposer/plan/:wasteId) 与「运输路线」(/disposer/route/:orderId)
 * 这两个页面**不在侧边栏里**，直接用 route.path 去匹配菜单 index 会一个都不高亮，
 * 用户就看不出自己当前在哪个栏目。这里把它们归到语义上的父栏目。
 *
 * 注意前缀都带结尾斜杠：'/disposer/plans' 不会被 '/disposer/plan/' 误匹配。
 */
const SUB_PAGE_MENU = [
  { prefix: '/disposer/plan/', menu: '/disposer/plans' },    // 提交方案属于「处置方案」
  { prefix: '/disposer/route/', menu: '/disposer/orders' }   // 运输路线属于「处置订单」
]

/** 当前激活的菜单项 —— 子页面回退到其父栏目，其余按路径精确匹配 */
const activeMenu = computed(() => {
  const hit = SUB_PAGE_MENU.find((m) => route.path.startsWith(m.prefix))
  return hit ? hit.menu : route.path
})

/** 侧边栏宽度 —— 折叠时 64px，展开时 220px */
const sidebarWidth = computed(() => appStore.sidebarCollapsed ? '64px' : '220px')

/**
 * 顶栏用户下拉命令处理
 * @param {string} command logout 退出登录 | portal 返回前台首页
 */
function handleCmd(command) {
  if (command === 'logout') authStore.logout()
  else if (command === 'portal') router.push('/')
}
</script>

<style scoped>
.dashboard-layout { height: 100vh; }
.sidebar { background-color: var(--sidebar-bg); overflow-y: auto; transition: width 0.3s ease; display: flex; flex-direction: column; }
.logo-area { height: 60px; display: flex; align-items: center; justify-content: center; border-bottom: 1px solid rgba(255, 255, 255, 0.08); }
.logo-text { font-size: 15px; color: #fff; font-weight: 600; }
.logo-icon { font-size: 22px; }
.sidebar-menu { border-right: none; flex: 1; }
/*
 * 当前栏目高亮
 * 原先只有 rgba(255,255,255,0.08) 的浅色背景 + 3px 左边框，在深绿侧边栏上几乎看不出来。
 * 改为实心主色块 + 白色加粗文字，与其它栏目形成明确区分。
 * 必须同时覆盖 :hover —— 否则鼠标移到当前项上时背景会被 hover 样式顶掉，看起来像"选中丢失"。
 */
.sidebar-menu .el-menu-item.is-active,
.sidebar-menu .el-menu-item.is-active:hover,
.sidebar-menu .el-menu-item.is-active:focus {
  background-color: var(--color-primary) !important;
  color: #fff !important;
  font-weight: 600;
}
.collapse-btn { height: 44px; display: flex; align-items: center; justify-content: center; cursor: pointer; color: var(--sidebar-text); border-top: 1px solid rgba(255, 255, 255, 0.08); transition: background 0.15s ease; }
.collapse-btn:hover { background: var(--sidebar-hover); }
.topbar { background: #fff; box-shadow: var(--shadow-sm); display: flex; align-items: center; justify-content: space-between; padding: 0 24px; height: 56px; }
.topbar-left { display: flex; align-items: center; }
.topbar-right { display: flex; align-items: center; gap: 8px; }
.user-avatar { display: flex; align-items: center; gap: 6px; cursor: pointer; color: var(--text-regular); font-size: 14px; }
.user-avatar:hover { color: var(--color-primary); }
.main-content { background: var(--page-bg); padding: 24px; overflow-y: auto; }
</style>
