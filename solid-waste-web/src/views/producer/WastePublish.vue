<template>
  <div class="waste-publish page-container">
    <PageHeader title="发布固废" description="填写固废信息并提交" />
    <el-card style="margin-top:20px">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="120px">
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="固废名称" prop="wasteName">
              <el-input v-model="form.wasteName" placeholder="请输入固废名称" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="固废分类" prop="categoryId">
              <el-select v-model="form.categoryId" placeholder="请选择分类" style="width:100%">
                <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="数量(吨)" prop="quantity">
              <el-input-number v-model="form.quantity" :min="0.1" :precision="2" style="width:100%" placeholder="请输入数量" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="危害等级" prop="hazardLevel">
              <el-select v-model="form.hazardLevel" placeholder="请选择危害等级" style="width:100%">
                <el-option label="普通" :value="1" />
                <el-option label="中危" :value="2" />
                <el-option label="高危" :value="3" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="所在城市" prop="city">
              <el-select v-model="form.city" placeholder="请选择城市" style="width:100%">
                <el-option label="北京市" value="北京市" />
                <el-option label="天津市" value="天津市" />
                <el-option label="石家庄市" value="石家庄市" />
                <el-option label="唐山市" value="唐山市" />
                <el-option label="保定市" value="保定市" />
                <el-option label="邯郸市" value="邯郸市" />
                <el-option label="廊坊市" value="廊坊市" />
                <el-option label="沧州市" value="沧州市" />
                <el-option label="邢台市" value="邢台市" />
                <el-option label="衡水市" value="衡水市" />
                <el-option label="秦皇岛市" value="秦皇岛市" />
                <el-option label="张家口市" value="张家口市" />
                <el-option label="承德市" value="承德市" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="存放地址" prop="storageAddress">
              <el-input v-model="form.storageAddress" placeholder="请输入固废存放地址" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="固废成分" prop="composition">
              <el-input v-model="form.composition" type="textarea" :rows="2" placeholder="请输入固废主要成分" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="备注说明" prop="description">
              <el-input v-model="form.description" type="textarea" :rows="3" placeholder="其他需要说明的信息" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item>
          <el-button type="primary" @click="handlePublish" :loading="submitting">发 布</el-button>
          <el-button @click="handleReset">重 置</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
/**
 * 发布固废页面 —— 产生企业发布新的固废信息
 *
 * 表单字段：固废名称、分类、数量(吨)、危害等级、所在城市、存放地址、成分、备注
 * 提交成功后跳转到我的固废列表页
 */
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { publishWaste } from '../../api/producer'
import { useAuthStore } from '@/stores/useAuthStore'
import { WASTE_ROOT_CATEGORIES } from '@/constants/wasteCategories'
import PageHeader from '@/components/PageHeader.vue'

const router = useRouter()
const authStore = useAuthStore()

/** 表单引用 */
const formRef = ref(null)

/** 提交按钮加载状态 */
const submitting = ref(false)

/** 固废分类列表 —— 与「我的固废」「固废市场」共用同一份常量，避免同一个数组被抄成多份 */
const categories = ref(WASTE_ROOT_CATEGORIES)

const form = reactive({
  wasteName: '',
  categoryId: null,
  quantity: null,
  hazardLevel: 1,
  city: '',
  storageAddress: '',
  composition: '',
  description: ''
})

const rules = {
  wasteName: [{ required: true, message: '请输入固废名称', trigger: 'blur' }],
  categoryId: [{ required: true, message: '请选择固废分类', trigger: 'change' }],
  quantity: [{ required: true, message: '请输入数量', trigger: 'blur' }],
  city: [{ required: true, message: '请选择所在城市', trigger: 'change' }],
  storageAddress: [{ required: true, message: '请输入存放地址', trigger: 'blur' }]
}

async function handlePublish() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    await publishWaste(authStore.userInfo?.enterpriseId, form)
    ElMessage.success('固废信息发布成功')
    router.push('/producer/waste')
  } catch (e) { /* ignore */ }
  finally { submitting.value = false }
}

function handleReset() {
  formRef.value?.resetFields()
}
</script>

<style scoped>
.waste-publish h3 { font-size: 20px; color: #303133; margin-bottom: 4px; }
</style>
