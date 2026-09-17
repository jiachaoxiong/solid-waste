<template>
  <div class="my-enterprise page-container">
    <PageHeader title="企业信息" description="管理您的企业基本信息和资质" />
    <el-card style="margin-top:20px" v-loading="loading">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="120px">
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="企业名称" prop="name">
              <el-input v-model="form.name" placeholder="请输入企业名称" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="信用代码" prop="creditCode">
              <el-input v-model="form.creditCode" placeholder="统一社会信用代码" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="所在城市" prop="city">
              <el-select v-model="form.city" placeholder="请选择城市" style="width:100%">
                <el-option v-for="c in cities" :key="c" :label="c" :value="c" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="处置方式" prop="disposalMethod">
              <el-select v-model="form.disposalMethod" multiple placeholder="可多选处置方式" style="width:100%">
                <el-option label="填埋" value="填埋" />
                <el-option label="焚烧" value="焚烧" />
                <el-option label="回收利用" value="回收利用" />
                <el-option label="堆肥" value="堆肥" />
                <el-option label="固化稳定化" value="固化稳定化" />
                <el-option label="资源化处理" value="资源化处理" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="可处置固废类型" prop="wasteTypes">
              <el-select v-model="form.wasteTypes" multiple placeholder="可多选" style="width:100%">
                <el-option label="工业固废" value="工业固废" />
                <el-option label="建筑垃圾" value="建筑垃圾" />
                <el-option label="生活垃圾" value="生活垃圾" />
                <el-option label="危险废物" value="危险废物" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="年处置能力(吨)" prop="annualCapacity">
              <el-input-number v-model="form.annualCapacity" :min="0" :step="1000" style="width:100%" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="详细地址" prop="address">
              <el-input v-model="form.address" placeholder="请输入详细地址" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="联系人" prop="contactPerson">
              <el-input v-model="form.contactPerson" placeholder="请输入联系人" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="联系电话" prop="contactPhone">
              <el-input v-model="form.contactPhone" placeholder="请输入联系电话" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="企业简介" prop="description">
              <el-input v-model="form.description" type="textarea" :rows="3" placeholder="请输入企业简介" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item>
          <el-button type="success" @click="handleSave" :loading="saving">保存信息</el-button>
          <el-button @click="loadData">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
/**
 * 处置企业信息管理 —— 编辑企业基本信息和处置能力
 *
 * 功能：编辑企业名称、信用代码、所在城市、处置方式(多选)、
 * 固废类型(多选)、年处置能力、地址、联系方式、简介
 */
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getEnterpriseInfo, updateEnterprise } from '../../api/disposer'
import { useAuthStore } from '@/stores/useAuthStore'
import PageHeader from '@/components/PageHeader.vue'

const authStore = useAuthStore()

/** 表单引用 */
const formRef = ref(null)

/** 页面加载状态 */
const loading = ref(false)

/** 保存按钮加载状态 */
const saving = ref(false)

/** 京津冀城市列表 */
const cities = ['北京市','天津市','石家庄市','唐山市','保定市','邯郸市','廊坊市','沧州市','邢台市','衡水市','秦皇岛市','张家口市','承德市']

/** 企业信息表单数据 */
const form = reactive({
  name: '', creditCode: '', city: '', disposalMethod: [], wasteTypes: [],
  annualCapacity: null, address: '', contactPerson: '', contactPhone: '', description: ''
})

const rules = {
  name: [{ required: true, message: '请输入企业名称', trigger: 'blur' }],
  city: [{ required: true, message: '请选择城市', trigger: 'change' }],
  contactPhone: [{ required: true, message: '请输入联系电话', trigger: 'blur' }]
}

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await getEnterpriseInfo(authStore.userInfo?.userId)
    if (res.data) {
      Object.assign(form, {
        ...res.data,
        disposalMethod: res.data.disposalMethod ? res.data.disposalMethod.split(',') : [],
        wasteTypes: res.data.wasteTypes ? res.data.wasteTypes.split(',') : []
      })
    }
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

async function handleSave() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const data = {
      ...form,
      disposalMethod: form.disposalMethod.join(','),
      wasteTypes: form.wasteTypes.join(',')
    }
    await updateEnterprise(authStore.userInfo?.userId, data)
    ElMessage.success('企业信息保存成功')
  } catch (e) { /* ignore */ }
  finally { saving.value = false }
}
</script>

<style scoped>
.my-enterprise h3 { font-size: 20px; color: #303133; margin-bottom: 4px; }
</style>
