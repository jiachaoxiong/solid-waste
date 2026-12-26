<template>
  <div class="register-page">
    <h1 class="register-title">🌿 企业注册</h1>
    <p class="register-subtitle">加入京津冀固废管理平台</p>
    <el-form :model="form" :rules="rules" ref="formRef" label-width="0" size="large">
      <el-form-item prop="username">
        <el-input v-model="form.username" placeholder="用户名" :prefix-icon="User" />
      </el-form-item>
      <el-form-item prop="password">
        <el-input v-model="form.password" type="password" placeholder="密码（8-64位，需含字母和数字）" :prefix-icon="Lock" show-password />
      </el-form-item>
      <el-form-item prop="phone">
        <el-input v-model="form.phone" placeholder="手机号" :prefix-icon="Phone" />
      </el-form-item>
      <el-form-item prop="role">
        <div class="role-cards">
          <div class="role-card" :class="{ active: form.role === 'PRODUCER' }" @click="form.role = 'PRODUCER'">
            <div class="role-icon">🏭</div>
            <div class="role-name">固废产生企业</div>
            <div class="role-desc">我有固废需要处理</div>
          </div>
          <div class="role-card" :class="{ active: form.role === 'DISPOSER' }" @click="form.role = 'DISPOSER'">
            <div class="role-icon">♻️</div>
            <div class="role-name">固废处置企业</div>
            <div class="role-desc">我能处理/回收固废</div>
          </div>
        </div>
      </el-form-item>
      <el-form-item prop="enterpriseName">
        <el-input v-model="form.enterpriseName" placeholder="企业名称" :prefix-icon="OfficeBuilding" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" size="large" style="width:100%;border-radius:8px;" @click="handleRegister" :loading="loading">
          注 册
        </el-button>
      </el-form-item>
    </el-form>
    <div class="form-footer">
      已有账号？<router-link to="/login">立即登录</router-link>
    </div>
  </div>
</template>

<script setup>
/**
 * 注册页面 —— 企业用户注册
 *
 * 注册流程：
 * 1. 填写用户名、密码（至少6位）、手机号
 * 2. 选择角色：固废产生企业(FACTORY) 或 固废处置企业(RECYCLER)
 * 3. 填写企业名称
 * 4. 调用 register API，成功后自动登录并跳转到对应后台
 */
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock, Phone, OfficeBuilding } from '@element-plus/icons-vue'
import { register } from '@/api/auth'
import { useAuthStore } from '@/stores/useAuthStore'

/** 路由实例 */
const router = useRouter()

/** 认证状态管理 */
const authStore = useAuthStore()

/** 表单组件引用 */
const formRef = ref(null)

/** 注册按钮加载状态 */
const loading = ref(false)

/** 注册表单数据 —— 包含角色卡片选择和表单字段 */
const form = reactive({
  username: '',       // 用户名
  password: '',       // 密码（8-64位，需同时含字母和数字）
  phone: '',          // 手机号
  role: 'PRODUCER',   // 角色：PRODUCER 产生企业 | DISPOSER 处置企业
  enterpriseName: ''  // 企业名称
})

/** 表单校验规则 —— 必须与后端 RegisterDTO 的约束保持一致，否则用户会在提交后才被拒 */
const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 32, message: '用户名长度需在 3 到 32 个字符之间', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 8, max: 64, message: '密码长度需在 8 到 64 位之间', trigger: 'blur' },
    { pattern: /^(?=.*[A-Za-z])(?=.*\d).+$/, message: '密码需同时包含字母和数字', trigger: 'blur' }
  ],
  phone: [{ required: true, message: '请输入手机号', trigger: 'blur' }],
  role: [{ required: true, message: '请选择角色', trigger: 'change' }],
  enterpriseName: [{ required: true, message: '请输入企业名称', trigger: 'blur' }]
}

/**
 * 处理注册提交
 * 1. 表单验证 -> 2. 调用注册 API -> 3. 存储 Token -> 4. 跳转角色首页
 */
async function handleRegister() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    const res = await register(form)
    authStore.setAuth(res.data.token, res.data)
    ElMessage.success('注册成功')
    router.push(form.role === 'PRODUCER' ? '/producer' : '/disposer')
  } catch { /* 错误已在拦截器中处理 */ }
  finally { loading.value = false }
}
</script>

<style scoped>
.register-title { text-align: center; font-size: 22px; color: var(--text-primary); margin-bottom: 4px; }
.register-subtitle { text-align: center; color: var(--text-secondary); margin-bottom: 24px; font-size: 14px; }
.form-footer { text-align: center; color: var(--text-secondary); font-size: 14px; }
.form-footer a { color: var(--color-primary); font-weight: 600; }

.role-cards { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; width: 100%; }
.role-card {
  border: 2px solid var(--border-color); border-radius: 8px;
  padding: 16px; text-align: center; cursor: pointer;
  transition: all 0.15s ease;
}
.role-card:hover { border-color: var(--color-primary-light); }
.role-card.active {
  border-color: var(--color-primary);
  background-color: var(--color-primary-bg);
}
.role-icon { font-size: 32px; margin-bottom: 4px; }
.role-name { font-size: 13px; font-weight: 600; color: var(--text-primary); }
.role-desc { font-size: 11px; color: var(--text-secondary); margin-top: 2px; }
</style>
