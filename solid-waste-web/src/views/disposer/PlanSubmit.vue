<template>
  <div class="plan-submit page-container">
    <PageHeader title="提交处置方案" description="为固废制定处置方案" />

    <!-- 固废信息概览 -->
    <el-card v-if="wasteInfo" style="margin-bottom:20px">
      <template #header><span>固废信息</span></template>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="固废名称">{{ wasteInfo.wasteName }}</el-descriptions-item>
        <el-descriptions-item label="分类">{{ wasteInfo.categoryName }}</el-descriptions-item>
        <el-descriptions-item label="数量(吨)">{{ wasteInfo.quantity }}</el-descriptions-item>
        <el-descriptions-item label="危害等级">{{ hazardText(wasteInfo.hazardLevel) }}</el-descriptions-item>
        <el-descriptions-item label="产生企业">{{ wasteInfo.enterpriseName }}</el-descriptions-item>
        <el-descriptions-item label="所在城市">{{ wasteInfo.enterpriseCity }}</el-descriptions-item>
        <el-descriptions-item label="存放地址" :span="2">{{ wasteInfo.storageAddress || '--' }}</el-descriptions-item>
      </el-descriptions>
    </el-card>

    <!-- 处置方案表单 -->
    <el-card>
      <template #header><span>处置方案</span></template>
      <el-form :model="form" :rules="rules" ref="formRef" label-width="120px">
        <el-form-item label="处置方式" prop="disposalMethod">
          <el-select v-model="form.disposalMethod" placeholder="请选择处置方式" style="width:100%">
            <el-option label="填埋" value="填埋" />
            <el-option label="焚烧" value="焚烧" />
            <el-option label="回收利用" value="回收利用" />
            <el-option label="堆肥" value="堆肥" />
            <el-option label="固化稳定化" value="固化稳定化" />
            <el-option label="资源化处理" value="资源化处理" />
          </el-select>
        </el-form-item>
        <el-form-item label="可处置量(吨)" prop="agreedQuantity">
          <el-input-number v-model="form.agreedQuantity" :min="0.1" :max="maxCapacity" :precision="2" style="width:100%" />
          <span v-if="wasteInfo" class="hint">不超过固废总量 {{ maxCapacity }} 吨</span>
        </el-form-item>
        <el-form-item label="报价(元/吨)" prop="quotedPrice">
          <el-input-number v-model="form.quotedPrice" :min="0" :precision="2" style="width:100%" placeholder="请输入处置单价" />
        </el-form-item>
        <el-form-item label="方案内容" prop="planContent">
          <el-input v-model="form.planContent" type="textarea" :rows="5" placeholder="请输入详细的处置方案内容，包括处置工艺、技术路线、预计周期等" />
        </el-form-item>
        <el-form-item label="预计周期(天)" prop="estimatedDays">
          <el-input-number v-model="form.estimatedDays" :min="1" style="width:200px" />
        </el-form-item>
        <!--
          「申报运输里程」由处置企业自己填，不是系统算的。
          之所以要人报：本系统没有可靠的经纬度来源（前端没有录入坐标的输入框），
          按城市兜底时同城两端会落成同一个城市中心点，系统算出来恒为 0 公里。
          你本来就清楚这条路，填一个数比系统瞎猜可信。
        -->
        <el-form-item label="运输里程(公里)" prop="declaredDistance">
          <el-input-number v-model="form.declaredDistance" :min="0.1" :precision="1" style="width:200px" />
          <span class="hint">你申报的运输距离，将显示在「运输路线」页（系统估算不可用时以它为准）</span>
        </el-form-item>
        <el-form-item label="备注" prop="planRemark">
          <el-input v-model="form.planRemark" type="textarea" :rows="2" placeholder="其他需要说明的信息" />
        </el-form-item>
        <el-form-item>
          <el-button type="success" size="large" @click="handleSubmit" :loading="submitting">提交方案</el-button>
          <el-button size="large" @click="$router.back()">返回</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
/**
 * 提交处置方案页面 —— 处置企业为指定固废制定处置方案
 *
 * 流程：
 * 1. 展示固废信息概览（目标固废的基本信息）
 * 2. 填写处置方案：处置方式、可处置量、报价、方案内容、预计周期
 * 3. 提交后跳转到处置方案列表页
 */
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { submitPlan } from '../../api/disposer'
import { getWasteDetail } from '../../api/public'
import { useAuthStore } from '@/stores/useAuthStore'
import PageHeader from '@/components/PageHeader.vue'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

