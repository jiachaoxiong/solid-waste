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
        <el-table-column prop="productName" label="产品名称" min-width="140" />
        <el-table-column prop="category" label="产品类别" width="120" align="center" />
        <el-table-column prop="sourceWaste" label="原料固废" width="140" align="center" />
        <el-table-column prop="productDesc" label="产品描述" min-width="160" show-overflow-tooltip />
        <el-table-column prop="price" label="参考价格(元)" width="110" align="center" />
        <el-table-column prop="unit" label="单位" width="80" align="center" />
        <el-table-column prop="createTime" label="创建时间" width="170" align="center" />
        <el-table-column label="操作" width="140" fixed="right" align="center">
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
      <el-form :model="prodForm" :rules="rules" ref="formRef" label-width="100px">
        <el-form-item label="产品名称" prop="productName">
          <el-input v-model="prodForm.productName" placeholder="请输入产品名称" />
        </el-form-item>
        <el-form-item label="产品类别" prop="category">
          <el-input v-model="prodForm.category" placeholder="如：再生骨料、再生砖" />
        </el-form-item>
        <el-form-item label="原料固废" prop="sourceWaste">
          <el-input v-model="prodForm.sourceWaste" placeholder="如：由钢渣、粉煤灰资源化而来" />
        </el-form-item>
        <el-form-item label="参考价格" prop="price">
          <el-input-number v-model="prodForm.price" :min="0" :precision="2" style="width:100%" />
        </el-form-item>
        <el-form-item label="单位" prop="unit">
          <el-input v-model="prodForm.unit" placeholder="如：吨、立方米" />
        </el-form-item>
        <el-form-item label="产品描述" prop="productDesc">
          <el-input v-model="prodForm.productDesc" type="textarea" :rows="3" placeholder="请输入产品描述" />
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
 *
 * <b>字段名必须与后端 `DisposalProductDTO` 对齐</b>（`productName` / `productDesc` /
 * `sourceWaste` / `images`）：请求体按字段名反序列化，对不上的字段既不报错也不落库。
 * 这里曾经用 `name` / `category` / `price` / `unit` / `description`，其中
 * `productName` 缺失直接触发 `@NotBlank`，导致**新增与编辑必定 400「产品名称不能为空」**；
 * 列表列也读的是不存在的键，整张表恒为空。
 *
 * 已移除又恢复的字段：「产品类别 / 参考价格 / 单位」在第一批修复中曾因
 * `t_disposal_product` 没有这三列而被移除（填了只进不出），V3 迁移补上库列后已恢复。
 *
 * 未使用：`images`（产品图片，DTO 里是图片地址的 JSON 数组字符串）目前没有上传入口，
 * 保持不传 —— 它非必填，不传即为 null。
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

/** 表单引用 —— 用于产品名称的必填校验 */
const formRef = ref(null)

/**
 * 产品表单数据 —— 键名必须与 DisposalProductDTO 一致
 * `id` 仅前端用于区分新增/编辑，请求体里会由 buildPayload() 去掉（DTO 无此字段）。
 *
 * `category` / `price` / `unit` 在第一批曾因后端无对应库列而被移除，
 * V3 迁移补列后恢复 —— 价格必须与单位成对出现，"元"本身没有意义。
 */
const prodForm = reactive({
  id: null,
  productName: '',
  category: '',
  sourceWaste: '',
  price: null,
  unit: '',
  productDesc: ''
})

/** 与后端 @NotBlank(message = "产品名称不能为空") 对应的前端校验，避免白跑一次请求 */
const rules = {
  productName: [{ required: true, message: '请输入产品名称', trigger: 'blur' }]
}

const emptyForm = {
  id: null, productName: '', category: '', sourceWaste: '', price: null, unit: '', productDesc: ''
}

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
  Object.assign(prodForm, emptyForm)
  dialogVisible.value = true
}

function openEdit(row) {
  isEdit.value = true
  // 只取表单需要的字段：直接把整行 assign 进来会把 status/createTime 等一并塞进请求体
  Object.assign(prodForm, {
    id: row.id,
    productName: row.productName || '',
    category: row.category || '',
    sourceWaste: row.sourceWaste || '',
    price: row.price ?? null,
    unit: row.unit || '',
    productDesc: row.productDesc || ''
  })
  dialogVisible.value = true
}

/**
 * 组装请求体：去掉仅前端使用的 `id`
 * <p>
 * `id` 走路径变量（编辑）或由服务端生成（新增），`DisposalProductDTO` 里没有这个字段，
 * 混在请求体里只会成为"后端不认识的键"。
 */
function buildPayload() {
  const { id, ...payload } = prodForm
  return payload
}

async function handleSave() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (valid === false) return
  saving.value = true
  try {
    if (isEdit.value) {
      await updateProduct(prodForm.id, buildPayload())
      ElMessage.success('修改成功')
    } else {
      await addProduct(authStore.userInfo?.userId, buildPayload())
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
