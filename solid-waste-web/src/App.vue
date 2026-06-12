<template>
  <router-view />
</template>

<script setup>
// 京津冀典型固废综合管理系统 根组件
</script>

<style>
* {
  margin: 0;
  padding: 0;
  box-sizing: border-box;
}
body {
  font-family: 'Microsoft YaHei', 'Helvetica Neue', sans-serif;
  background-color: #f5f7fa;
  color: #333;
}
a {
  text-decoration: none;
  color: inherit;
}
/* 表格全局美化 */
.el-table {
  --el-table-border-color: #ebeef5;
}
.el-table th.el-table__cell {
  background-color: #f5f7fa;
  color: #606266;
  font-weight: 600;
  height: 48px;
}
.el-table td.el-table__cell {
  height: 48px;
}
.el-table--striped .el-table__body tr.el-table__row--striped td.el-table__cell {
  background-color: #fafafa;
}
/* 卡片圆角统一 */
.el-card {
  border-radius: 8px;
  border: 1px solid #ebeef5;
}
</style>
