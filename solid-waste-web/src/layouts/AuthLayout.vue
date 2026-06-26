<template>
  <div class="auth-layout">
    <div class="auth-bg"></div>
    <div class="auth-card">
      <router-view />
    </div>
    <div class="auth-footer">
      <span>京津冀典型固废综合管理系统 &copy; 2026</span>
    </div>
  </div>
</template>

<script setup>
/**
 * 认证页布局 —— 登录/注册页面通用
 * 绿色渐变背景 + 居中白色卡片 + 底部版权
 */
</script>

<style scoped>
.auth-layout {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  position: relative;
  overflow: hidden;
}
/* 背景：多层级绿色渐变 + 装饰圆形 */
.auth-bg {
  position: absolute;
  inset: 0;
  background: linear-gradient(160deg, #0d4a2b 0%, #1b6d3f 30%, #2d8a56 60%, #3ca96a 100%);
  z-index: 0;
}
.auth-bg::before {
  content: '';
  position: absolute;
  width: 600px;
  height: 600px;
  background: rgba(255, 255, 255, 0.05);
  border-radius: 50%;
  top: -200px;
  right: -150px;
}
.auth-bg::after {
  content: '';
  position: absolute;
  width: 400px;
  height: 400px;
  background: rgba(255, 255, 255, 0.03);
  border-radius: 50%;
  bottom: -100px;
  left: -100px;
}
.auth-card {
  position: relative;
  z-index: 1;
  width: 440px;
  background: #fff;
  border-radius: 12px;
  padding: 40px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.12);
}
.auth-footer {
  position: relative;
  z-index: 1;
  margin-top: 24px;
  color: rgba(255, 255, 255, 0.7);
  font-size: 13px;
}
</style>
