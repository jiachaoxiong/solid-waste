<template>
  <div class="knowledge-manage page-container">
    <PageHeader title="知识库管理" description="管理 AI 知识库文档">
      <template #extra>
        <el-button type="primary" @click="showCreateDialog">
          <el-icon><Plus /></el-icon> 新建知识库
        </el-button>
      </template>
    </PageHeader>

    <SkeletonTable v-if="loading" :rows="5" />
    <template v-else>
    <el-card>
      <el-table :data="kbList" stripe>
        <el-table-column prop="name" label="知识库名称" />
        <el-table-column prop="description" label="描述" />
        <el-table-column prop="createTime" label="创建时间" width="180" />
        <el-table-column label="操作" width="280">
          <template #default="{ row }">
            <el-button type="primary" link @click="showUploadDialog(row)">上传文档</el-button>
            <el-button type="info" link @click="showDocs(row)">查看文档</el-button>
            <el-button type="danger" link @click="handleDelete(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState v-if="kbList.length === 0" description="暂无知识库，点击新建开始" />
    </el-card>
    </template>

    <!-- 新建知识库对话框 -->
    <el-dialog v-model="createVisible" title="新建知识库" width="500px">
      <el-form :model="createForm" label-width="100px">
        <el-form-item label="知识库名称">
          <el-input v-model="createForm.name" placeholder="如：固废法规库" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="createForm.description" type="textarea" :rows="3" placeholder="知识库描述" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="handleCreate" :disabled="!createForm.name.trim()">确定</el-button>
      </template>
    </el-dialog>

    <!-- 上传文档对话框 -->
    <el-dialog v-model="uploadVisible" title="上传文档" width="500px">
      <p>知识库：<b>{{ currentKb?.name }}</b></p>
      <el-upload
        drag
        :action="''"
        :auto-upload="false"
        :on-change="handleFileChange"
        :limit="1"
        accept=".pdf,.doc,.docx,.txt"
      >
        <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
        <div class="el-upload__text">拖拽文档到此处，或点击上传</div>
        <template #tip>
          <div class="el-upload__tip">支持 PDF、Word、TXT 格式，单文件不超过 20MB</div>
        </template>
      </el-upload>
      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button type="primary" @click="handleUpload" :disabled="!uploadFile">上传</el-button>
      </template>
    </el-dialog>

    <!-- 文档列表对话框 -->
    <el-dialog v-model="docsVisible" title="知识库文档列表" width="700px">
      <el-table :data="docList" v-loading="docLoading" stripe>
        <el-table-column prop="filename" label="文件名" />
        <el-table-column prop="chunkCount" label="分段数" width="80" />
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : row.status === 0 ? 'warning' : 'danger'" size="small">
              {{ row.status === 1 ? '已完成' : row.status === 0 ? '处理中' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="上传时间" width="180" />
        <el-table-column label="操作" width="80">
          <template #default="{ row }">
            <el-button type="danger" link @click="handleDeleteDoc(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getKnowledgeBaseList, createKnowledgeBase, deleteKnowledgeBase, getDocumentList, uploadDocument, deleteDocument } from '../../api/ai'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

/** 知识库列表加载状态 */
const loading = ref(false)
/** 知识库列表数据 */
const kbList = ref([])
/** 新建知识库对话框可见性 */
const createVisible = ref(false)
/** 新建知识库表单 */
const createForm = ref({ name: '', description: '' })
/** 上传文档对话框可见性 */
const uploadVisible = ref(false)
/** 当前选中的知识库 */
const currentKb = ref(null)
/** 待上传文件 */
const uploadFile = ref(null)
/** 文档列表对话框可见性 */
const docsVisible = ref(false)
/** 文档列表数据 */
const docList = ref([])
/** 文档列表加载状态 */
const docLoading = ref(false)

onMounted(() => { loadKbList() })

/** 加载知识库列表 */
async function loadKbList() {
  loading.value = true
  try {
    const res = await getKnowledgeBaseList()
    kbList.value = res.data || []
  } finally {
    loading.value = false
  }
}

/** 显示新建知识库对话框 */
function showCreateDialog() {
  createForm.value = { name: '', description: '' }
  createVisible.value = true
}

/** 创建知识库 */
async function handleCreate() {
  await createKnowledgeBase(createForm.value)
  ElMessage.success('知识库创建成功')
  createVisible.value = false
  loadKbList()
}

/** 删除知识库 */
async function handleDelete(kbId) {
  await ElMessageBox.confirm('删除知识库将同时清除所有关联文档和向量数据，确定继续？', '警告', { type: 'warning' })
  await deleteKnowledgeBase(kbId)
  ElMessage.success('知识库已删除')
  loadKbList()
}

/** 显示上传文档对话框 */
function showUploadDialog(kb) {
  currentKb.value = kb
  uploadFile.value = null
  uploadVisible.value = true
}

/** 文件变更回调 */
function handleFileChange(file) {
  uploadFile.value = file.raw
}

/** 上传文档 */
async function handleUpload() {
  if (!uploadFile.value) return
  await uploadDocument(currentKb.value.id, uploadFile.value)
  ElMessage.success('文档上传成功，正在处理中...')
  uploadVisible.value = false
}

/** 查看知识库文档列表 */
async function showDocs(kb) {
  currentKb.value = kb
  docLoading.value = true
  docsVisible.value = true
  try {
    const res = await getDocumentList(kb.id)
    docList.value = res.data || []
  } finally {
    docLoading.value = false
  }
}

/** 删除文档 */
async function handleDeleteDoc(docId) {
  await deleteDocument(docId)
  ElMessage.success('文档已删除')
  showDocs(currentKb.value)
}
</script>

<style scoped>
.knowledge-manage { width: 100%; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
</style>
