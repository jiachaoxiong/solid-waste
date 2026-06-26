<template>
  <div class="my-waste page-container">
    <PageHeader title="我的固废" description="管理已发布的固废信息">
      <template #extra>
        <el-button type="primary" @click="$router.push('/producer/waste/publish')">发布固废</el-button>
      </template>
    </PageHeader>

    <SkeletonTable v-if="loading" :rows="5" />
    <template v-else>
    <el-card style="margin-top:16px">
      <el-table :data="tableData" stripe>
        <el-table-column prop="wasteName" label="固废名称" min-width="160" />
        <el-table-column prop="categoryName" label="分类" width="100" align="center" />
        <el-table-column prop="quantity" label="数量(吨)" width="100" align="center" />
        <el-table-column prop="status" label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'PUBLISHED' ? 'success' : 'info'">
              {{ row.status === 'PUBLISHED' ? '已发布' : '已下架' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="publishTime" label="发布时间" width="180" align="center" />
        <el-table-column label="操作" width="180" fixed="right" align="center">
          <template #default="{ row }">
            <el-button type="primary" link @click="handleEdit(row)">编辑</el-button>
            <el-button v-if="row.status === 'PUBLISHED'" type="danger" link @click="handleOffline(row)">下架</el-button>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState v-if="tableData.length === 0" description="暂无固废信息，点击发布固废开始" />

      <div class="pagination-wrap" v-if="total > 0">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          @change="loadData"
        />
      </div>
    </el-card>
    </template>

    <!-- 编辑弹窗 -->
    <el-dialog v-model="editVisible" title="编辑固废信息" width="600px">
      <el-form :model="editForm" label-width="100px">
        <el-form-item label="固废名称">
          <el-input v-model="editForm.wasteName" />
        </el-form-item>
        <el-form-item label="数量(吨)">
          <el-input-number v-model="editForm.quantity" :min="0" style="width:100%" />
        </el-form-item>
        <el-form-item label="存放地址">
          <el-input v-model="editForm.storageAddress" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="editForm.description" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" @click="handleUpdate" :loading="updating">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getMyWaste, updateWaste, offlineWaste } from '../../api/producer'
import { getUserInfo } from '../../utils/auth'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

const userInfo = computed(() => getUserInfo())
const loading = ref(false)
const updating = ref(false)
const tableData = ref([])
const page = ref(1)
const size = ref(10)
const total = ref(0)

const editVisible = ref(false)
const editForm = reactive({ id: null, wasteName: '', quantity: 0, storageAddress: '', description: '' })

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await getMyWaste(userInfo.value?.enterpriseId, page.value, size.value)
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

function handleEdit(row) {
  editForm.id = row.id
  editForm.wasteName = row.wasteName
  editForm.quantity = row.quantity
  editForm.storageAddress = row.storageAddress || ''
  editForm.description = row.description || ''
  editVisible.value = true
}

async function handleUpdate() {
  updating.value = true
  try {
    await updateWaste(editForm.id, editForm)
    ElMessage.success('修改成功')
    editVisible.value = false
    loadData()
  } catch (e) { /* ignore */ }
  finally { updating.value = false }
}

async function handleOffline(row) {
  try {
    await ElMessageBox.confirm('确认下架该固废信息？', '提示', { type: 'warning' })
    await offlineWaste(row.id)
    ElMessage.success('已下架')
    loadData()
  } catch (e) { /* cancelled or error */ }
}
</script>

<style scoped>
.my-waste h3 { font-size: 20px; color: #303133; }
.page-header { display: flex; justify-content: space-between; align-items: center; }
.pagination-wrap { margin-top: 16px; display: flex; justify-content: flex-end; }
</style>
