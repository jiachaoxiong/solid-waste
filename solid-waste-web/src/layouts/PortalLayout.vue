<template>
  <div class="portal-layout">
    <!-- 顶部导航 -->
    <header class="portal-header">
      <div class="header-inner">
        <router-link to="/" class="logo">
          <span class="logo-icon">🌿</span>
          <span class="logo-text">京津冀固废管理平台</span>
        </router-link>
        <nav class="nav-links">
          <router-link to="/">首页</router-link>
          <router-link to="/waste-list">固废市场</router-link>
          <template v-if="authStore.isLoggedIn">
            <el-dropdown @command="handleUserCmd">
              <span class="user-info">
                <el-icon><UserFilled /></el-icon>
                {{ authStore.userInfo?.username || '用户' }}
              </span>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="dashboard">进入工作台</el-dropdown-item>
                  <el-dropdown-item command="logout">退出登录</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
          <template v-else>
            <router-link to="/login">登录</router-link>
            <router-link to="/register" class="btn-register">注册</router-link>
          </template>
          <!-- 暗色模式切换 -->
          <ThemeToggle />
        </nav>
      </div>
    </header>

    <!-- 页面内容 -->
    <main class="portal-main">
      <router-view />
    </main>

    <!-- 底部 -->
    <footer class="portal-footer">
      <p>京津冀典型固废综合管理系统 &copy; 2026 版权所有 | 推动固废资源化高效利用</p>
    </footer>

    <!-- AI 客服 -->
    <AiChatWidget />
  </div>
</template>

<script setup>
/**
 * 门户布局 —— 公开页面的外层容器
 *
 * 包含：
 * - 顶部导航栏：Logo、路由链接、用户下拉菜单/登录注册按钮、主题切换
 * - 主内容区：router-view 渲染子路由页面
 * - 底部版权信息
 * - AI 客服悬浮组件
 */
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/useAuthStore'
import AiChatWidget from '@/views/components/AiChatWidget.vue'
import ThemeToggle from '@/components/ThemeToggle.vue'

/** 路由实例 —— 用于编程式导航 */
const router = useRouter()

/** 认证状态管理 —— 判断登录状态和角色 */
const authStore = useAuthStore()

/**
 * 用户下拉菜单命令处理
 * @param {string} command logout 退出登录 | dashboard 进入对应角色后台
 */
function handleUserCmd(command) {
  if (command === 'logout') {
    authStore.logout()
  } else if (command === 'dashboard') {
    const role = authStore.role
    if (role === 'PRODUCER') router.push('/producer')
    else if (role === 'DISPOSER') router.push('/disposer')
    else if (role === 'ADMIN') router.push('/admin')
  }
}
</script>

<style scoped>
.portal-layout {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--page-bg);
}
.portal-header {
  background: #fff;
  box-shadow: var(--shadow-sm);
  position: sticky;
  top: 0;
  z-index: 100;
  height: 60px;
}
.header-inner {
  max-width: 1200px;
  margin: 0 auto;
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0 24px;
  height: 100%;
}
.logo {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 18px;
  font-weight: bold;
  color: var(--color-primary-dark);
}
.logo-icon { font-size: 24px; }
.nav-links {
  display: flex;
  gap: 24px;
  align-items: center;
}
.nav-links a {
  color: var(--text-regular);
  font-size: 14px;
  transition: color 0.15s ease;
}
.nav-links a:hover { color: var(--color-primary); }
.nav-links a.router-link-active { color: var(--color-primary); font-weight: 600; }
.btn-register {
  background: var(--color-primary);
  color: #fff !important;
  padding: 8px 20px;
  border-radius: 9999px;
  transition: background 0.15s ease;
}
.btn-register:hover { background: var(--color-primary-light) !important; }
.user-info {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--color-primary);
  cursor: pointer;
  font-size: 14px;
}
.portal-main { flex: 1; }
.portal-footer {
  background: var(--text-primary);
  color: var(--text-secondary);
  text-align: center;
  padding: 24px;
  font-size: 13px;
}
</style>
