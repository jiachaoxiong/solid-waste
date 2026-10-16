<template>
  <div class="ai-usage page-container">
    <PageHeader title="AI 用量" description="按企业统计的 AI token 用量 —— 配额生效后唯一的观测窗口">
      <template #extra>
        <!--
          月份选择：默认当前月。value-format 用 YYYY-MM（与后端契约一致），
          月份控件本身不允许手输，因此不会产生 2026-1 / 2026-13 这类非法值
        -->
        <el-date-picker
          v-model="month"
          type="month"
          value-format="YYYY-MM"
          placeholder="选择月份"
          :clearable="false"
          style="width: 150px; margin-right: 8px"
        />
        <el-button type="primary" :loading="loading" @click="load">查询</el-button>
      </template>
    </PageHeader>

    <!--
      口径说明必须摆在页面上，而不是只写在代码注释里：
      管理员看到"合计"时最容易误以为这是某个账号的用量，或以为这里能改额度。
    -->
    <el-alert
      class="quota-note"
      type="info"
      :closable="false"
      show-icon
      title="配额按企业统计，不按账号：同一家企业下的多个员工共用一个额度"
      description="限额来自后端配置 ai.quota.monthly-tokens 并需重启生效；匿名访客与管理员不计量。请求次数包含未返回 token 用量的异常调用（那种情况 token 记 0 但次数仍 +1）。"
    />

    <SkeletonTable v-if="loading && !report" :rows="4" />

    <template v-else>
      <el-row :gutter="16" class="summary-row">
        <el-col :span="6">
          <el-card shadow="never" class="stat-card">
            <div class="stat-label">有用量的企业</div>
            <div class="stat-value">{{ report?.enterprises ?? 0 }}</div>
          </el-card>
        </el-col>
        <el-col :span="6">
          <el-card shadow="never" class="stat-card">
            <div class="stat-label">输入 token</div>
            <div class="stat-value">{{ formatNum(report?.promptTokens) }}</div>
          </el-card>
        </el-col>
        <el-col :span="6">
          <el-card shadow="never" class="stat-card">
            <div class="stat-label">输出 token</div>
            <div class="stat-value">{{ formatNum(report?.completionTokens) }}</div>
          </el-card>
        </el-col>
        <el-col :span="6">
          <el-card shadow="never" class="stat-card">
            <div class="stat-label">请求次数</div>
            <div class="stat-value">{{ formatNum(report?.requests) }}</div>
          </el-card>
        </el-col>
      </el-row>

      <el-card>
        <div class="month-line">
          统计月份：<b>{{ report?.month || month }}</b>
          <span class="sep">·</span>
          合计 token：<b>{{ formatNum(report?.totalTokens) }}</b>
        </div>

        <el-table :data="items" stripe>
          <el-table-column label="企业类型" width="120">
            <template #default="{ row }">
              <!-- 类型必须显示：两张企业表的 id 空间独立，只报 ID 会让人把两家企业看成一家 -->
              <el-tag :type="row.enterpriseType === 'PRODUCER' ? 'primary' : 'success'" size="small">
                {{ row.enterpriseType === 'PRODUCER' ? '产生企业' : '处置企业' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="enterpriseName" label="企业名称" min-width="200" show-overflow-tooltip />
          <el-table-column label="输入 token" width="130" align="right">
            <template #default="{ row }">{{ formatNum(row.promptTokens) }}</template>
          </el-table-column>
          <el-table-column label="输出 token" width="130" align="right">
            <template #default="{ row }">{{ formatNum(row.completionTokens) }}</template>
          </el-table-column>
          <el-table-column label="合计 token" width="130" align="right">
            <template #default="{ row }"><b>{{ formatNum(row.totalTokens) }}</b></template>
          </el-table-column>
          <el-table-column label="请求次数" width="110" align="right">
            <template #default="{ row }">{{ formatNum(row.requests) }}</template>
          </el-table-column>
        </el-table>

        <EmptyState v-if="items.length === 0" description="该月没有 AI 用量记录" />
      </el-card>
    </template>
  </div>
</template>

<script setup>
/**
 * AI 用量（管理端只读页）
 *
 * 为什么需要这一页：配额一旦生效就是个"看不见的开关" —— 企业被拦下来时，
 * 管理员既不知道是哪家用掉的，也无法判断限额该调高还是调低。
 *
 * 页面只做两件事：按月份拉一份报表、把明细与汇总显示出来。
 * 它不提供"改额度"功能（额度只能改后端配置并重启），也不写任何计量数据。
 */
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getAiUsage } from '../../api/ai'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

/** 报表加载状态 */
const loading = ref(false)
/** 服务端返回的报表；请求失败时为 null */
const report = ref(null)
/** 当前查询的月份（'yyyy-MM'） */
const month = ref(currentMonth())

/** 明细列表（无数据时为空数组，模板不必反复判空） */
const items = computed(() => report.value?.items || [])

/**
 * 当前月份（'yyyy-MM'）
 * 仅用于"默认查哪个月"。真正的月份口径以服务端返回的 data.month 为准 ——
 * 后端用 Asia/Shanghai，浏览器时区不同的管理员在这里拼出来的月份可能与后端相差一个月，
 * 因此拿到响应后会把服务端的月份回填到选择器上（见 load）。
 */
function currentMonth() {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
}

/** 千分位显示；null/undefined 一律显示 0，避免页面上出现 undefined */
function formatNum(value) {
  if (value === null || value === undefined) return '0'
  return Number(value).toLocaleString('zh-CN')
}

/**
 * 加载报表
 * <p>
 * 失败时清空报表并给出中文提示：拿旧数据假装成新月的数据，比直接报错更容易误导
 * （本工程不再把英文技术信息（如 Request failed with status code 500）丢给用户看）
 */
async function load() {
  loading.value = true
  try {
    const res = await getAiUsage(month.value)
    report.value = res?.data || null
    // 以服务端生效的月份为准回填选择器：时区差异下本地算出的月份可能差一个月
    if (report.value?.month) month.value = report.value.month
  } catch (e) {
    report.value = null
    const raw = e?.response?.data?.message || e?.message
    const isUserFacing = typeof raw === 'string' && /[\u4e00-\u9fa5]/.test(raw)
    ElMessage.error(isUserFacing ? raw : 'AI 用量加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.quota-note { margin-bottom: 16px; }
.summary-row { margin-bottom: 16px; }
.stat-card { text-align: center; }
.stat-label { font-size: 13px; color: var(--text-secondary); margin-bottom: 6px; }
.stat-value { font-size: 22px; font-weight: 600; color: var(--text-primary); }
.month-line { margin-bottom: 12px; font-size: 14px; color: var(--text-regular); }
.month-line .sep { margin: 0 8px; color: var(--text-placeholder); }
</style>
