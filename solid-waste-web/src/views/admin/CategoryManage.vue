<template>
  <div class="category-manage page-container">
    <PageHeader title="分类管理" description="管理固废分类体系">
      <template #extra>
        <el-button type="primary" @click="openAdd">新增分类</el-button>
      </template>
    </PageHeader>

    <SkeletonTable v-if="loading" :rows="5" />
    <template v-else>
    <el-card style="margin-top:16px">
      <el-table :data="tableData" stripe row-key="id" default-expand-all>
        <el-table-column prop="categoryName" label="分类名称" min-width="180" />
        <el-table-column prop="categoryCode" label="分类编码" width="140" align="center" />
        <el-table-column prop="level" label="层级" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.level === 1 ? '' : row.level === 2 ? 'success' : 'info'">
              {{ row.level === 1 ? '一级' : row.level === 2 ? '二级' : '三级' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="描述" min-width="200" show-overflow-tooltip />
        <el-table-column prop="sortOrder" label="排序" width="80" align="center" />
        <el-table-column prop="createTime" label="创建时间" width="180" align="center" />
        <el-table-column label="操作" width="160" fixed="right" align="center">
          <template #default="{ row }">
            <el-button type="primary" link @click="openEdit(row)">编辑</el-button>
            <el-button type="danger" link @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState v-if="tableData.length === 0" description="暂无分类数据" />
    </el-card>
    </template>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑分类' : '新增分类'" width="520px">
      <el-form :model="catForm" label-width="100px">
        <el-form-item label="分类名称">
          <el-input v-model="catForm.categoryName" placeholder="请输入分类名称" />
        </el-form-item>
        <el-form-item label="分类编码">
          <el-input v-model="catForm.categoryCode" placeholder="请输入分类编码" />
        </el-form-item>
        <el-form-item label="父级分类">
          <el-tree-select
            v-model="catForm.parentId"
            :data="treeData"
            :props="{ label: 'name', value: 'id', children: 'children' }"
            placeholder="请选择父级分类（留空则为一级分类）"
            clearable
            check-strictly
            style="width:100%"
          />
        </el-form-item>
        <el-form-item label="层级">
          <el-input-number v-model="catForm.level" :min="1" :max="3" style="width:100%" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="catForm.sortOrder" :min="0" style="width:100%" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="catForm.description" type="textarea" :rows="3" placeholder="请输入分类描述" />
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
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '../../utils/request'
import { getCategories } from '../../api/public'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

const loading = ref(false)
const saving = ref(false)
const tableData = ref([])
const treeData = ref([])

const dialogVisible = ref(false)
const isEdit = ref(false)
const catForm = reactive({ id: null, categoryName: '', categoryCode: '', parentId: null, level: 1, sortOrder: 0, description: '' })

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const [listRes, treeRes] = await Promise.all([
      request.get('/admin/category/list'),
      getCategories()
    ])
    tableData.value = listRes.data || []
    treeData.value = treeRes.data || []
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

function openAdd() {
  isEdit.value = false
  Object.assign(catForm, { id: null, categoryName: '', categoryCode: '', parentId: null, level: 1, sortOrder: 0, description: '' })
  dialogVisible.value = true
}

function openEdit(row) {
  isEdit.value = true
  Object.assign(catForm, row)
  dialogVisible.value = true
}

async function handleSave() {
  saving.value = true
  try {
    if (isEdit.value) {
      await request.put(`/admin/category/${catForm.id}`, catForm)
      ElMessage.success('修改成功')
    } else {
      await request.post('/admin/category', catForm)
      ElMessage.success('添加成功')
    }
    dialogVisible.value = false
    loadData()
  } catch (e) { /* ignore */ }
  finally { saving.value = false }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm('确认删除该分类？若存在子分类将一并删除', '警告', { type: 'warning' })
    await request.delete(`/admin/category/${row.id}`)
    ElMessage.success('已删除')
    loadData()
  } catch (e) { /* cancelled */ }
}
</script>

<style scoped>
.category-manage h3 { font-size: 20px; color: #303133; }
.page-header { display: flex; justify-content: space-between; align-items: center; }
</style>
