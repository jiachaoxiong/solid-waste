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
        <!--
          刻意不写 prop="level"：层级不是后端字段（实体与库都没有 level 列），
          写上会让人误以为数据里有这个键；该列完全由插槽按 parent_id 推导渲染。
        -->
        <el-table-column label="层级" width="80" align="center">
          <template #default="{ row }">
            <!-- 层级由 parent_id 推导（后端与库里都没有 level 列），不再读 row.level -->
            <el-tag size="small" :type="levelOf(row) === 1 ? 'primary' : 'success'">
              {{ levelOf(row) === 1 ? '一级' : '二级' }}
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
        <!--
          层级不再作为可编辑字段：它完全由「父级分类」决定，
          后端与 t_waste_category 也都没有 level 列（原先那个输入框填了也是白填）。
          这里改为只读展示推导结果。
        -->
        <el-form-item label="层级">
          <span class="derived-level">{{ formLevel === 1 ? '一级分类' : `${formLevel} 级分类` }}</span>
          <span class="hint">由「父级分类」决定，无需填写</span>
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
/**
 * 分类管理页面 —— 管理固废三级分类体系
 *
 * 功能：
 * - 分类列表：展示分类名称、编码、层级、排序号
 * - 新增/编辑：树形选择父级分类、设置层级(1-3)、排序号
 * - 删除：弹窗确认后删除
 */
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getCategoryList, addCategory, updateCategory, deleteCategory } from '@/api/admin'
import { getCategories } from '@/api/public'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

/** 列表加载状态 */
const loading = ref(false)

/** 保存按钮加载状态 */
const saving = ref(false)

/** 分类表格数据 */
const tableData = ref([])

/** 分类树数据 —— 用于父级分类选择器 */
const treeData = ref([])

/** 新增/编辑弹窗 */
const dialogVisible = ref(false)
const isEdit = ref(false)

/**
 * 分类表单数据
 *
 * <b>没有 `level` 字段</b>：`t_waste_category` 与 `WasteCategory` 实体都没有层级列，
 * 原先这个字段填了只会被后端静默丢弃，而表格又去读 `row.level`（永远是 undefined），
 * 于是"层级"列恒显示"三级"。现在层级一律由 `parent_id` 推导。
 */
const catForm = reactive({
  id: null,
  categoryName: '',  // 分类名称
  categoryCode: '',  // 分类编码
  parentId: null,    // 父级分类 ID（决定层级）
  sortOrder: 0,      // 排序号
  description: ''    // 描述
})

/** id → 分类，供层级推导用 */
const categoryById = computed(() => new Map(tableData.value.map((c) => [c.id, c])))

/**
 * 沿 parent_id 向上推导某个分类的层级（一级 = 1）
 * <p>
 * 当前库里只有两级（4 个一级 + 21 个二级），但仍按"逐级上溯"实现：
 * 将来加第三级也能自动算对，不必回来改。`seen` 用于兜住脏数据造成的环状 parent_id。
 */
function levelOfId(id) {
  let level = 1
  const seen = new Set()
  let cur = categoryById.value.get(id)
  while (cur?.parentId && categoryById.value.has(cur.parentId) && !seen.has(cur.id)) {
    seen.add(cur.id)
    level += 1
    cur = categoryById.value.get(cur.parentId)
  }
  return level
}

/** 表格行的层级 */
function levelOf(row) {
  return levelOfId(row.id)
}

/** 弹窗里按当前所选父级推导出的层级（只读展示） */
const formLevel = computed(() =>
  catForm.parentId ? levelOfId(catForm.parentId) + 1 : 1
)

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const [listRes, treeRes] = await Promise.all([
      getCategoryList(),
      getCategories()
    ])
    tableData.value = listRes.data || []
    treeData.value = treeRes.data || []
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

function openAdd() {
  isEdit.value = false
  Object.assign(catForm, { id: null, categoryName: '', categoryCode: '', parentId: null, sortOrder: 0, description: '' })
  dialogVisible.value = true
}

function openEdit(row) {
  isEdit.value = true
  // 只取表单需要的字段：整行 assign 会把 id/createTime 等一并塞进请求体
  Object.assign(catForm, {
    id: row.id,
    categoryName: row.categoryName || '',
    categoryCode: row.categoryCode || '',
    parentId: row.parentId || null,
    sortOrder: row.sortOrder ?? 0,
    description: row.description || ''
  })
  dialogVisible.value = true
}

async function handleSave() {
  saving.value = true
  try {
    if (isEdit.value) {
      await updateCategory(catForm.id, catForm)
      ElMessage.success('修改成功')
    } else {
      await addCategory(catForm)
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
    await deleteCategory(row.id)
    ElMessage.success('已删除')
    loadData()
  } catch (e) { /* cancelled */ }
}
</script>

<style scoped>
.category-manage h3 { font-size: 20px; color: #303133; }
.page-header { display: flex; justify-content: space-between; align-items: center; }
/* 弹窗里只读展示的推导层级 */
.derived-level { color: var(--text-regular); }
.hint { color: #909399; font-size: 12px; margin-left: 8px; }
</style>
