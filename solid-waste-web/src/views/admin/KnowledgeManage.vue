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
        ref="fileUploadRef"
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
          <!-- 文案必须与后端保持一致：上限取自 application.yml 的
               spring.servlet.multipart.max-file-size（20MB），
               类型取自 KnowledgeServiceImpl.ALLOWED_EXTENSIONS。三处改一处就要同步改。 -->
          <div class="el-upload__tip">支持 PDF、Word、TXT 格式，单文件不超过 20MB</div>
        </template>
      </el-upload>
      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button type="primary" @click="handleUpload" :disabled="!uploadFile" :loading="uploading">上传</el-button>
      </template>
    </el-dialog>

    <!-- 文档列表对话框 -->
    <el-dialog v-model="docsVisible" title="知识库文档列表" width="700px">
      <el-table :data="docList" v-loading="docLoading" stripe>
        <el-table-column prop="filename" label="文件名" />
        <el-table-column prop="chunkCount" label="分段数" width="80" />
        <el-table-column prop="status" label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusMeta(row.status).type" size="small">
              {{ statusMeta(row.status).text }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="上传时间" width="180" />
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button type="primary" link @click="showDocContent(row)">查看内容</el-button>
            <el-button type="danger" link @click="handleDeleteDoc(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <!--
        重建向量：修复"文档显示已完成、检索却查不到"的不一致
        （向量库重启丢数据 / 索引未生效）。因为解析后的全文已存在库中，
        重建不需要重新上传文件，但会对每篇文档重新调用付费 Embedding 接口。
      -->
      <div class="rebuild-hint">
        「向量未生效」表示文档文本已入库、但向量检索不到，可点下方按钮重建（无需重新上传文件）。
        重建会重新调用向量化接口，文档较多时耗时较长。
      </div>
      <template #footer>
        <el-button
          type="warning"
          :loading="rebuilding"
          :disabled="docList.length === 0"
          @click="handleRebuild"
        >重建向量</el-button>
        <el-button @click="docsVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!--
      文档内容对话框 —— 上传后到底解析出了什么内容
      「分段数」「向量未生效」这些状态都只是间接指标，真正决定 AI 能检索到什么的是这段正文。
      数据直接取自文档列表接口返回的 content 字段（后端 listDocuments 本就带全文），
      因此打开本对话框不会再发额外请求。
    -->
    <el-dialog v-model="contentVisible" title="文档内容（解析后的正文）" width="760px">
      <div class="content-meta">
        <span>文件名：<b>{{ currentDoc?.filename }}</b></span>
        <span>分段数：{{ currentDoc?.chunkCount ?? '—' }}</span>
        <span>正文长度：{{ contentLength }} 字</span>
      </div>
      <!--
        ★ 必须用 {{ }} 纯文本渲染，不能用 v-html：这段内容完全来自用户上传的文件，
        上传一个含 <img src=x onerror=...> 的 txt 就能让脚本在管理员浏览器里执行
        （存储型 XSS，与 AiChatWidget 曾经的问题同一类）。
      -->
      <pre v-if="currentDoc?.content" class="doc-content">{{ currentDoc.content }}</pre>
      <div v-else class="content-empty">{{ emptyContentHint }}</div>
      <template #footer>
        <el-button @click="contentVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getKnowledgeBaseList, createKnowledgeBase, deleteKnowledgeBase, getDocumentList, uploadDocument, deleteDocument, rebuildVectors } from '../../api/ai'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

/**
 * 单文件大小上限（MB）
 * ★ 必须与后端 application.yml 的 spring.servlet.multipart.max-file-size 保持一致。
 * 这里只是提前拦截、给出即时反馈；真正的边界在后端（前端校验可被绕过）。
 */
const MAX_UPLOAD_MB = 20

/**
 * 允许上传的扩展名
 * ★ 必须与后端 KnowledgeServiceImpl.ALLOWED_EXTENSIONS 保持一致
 */
const ALLOWED_EXTENSIONS = ['pdf', 'doc', 'docx', 'txt']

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
/** el-upload 组件引用：校验不通过时需要清空它内部的文件列表 */
const fileUploadRef = ref(null)
/** 上传中状态：上传是同步处理，可能耗时数十秒，必须有 loading 反馈 */
const uploading = ref(false)
/** 向量重建中状态 */
const rebuilding = ref(false)
/** 文档内容对话框可见性 */
const contentVisible = ref(false)
/** 当前查看内容的文档（直接引用列表里那一行，避免再发一次请求） */
const currentDoc = ref(null)

/**
 * 正文长度
 * <p>
 * 这个数字是判断"解析是否正常"的第一线索：分段数为 1 且正文极短，
 * 通常说明 Tika 没抽出多少文字（扫描版 PDF、加密文档等），而不是检索问题。
 */
const contentLength = computed(() => currentDoc.value?.content?.length ?? 0)

/**
 * 没有留存正文时的提示 —— 按状态区分原因，直接告诉用户下一步该做什么
 * <p>
 * 尤其要讲清"没有正文就无法重建向量"这件事：否则用户在列表里点「重建向量」
 * 却发现这篇文档没被修好，会以为是重建功能坏了（实现里这种情况是<b>跳过</b>，不是失败）。
 */
const emptyContentHint = computed(() => {
  switch (currentDoc.value?.status) {
    case 2:
      return '该文档解析失败，没有留存任何正文。请删除后重新上传。'
    case 0:
      return '该文档仍在处理中，暂无正文。请稍后刷新列表查看。'
    default:
      return '该文档没有留存正文（可能是早期记录）。没有正文就无法重建向量，只能重新上传。'
  }
})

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

/**
 * 文件变更回调 —— 在提交之前做一次本地校验
 * <p>
 * 为什么需要：后端在超过 multipart 上限时返回 413、类型不符时返回业务错误，
 * 但那都要等文件上传完才知道；大文件白传一遍既慢又浪费带宽。
 * 注意本地校验只是体验优化，不能替代后端校验（可被绕过）。
 */
function handleFileChange(file) {
  const raw = file?.raw
  if (!raw) {
    uploadFile.value = null
    return
  }
  const name = raw.name || ''
  const ext = name.includes('.') ? name.split('.').pop().toLowerCase() : ''
  if (!ALLOWED_EXTENSIONS.includes(ext)) {
    ElMessage.error('仅支持 PDF、Word(doc/docx)、TXT 格式的文件')
    rejectFile()
    return
  }
  if (raw.size > MAX_UPLOAD_MB * 1024 * 1024) {
    ElMessage.error(`文件超过 ${MAX_UPLOAD_MB}MB 上限，请压缩后重试`)
    rejectFile()
    return
  }
  uploadFile.value = raw
}

/** 校验不通过时清空选择，避免"看起来选了文件但上传按钮无效"或误传上一个文件 */
function rejectFile() {
  uploadFile.value = null
  fileUploadRef.value?.clearFiles()
}

/** 文档状态 → 标签样式与文案（状态码与后端 KnowledgeServiceImpl 的常量一一对应） */
function statusMeta(status) {
  switch (status) {
    case 1: return { type: 'success', text: '已完成' }
    case 0: return { type: 'warning', text: '处理中' }
    case 3: return { type: 'danger', text: '向量未生效' }
    case 2: return { type: 'danger', text: '解析失败' }
    default: return { type: 'info', text: '未知' }
  }
}

/**
 * 上传文档
 * <p>
 * 后端是<b>同步</b>处理：接口返回时文档已经解析、向量化并回读验证完毕，
 * 因此这里可以立即告知分段数，而不是含糊地说"正在处理中"
 * （旧文案与实际行为不符：返回时其实早就处理完了）。
 */
async function handleUpload() {
  if (!uploadFile.value) return
  uploading.value = true
  try {
    const res = await uploadDocument(currentKb.value.id, uploadFile.value)
    const chunks = res.data?.chunkCount
    ElMessage.success(chunks != null ? `文档处理完成，已生成 ${chunks} 个向量片段` : '文档处理完成')
    uploadVisible.value = false
    rejectFile()
  } finally {
    uploading.value = false
  }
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

/**
 * 查看文档解析后的正文
 * <p>
 * 不做任何截断：用户需要确认的就是"我上传的文件到底被解析成了什么"，
 * 截断反而会掩盖问题（例如末尾全是乱码）。内容较长时靠对话框内的滚动查看。
 */
function showDocContent(row) {
  currentDoc.value = row
  contentVisible.value = true
}

/**
 * 重建当前知识库的全部向量
 * <p>
 * 用于修复"文档显示已完成、检索却查不到"（向量库重启丢数据、索引未生效）。
 * 不需要重新上传文件 —— 解析后的全文已存在文档记录的 content 字段中。
 */
async function handleRebuild() {
  await ElMessageBox.confirm(
    '重建会重新调用向量化接口（产生费用），期间请勿关闭页面。确定继续？',
    '重建向量',
    { type: 'warning' }
  )
  rebuilding.value = true
  try {
    const res = await rebuildVectors(currentKb.value.id)
    // 后端返回的是"成功重建并通过回读验证"的文档篇数
    ElMessage.success(res.message || `向量重建完成，成功 ${res.data ?? 0} 篇文档`)
    // 刷新列表，让"向量未生效"的文档状态变化可见（失败的那几篇仍是 3）
    await showDocs(currentKb.value)
  } finally {
    rebuilding.value = false
  }
}
</script>

<style scoped>
.knowledge-manage { width: 100%; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
/* 重建向量的说明文字：放在文档列表下方，解释"向量未生效"该怎么办 */
.rebuild-hint {
  margin-top: 12px;
  padding: 8px 12px;
  background: #fdf6ec;
  border: 1px solid #f5dab1;
  border-radius: 4px;
  color: #b88230;
  font-size: 12px;
  line-height: 1.6;
}
/* 文档内容对话框顶部的元信息行 */
.content-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 18px;
  margin-bottom: 8px;
  color: #606266;
  font-size: 12px;
}
/* 解析后的正文：pre + pre-wrap 保留原始换行，字体沿用页面字体（中文用等宽字体会很难看） */
.doc-content {
  max-height: 420px;
  overflow: auto;
  margin: 0;
  padding: 12px;
  background: #f8f9fa;
  border: 1px solid #ebeef5;
  border-radius: 4px;
  font-family: inherit;
  font-size: 13px;
  line-height: 1.8;
  white-space: pre-wrap;
  word-break: break-word;
}
.content-empty {
  padding: 24px 12px;
  text-align: center;
  color: #909399;
  font-size: 13px;
  background: #f8f9fa;
  border: 1px dashed #dcdfe6;
  border-radius: 4px;
}
</style>
