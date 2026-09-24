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
        <!--
          分类是**必填**的：后端 PUT /producer/waste/{id} 复用的是 WastePublishDTO，
          其中 categoryId 带 @NotNull，不传就必定 400「固废分类不能为空」。
          本弹窗此前没有这个输入框，导致「保存修改」从来没有成功过。
        -->
        <el-form-item label="固废分类">
          <el-select v-model="editForm.categoryId" placeholder="请选择固废分类" style="width:100%">
            <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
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
/**
 * 我的固废页面 —— 管理已发布的固废信息
 *
 * 功能：
 * - 列表展示已发布/已下架的固废
 * - 编辑固废信息（名称、分类、数量、存放地址、备注）
 * - 下架固废（确认弹窗）
 * - 分页
 * - 跳转到发布固废页面
 */
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getMyWaste, updateWaste, offlineWaste } from '../../api/producer'
import { useAuthStore } from '@/stores/useAuthStore'
import { WASTE_ROOT_CATEGORIES } from '@/constants/wasteCategories'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

const authStore = useAuthStore()

/** 固废分类下拉选项（与「发布固废」「固废市场」共用同一份常量） */
const categories = WASTE_ROOT_CATEGORIES

/** 列表加载状态 */
const loading = ref(false)

/** 更新按钮加载状态 */
const updating = ref(false)

/** 固废列表数据 */
const tableData = ref([])

/** 分页参数 */
const page = ref(1)
const size = ref(10)
const total = ref(0)

/** 编辑弹窗可见性 */
const editVisible = ref(false)

/**
 * 编辑表单数据
 *
 * <b>字段名必须与后端 `WastePublishDTO` 对齐</b>（更新接口复用的就是这个 DTO）：
 * 其中 `categoryId` / `wasteName` / `quantity` / `storageAddress` 都是必填，
 * 因此 `categoryId` 必须一并提交 —— 它曾经完全缺失，导致保存修改必定 400。
 *
 * 遗留（待决策）：`description`（备注）在 `WastePublishDTO` 与 `t_waste_info` 中
 * 都没有对应字段/列，填了不会落库。
 */
const editForm = reactive({
  id: null,
  wasteName: '',
  categoryId: null,
  quantity: 0,
  storageAddress: '',
  description: ''
})

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await getMyWaste(authStore.userInfo?.enterpriseId, page.value, size.value)
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

function handleEdit(row) {
  editForm.id = row.id
  editForm.wasteName = row.wasteName
  // 列表返回的是固废实体，本身就带 categoryId；带上它才能通过后端的 @NotNull 校验
  editForm.categoryId = row.categoryId
  editForm.quantity = row.quantity
  editForm.storageAddress = row.storageAddress || ''
  editForm.description = row.description || ''
  editVisible.value = true
}

async function handleUpdate() {
  updating.value = true
  try {
    // 固废ID 走路径变量，请求体里只保留 DTO 认识的字段（WastePublishDTO 没有 id）
    const { id, ...payload } = editForm
    await updateWaste(id, payload)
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
