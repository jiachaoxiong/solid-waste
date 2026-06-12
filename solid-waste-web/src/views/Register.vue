<template>
  <div class="register-container">
    <div class="register-card">
      <h1>企业注册</h1>
      <p class="subtitle">加入京津冀固废管理平台</p>
      <el-form :model="form" :rules="rules" ref="formRef" label-width="0">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="用户名" size="large" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" type="password" placeholder="密码" size="large" show-password />
        </el-form-item>
        <el-form-item prop="phone">
          <el-input v-model="form.phone" placeholder="手机号" size="large" />
        </el-form-item>
        <el-form-item prop="role">
          <el-radio-group v-model="form.role">
            <el-radio-button value="PRODUCER">我是固废产生企业</el-radio-button>
            <el-radio-button value="DISPOSER">我是固废处置企业</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item prop="enterpriseName">
          <el-input v-model="form.enterpriseName" placeholder="企业名称" size="large" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" size="large" style="width:100%" @click="handleRegister" :loading="loading">注 册</el-button>
        </el-form-item>
      </el-form>
      <div class="login-link">
        已有账号？<router-link to="/login">立即登录</router-link>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { register } from '../api/auth'
import { setToken, setUserInfo } from '../utils/auth'

const router = useRouter()
const formRef = ref(null)
const loading = ref(false)
const form = reactive({ username: '', password: '', phone: '', role: 'PRODUCER', enterpriseName: '' })
const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }, { min: 6, message: '密码至少6位', trigger: 'blur' }],
  phone: [{ required: true, message: '请输入手机号', trigger: 'blur' }],
  role: [{ required: true, message: '请选择角色', trigger: 'change' }],
  enterpriseName: [{ required: true, message: '请输入企业名称', trigger: 'blur' }]
}

async function handleRegister() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    const res = await register(form)
    setToken(res.data.token)
    setUserInfo(res.data)
    ElMessage.success('注册成功')
    router.push(form.role === 'PRODUCER' ? '/producer' : '/disposer')
  } catch (e) {
    // 错误已在拦截器中处理
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.register-container {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #43e97b 0%, #38f9d7 100%);
}
.register-card {
  width: 460px;
  background: #fff;
  border-radius: 12px;
  padding: 40px;
  box-shadow: 0 20px 60px rgba(0,0,0,0.3);
}
.register-card h1 {
  font-size: 22px;
  text-align: center;
  margin-bottom: 8px;
}
.subtitle { text-align: center; color: #909399; margin-bottom: 24px; font-size: 14px; }
.login-link { text-align: center; color: #909399; font-size: 14px; }
.login-link a { color: #409EFF; }
</style>
