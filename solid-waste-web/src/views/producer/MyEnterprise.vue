<template>
  <div class="my-enterprise page-container">
    <PageHeader title="企业信息" description="管理您的企业基本信息和资质" />
    <el-card style="margin-top:20px" v-loading="loading">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="100px">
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
            <el-form-item label="行业类型" prop="industryType">
              <el-select v-model="form.industryType" placeholder="请选择行业类型" style="width:100%">
                <el-option label="钢铁冶炼" value="钢铁冶炼" />
                <el-option label="化工制造" value="化工制造" />
                <el-option label="建筑施工" value="建筑施工" />
                <el-option label="电子制造" value="电子制造" />
                <el-option label="食品加工" value="食品加工" />
                <el-option label="纺织印染" value="纺织印染" />
                <el-option label="其他" value="其他" />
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
          <el-button type="primary" @click="handleSave" :loading="saving">保存信息</el-button>
          <el-button @click="loadData">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 企业成员与 AI 记忆转交（B 端：一家企业会有多个员工账号） -->
    <EnterpriseMemberPanel />
  </div>
</template>

<script setup>
/**
 * 产生企业信息管理 —— 编辑企业基本信息
 *
 * 功能：加载/编辑企业名称、信用代码、行业类型、所在城市、地址、联系方式、简介
 */
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getEnterpriseInfo, updateEnterprise } from '../../api/producer'
import { useAuthStore } from '@/stores/useAuthStore'
import PageHeader from '@/components/PageHeader.vue'
import EnterpriseMemberPanel from '@/views/components/EnterpriseMemberPanel.vue'

const authStore = useAuthStore()

/** 表单引用 —— 用于表单验证 */
const formRef = ref(null)

/** 页面加载状态 */
const loading = ref(false)

/** 保存按钮加载状态 */
const saving = ref(false)

/**
 * 企业信息表单数据
 *
 * 注意：字段名必须与后端 `ProducerEnterpriseDTO` 完全一致 —— 请求体是按字段名
 * 反序列化的，名字对不上不会报"未知字段"，而是安静地变成 null。
 * 历史上这里用的是 `name`，导致「企业名称」栏既无法回填、保存也必定被后端
 * 判为"企业名称不能为空"（`@NotBlank` 校验的是 `enterpriseName`）。
 *
 * 遗留：`description`（企业简介）在 DTO 与 `t_producer_enterprise` 中<b>都没有对应字段/列</b>，
 * 填了也不会被保存，属于待决策项（见账本 P2）。
 */
const form = reactive({
  enterpriseName: '',
  creditCode: '',
  industryType: '',
  city: '',
  address: '',
  contactPerson: '',
  contactPhone: '',
  description: ''
})

const rules = {
  enterpriseName: [{ required: true, message: '请输入企业名称', trigger: 'blur' }],
  city: [{ required: true, message: '请选择所在城市', trigger: 'change' }],
  contactPhone: [{ required: true, message: '请输入联系电话', trigger: 'blur' }]
}

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await getEnterpriseInfo(authStore.userInfo?.userId)
    if (res.data) {
      Object.assign(form, res.data)
    }
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

async function handleSave() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await updateEnterprise(authStore.userInfo?.userId, form)
    ElMessage.success('企业信息保存成功')
  } catch (e) { /* ignore */ }
  finally { saving.value = false }
}
</script>

<style scoped>
.my-enterprise h3 { font-size: 20px; color: #303133; margin-bottom: 4px; }
</style>
