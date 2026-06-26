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
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { login } from '@/api/auth'
import { useAuthStore } from '@/stores/useAuthStore'

const router = useRouter()
const authStore = useAuthStore()
const formRef = ref(null)
const loading = ref(false)
const form = reactive({ username: '', password: '' })
const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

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
