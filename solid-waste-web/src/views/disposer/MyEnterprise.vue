<template>
  <div class="my-enterprise page-container">
    <PageHeader title="企业信息" description="管理您的企业基本信息和资质" />
    <el-card style="margin-top:20px" v-loading="loading">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="120px">
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="企业名称" prop="enterpriseName">
              <el-input v-model="form.enterpriseName" placeholder="请输入企业名称" />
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
            <el-form-item label="可处置固废类型" prop="disposalTypes">
              <el-select v-model="form.disposalTypes" multiple placeholder="可多选" style="width:100%">
                <el-option label="工业固废" value="工业固废" />
                <el-option label="建筑垃圾" value="建筑垃圾" />
                <el-option label="生活垃圾" value="生活垃圾" />
                <el-option label="危险废物" value="危险废物" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="年处置能力(吨)" prop="disposalCapacity">
              <el-input-number v-model="form.disposalCapacity" :min="0" :step="1000" style="width:100%" />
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

/**
 * 企业信息表单数据
 *
 * 注意：字段名必须与后端 `DisposerEnterpriseDTO` 完全一致 —— 请求体按字段名反序列化，
 * 对不上的字段不会报错，只会安静地变成 null（或被丢弃）。历史上这里用的是
 * `name` / `wasteTypes` / `annualCapacity`，与后端的 `enterpriseName` / `disposalTypes` /
 * `disposalCapacity` 完全不同，导致：企业名称既无法回填、保存也必定被后端判为
 * "企业名称不能为空"；而处置能力那两个字段即使保存成功也会被写空。
 *
 * 遗留（待决策，见账本 P2）：`disposalMethod`（处置方式）与 `description`（企业简介）
 * 在后端没有对应字段/列，选填后不会落库；本表只有一列 `disposal_types`
 * （注释为"可处置固废类型"），因此暂以 `disposalTypes` 承载"可处置固废类型"。
 */
const form = reactive({
  enterpriseName: '',
  creditCode: '',
  city: '',
  disposalMethod: [],
  disposalTypes: [],
  disposalCapacity: null,
  address: '',
  contactPerson: '',
  contactPhone: '',
  description: ''
})

const rules = {
  enterpriseName: [{ required: true, message: '请输入企业名称', trigger: 'blur' }],
  city: [{ required: true, message: '请选择城市', trigger: 'change' }],
  contactPhone: [{ required: true, message: '请输入联系电话', trigger: 'blur' }]
}

/**
 * 把后端返回的 disposalTypes 解析成数组
 * <p>
 * 该列在数据库中的注释是"可处置固废类型(JSON数组)"，**实际存量数据也是 JSON 数组**
 * （如 `["工业固废","粉煤灰","煤矸石"]`）；但 `DisposerEnterpriseDTO` 的注释写的是
 * "逗号分隔字符串"，两处约定不一致。为兼容两种历史写法，这里先按 JSON 解析，
 * 失败再退回逗号切分 —— 直接用 `split(',')` 会把 JSON 的方括号和引号带进选项值里。
 *
 * @param {string|null|undefined} raw 后端原样返回的字符串
 * @returns {string[]} 选项值数组；空值或无法解析时返回空数组
 */
function parseDisposalTypes(raw) {
  if (!raw) return []
  const text = String(raw).trim()
  if (text.startsWith('[')) {
    try {
      const parsed = JSON.parse(text)
      if (Array.isArray(parsed)) return parsed.map((v) => String(v))
    } catch (e) {
      // JSON 解析失败说明是脏数据，退回逗号切分，避免整页因一条脏数据报错
    }
  }
  return text.split(',').map((s) => s.trim()).filter(Boolean)
}

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await getEnterpriseInfo(authStore.userInfo?.userId)
    if (res.data) {
      Object.assign(form, {
        ...res.data,
        // 两个多选框都以 disposal_types 为数据源：本表没有单独的"处置方式"列
        disposalTypes: parseDisposalTypes(res.data.disposalTypes),
        disposalMethod: []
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
      // 与数据库既有格式保持一致：写成 JSON 数组（列注释即此约定），而不是逗号分隔
      disposalTypes: JSON.stringify(form.disposalTypes)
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
