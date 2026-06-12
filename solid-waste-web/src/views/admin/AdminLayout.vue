<template>
  <el-container class="layout-container">
    <!-- 侧边栏 -->
    <el-aside width="220px" class="sidebar">
      <div class="logo-area">
        <h2>管理后台</h2>
      </div>
      <el-menu
        :default-active="activeMenu"
        router
        background-color="#304156"
        text-color="#bfcbd9"
        active-text-color="#F56C6C"
      >
        <el-menu-item index="/admin/dashboard">
          <el-icon><Monitor /></el-icon>
          <span>数据大屏</span>
        </el-menu-item>
        <el-menu-item index="/admin/enterprises">
          <el-icon><Checked /></el-icon>
          <span>企业审核</span>
        </el-menu-item>
        <el-menu-item index="/admin/categories">
          <el-icon><Menu /></el-icon>
          <span>分类管理</span>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <!-- 主内容 -->
    <el-container>
      <el-header class="topbar">
        <div class="topbar-left">
          <span>京津冀典型固废综合管理系统 - 管理后台</span>
        </div>
        <div class="topbar-right">
          <span class="user-name">{{ userInfo?.username || '管理员' }}</span>
          <el-dropdown @command="handleCmd">
            <el-icon style="cursor:pointer;margin-left:8px"><Setting /></el-icon>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="portal">返回前台</el-dropdown-item>
                <el-dropdown-item command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="main-content">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getUserInfo, logout } from '../../utils/auth'

const route = useRoute()
const router = useRouter()
const userInfo = computed(() => getUserInfo())
const activeMenu = computed(() => route.path)

function handleCmd(command) {
  if (command === 'logout') {
    logout()
  } else if (command === 'portal') {
    router.push('/')
  }
}
</script>

<style scoped>
.layout-container { height: 100vh; }
.sidebar { background-color: #304156; overflow-y: auto; }
.logo-area { height: 60px; display: flex; align-items: center; justify-content: center; border-bottom: 1px solid rgba(255,255,255,0.1); }
.logo-area h2 { font-size: 16px; color: #fff; }
.el-menu { border-right: none; }
.topbar { background: #fff; box-shadow: 0 1px 4px rgba(0,0,0,0.08); display: flex; align-items: center; justify-content: space-between; padding: 0 24px; height: 60px; }
.topbar-left { font-size: 16px; font-weight: 600; color: #303133; }
.topbar-right { display: flex; align-items: center; color: #606266; }
.user-name { margin-right: 8px; }
.main-content { background: #f5f7fa; padding: 24px; overflow-y: auto; }
</style>
