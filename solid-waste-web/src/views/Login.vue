<template>
  <div class="login-page">
    <h1 class="login-title">🌿 欢迎回来</h1>
    <p class="login-subtitle">登录京津冀典型固废综合管理系统</p>
    <el-form :model="form" :rules="rules" ref="formRef" label-width="0" size="large">
      <el-form-item prop="username">
        <el-input v-model="form.username" placeholder="请输入用户名" :prefix-icon="User" />
      </el-form-item>
      <el-form-item prop="password">
        <el-input v-model="form.password" type="password" placeholder="请输入密码" :prefix-icon="Lock" show-password />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" size="large" style="width:100%;border-radius:8px;" @click="handleLogin" :loading="loading">
          登 录
        </el-button>
      </el-form-item>
    </el-form>
    <div class="form-footer">
      还没有账号？<router-link to="/register">立即注册</router-link>
    </div>
  </div>
</template>

<script setup>
/**
 * 登录页面 —— 用户名 + 密码登录
 *
 * 流程：
 * 1. 表单验证（用户名、密码必填）
 * 2. 调用 login API 获取 JWT Token
 * 3. 将 Token 和用户信息存入 useAuthStore
 * 4. 根据角色跳转到对应后台首页
 */
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { login } from '@/api/auth'
import { useAuthStore } from '@/stores/useAuthStore'

/** 路由实例 —— 用于登录成功后跳转 */
const router = useRouter()

/** 认证状态管理 —— 存储 Token 和用户信息 */
const authStore = useAuthStore()

/** 表单组件引用 —— 用于调用 validate() 方法 */
const formRef = ref(null)

/** 登录按钮加载状态 —— 防止重复提交 */
const loading = ref(false)

/** 登录表单数据 —— 双向绑定到输入框 */
const form = reactive({
  username: '',  // 用户名
  password: ''   // 密码
})

/** 表单校验规则 */
const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

/**
 * 处理登录提交
 * 1. 表单验证
 * 2. 调用登录 API
 * 3. 存储 Token 和用户信息
 * 4. 根据角色跳转：PRODUCER → /producer, DISPOSER → /disposer, ADMIN → /admin
 */
async function handleLogin() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    const res = await login(form)
    authStore.setAuth(res.data.token, res.data)
    ElMessage.success('登录成功')
    const role = res.data.role
    if (role === 'PRODUCER') router.push('/producer')
    else if (role === 'DISPOSER') router.push('/disposer')
    else if (role === 'ADMIN') router.push('/admin')
    else router.push('/')
  } catch { /* 错误已在拦截器中处理 */ }
  finally { loading.value = false }
}
</script>

<style scoped>
.login-title { text-align: center; font-size: 22px; color: var(--text-primary); margin-bottom: 4px; }
.login-subtitle { text-align: center; color: var(--text-secondary); margin-bottom: 28px; font-size: 14px; }
.form-footer { text-align: center; color: var(--text-secondary); font-size: 14px; }
.form-footer a { color: var(--color-primary); font-weight: 600; }
</style>