/** 表单引用 */
const formRef = ref(null)

/** 提交按钮加载状态 */
const submitting = ref(false)

/** 目标固废信息（只读展示） */
const wasteInfo = ref(null)

/**
 * 处置方案表单数据
 *
 * <b>字段名必须与后端 `DisposalPlanDTO` 完全一致</b> —— 请求体按字段名反序列化，
 * 对不上的字段不会报错，只会安静地变成 null。这里曾经用的是 `capacity` / `price`，
 * 后端收到的是 `agreedQuantity = null` / `quotedPrice = null`，
 * 于是**明明填了数字却一直提示「处置量不能为空」**。
 *
 * 遗留（待决策）：无。`estimatedDays`（预计周期）与 `planRemark`（备注）原先都因为
 * 后端没有对应字段/列而填了不落库，V3 迁移后已各自有列（`estimated_days` / `plan_remark`）。
 * 注意备注用的是**独立的 plan_remark 列**而不是订单已有的 remark ——
 * 后者是「评价备注」，完成订单时会被评价内容整列覆盖。
 *
 * `declaredDistance`（运输里程）是 V4 迁移补的列，**由处置企业申报**：
 * 系统那条"按坐标算直线距离"的路在同城场景下必然得出 0（两端都退化成城市中心点），
 * 所以里程改为以申报值为准，系统估算只作为交叉参考。
 */
const form = reactive({
  wasteId: null,          // 固废 ID
  disposalMethod: '',     // 处置方式
  agreedQuantity: null,   // 约定处置量(吨) —— 对应后端 agreedQuantity
  quotedPrice: null,      // 报价(元/吨)     —— 对应后端 quotedPrice
  planContent: '',        // 方案详细内容
  estimatedDays: null,    // 预计周期(天)
  declaredDistance: null, // 申报运输里程(公里) —— 对应后端 declaredDistance
  planRemark: ''          // 方案备注 —— 对应后端 planRemark（独立的 plan_remark 列）
})

/**
 * 最大可处置量 —— 不超过固废总量
 *
 * <b>固废信息加载完成前必须返回 undefined，绝不能兜底成 0</b>：
 * 本页的 el-input-number 是 {@code :min="0.1"}，而初始 max 会算成 0，
 * Element Plus 在 min > max 时会直接抛
 * {@code ElementPlusError: [InputNumber] min should not be greater than max}。
 * 该错误发生在**渲染期**，会把整棵组件树一起打挂 —— 表现就是整个页面白屏
 * （连侧边栏都不渲染），这正是本页此前打不开的原因。
 *
 * 返回 undefined 时 el-input-number 会退回它自己的默认上限（Infinity），
 * 等 onMounted 拿到 quantity 后自动收紧为真实的上限。
 */
const maxCapacity = computed(() => wasteInfo.value?.quantity ?? undefined)

const rules = {
  disposalMethod: [{ required: true, message: '请选择处置方式', trigger: 'change' }],
  agreedQuantity: [{ required: true, message: '请输入可处置量', trigger: 'blur' }],
  quotedPrice: [{ required: true, message: '请输入报价', trigger: 'blur' }],
  planContent: [{ required: true, message: '请输入方案内容', trigger: 'blur' }],
  estimatedDays: [{ required: true, message: '请输入预计周期', trigger: 'blur' }],
  // 前端必填、后端不强制（与 estimatedDays 一致）：报文里缺它不影响提交，
  // 但界面要求填，才能保证「运输路线」页总有里程可显示
  declaredDistance: [{ required: true, message: '请输入运输里程', trigger: 'blur' }]
}

onMounted(async () => {
  try {
    const res = await getWasteDetail(route.params.wasteId)
    wasteInfo.value = res.data
    form.wasteId = res.data.id
    form.agreedQuantity = res.data.quantity
  } catch (e) { /* ignore */ }
})

async function handleSubmit() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    await submitPlan(authStore.userInfo?.userId, form)
    ElMessage.success('处置方案提交成功，等待产生企业确认')
    router.push('/disposer/plans')
  } catch (e) { /* ignore */ }
  finally { submitting.value = false }
}

/** 危害等级文本映射 */
function hazardText(level) {
  const map = { 1: '普通', 2: '中危', 3: '高危' }
  return map[level] || '普通'
}
</script>

<style scoped>
.plan-submit h3 { font-size: 20px; color: #303133; }
.hint { color: #909399; font-size: 12px; margin-left: 8px; }
</style>
