<template>
  <div class="my-products page-container">
    <PageHeader title="再生产品" description="管理再生产品信息">
      <template #extra>
        <el-button type="success" @click="openAdd">添加产品</el-button>
      </template>
    </PageHeader>

    <SkeletonTable v-if="loading" :rows="5" />
    <template v-else>
    <el-card style="margin-top:16px">
      <el-table :data="tableData" stripe>
        <el-table-column prop="name" label="产品名称" min-width="160" />
        <el-table-column prop="category" label="产品类别" width="120" align="center" />
        <el-table-column prop="price" label="参考价格(元)" width="120" align="center" />
        <el-table-column prop="unit" label="单位" width="80" align="center" />
        <el-table-column prop="createTime" label="创建时间" width="180" align="center" />
        <el-table-column label="操作" width="160" fixed="right" align="center">
          <template #default="{ row }">
            <el-button type="primary" link @click="openEdit(row)">编辑</el-button>
            <el-button type="danger" link @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <EmptyState v-if="tableData.length === 0" description="暂无再生产品，点击添加" />
    </el-card>
    </template>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑产品' : '添加产品'" width="520px">
      <el-form :model="prodForm" label-width="100px">
        <el-form-item label="产品名称">
          <el-input v-model="prodForm.name" placeholder="请输入产品名称" />
        </el-form-item>
        <el-form-item label="产品类别">
          <el-input v-model="prodForm.category" placeholder="如：再生骨料、再生砖" />
        </el-form-item>
        <el-form-item label="参考价格">
          <el-input-number v-model="prodForm.price" :min="0" :precision="2" style="width:100%" />
        </el-form-item>
        <el-form-item label="单位">
          <el-input v-model="prodForm.unit" placeholder="如：吨、立方米" />
        </el-form-item>
        <el-form-item label="产品描述">
          <el-input v-model="prodForm.description" type="textarea" :rows="3" placeholder="请输入产品描述" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSave" :loading="saving">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 再生产品管理 —— 处置企业管理再生产品信息
 *
 * 功能：列表展示、新增产品、编辑产品、删除产品
 * 产品字段：名称、类别、参考价格、单位、描述
 */
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getProducts, addProduct, updateProduct, deleteProduct } from '../../api/disposer'
import { useAuthStore } from '@/stores/useAuthStore'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

const authStore = useAuthStore()

/** 列表加载状态 */
const loading = ref(false)

/** 保存按钮加载状态 */
const saving = ref(false)

/** 产品列表数据 */
const tableData = ref([])

/** 新增/编辑弹窗 */
const dialogVisible = ref(false)
const isEdit = ref(false)

/** 产品表单数据 */
const prodForm = reactive({
  id: null, name: '', category: '', price: null, unit: '', description: ''
})

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await getProducts(authStore.userInfo?.userId)
    tableData.value = res.data || []
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

function openAdd() {
  isEdit.value = false
  Object.assign(prodForm, { id: null, name: '', category: '', price: null, unit: '', description: '' })
  dialogVisible.value = true
}

function openEdit(row) {
  isEdit.value = true
  Object.assign(prodForm, row)
  dialogVisible.value = true
}

async function handleSave() {
  saving.value = true
  try {
    if (isEdit.value) {
      await updateProduct(prodForm.id, prodForm)
      ElMessage.success('修改成功')
    } else {
      await addProduct(authStore.userInfo?.userId, prodForm)
      ElMessage.success('添加成功')
    }
    dialogVisible.value = false
    loadData()
  } catch (e) { /* ignore */ }
  finally { saving.value = false }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm('确认删除该产品？', '提示', { type: 'warning' })
    await deleteProduct(row.id)
    ElMessage.success('已删除')
    loadData()
  } catch (e) { /* cancelled */ }
}
</script>

<style scoped>
.my-products h3 { font-size: 20px; color: #303133; }
.page-header { display: flex; justify-content: space-between; align-items: center; }
</style>
