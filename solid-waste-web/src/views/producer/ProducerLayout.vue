<template>
  <el-container class="dashboard-layout">
    <!-- 可折叠侧边栏 -->
    <el-aside :width="sidebarWidth" class="sidebar">
      <div class="logo-area">
        <span v-if="!appStore.sidebarCollapsed" class="logo-text">🌿 产生企业端</span>
        <span v-else class="logo-icon">🌿</span>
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
        <el-menu-item index="/producer/dashboard">
          <el-icon><DataAnalysis /></el-icon>
          <template #title>工作台</template>
        </el-menu-item>
        <el-menu-item index="/producer/enterprise">
          <el-icon><OfficeBuilding /></el-icon>
          <template #title>企业信息</template>
        </el-menu-item>
        <el-menu-item index="/producer/waste">
          <el-icon><Folder /></el-icon>
          <template #title>我的固废</template>
        </el-menu-item>
        <el-menu-item index="/producer/waste/publish">
          <el-icon><Plus /></el-icon>
          <template #title>发布固废</template>
        </el-menu-item>
        <el-menu-item index="/producer/orders">
          <el-icon><Document /></el-icon>
          <template #title>订单管理</template>
        </el-menu-item>
      </el-menu>
      <!-- 折叠按钮 -->
      <div class="collapse-btn" @click="appStore.toggleSidebar()">
        <el-icon :size="18">
          <Fold v-if="!appStore.sidebarCollapsed" />
          <Expand v-else />
        </el-icon>
      </div>
    </el-aside>

    <!-- 主内容区 -->
    <el-container>
      <el-header class="topbar">
        <div class="topbar-left">
          <AppBreadcrumb />
        </div>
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

      <el-main class="main-content">
        <router-view />
      </el-main>
    </el-container>
    <AiChatWidget />
  </el-container>
</template>

<script setup>
/**
 * 产生企业后台布局 —— 侧边栏 + 顶栏 + 主内容区 + AI 客服悬浮按钮
 *
 * 侧边栏菜单：工作台、企业信息、我的固废、发布固废、订单管理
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

/** 当前激活的菜单项 */
const activeMenu = computed(() => route.path)

/** 侧边栏宽度 —— 折叠时 64px，展开时 220px */
const sidebarWidth = computed(() => appStore.sidebarCollapsed ? '64px' : '220px')

/**
 * 顶栏用户下拉命令处理
 * @param {string} command logout 退出登录 | portal 返回前台首页
 */
function handleCmd(command) {
  if (command === 'logout') {
    authStore.logout()
  } else if (command === 'portal') {
    router.push('/')
  }
}
</script>

<style scoped>
.dashboard-layout { height: 100vh; }
.sidebar {
  background-color: var(--sidebar-bg);
  overflow-y: auto;
  transition: width 0.3s ease;
  display: flex;
  flex-direction: column;
}
.logo-area {
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}
.logo-text { font-size: 15px; color: #fff; font-weight: 600; }
.logo-icon { font-size: 22px; }
.sidebar-menu { border-right: none; flex: 1; }
/*
 * 当前栏目高亮 —— 与处置企业端保持一致：
 * 实心主色块 + 白色加粗文字（原先的 rgba(255,255,255,0.08) 在深绿侧边栏上几乎看不出来）。
 * 必须同时覆盖 :hover，否则鼠标移上去背景会被 hover 顶掉，像"选中丢失"。
 */
.sidebar-menu .el-menu-item.is-active,
.sidebar-menu .el-menu-item.is-active:hover,
.sidebar-menu .el-menu-item.is-active:focus {
  background-color: var(--color-primary) !important;
  color: #fff !important;
  font-weight: 600;
}
.collapse-btn {
  height: 44px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  color: var(--sidebar-text);
  border-top: 1px solid rgba(255, 255, 255, 0.08);
  transition: background 0.15s ease;
}
.collapse-btn:hover { background: var(--sidebar-hover); }

.topbar {
  background: #fff;
  box-shadow: var(--shadow-sm);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
  height: 56px;
}
.topbar-left { display: flex; align-items: center; }
.topbar-right { display: flex; align-items: center; gap: 8px; }
.user-avatar {
  display: flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  color: var(--text-regular);
  font-size: 14px;
}
.user-avatar:hover { color: var(--color-primary); }

.main-content {
  background: var(--page-bg);
  padding: 24px;
  overflow-y: auto;
}
</style>
