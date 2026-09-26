<template>
  <div class="transport-route page-container">
    <PageHeader title="运输路线" description="查看和管理固废运输路线" />

    <div v-loading="loading">
      <!--
        路线算不出来时**必须把原因显示出来**。原先失败分支会构造一个全是 '--' 的假对象，
        页面看上去"正常加载了、只是没数据"，用户完全不知道发生了什么
        （2026-09-26 实测：后端其实返回了 500，前端把它吞成了满屏 '--'）。
      -->
      <el-alert
        v-if="routeError"
        type="warning"
        show-icon
        :closable="false"
        title="无法计算运输路线"
        :description="routeError"
        style="margin-bottom:16px"
      />

      <!--
        ⚠️ 距离为 0 不是"算错了"：当起终点都没有精确坐标时，后端会按**城市中心点**兜底，
        而同城两端解析到的是同一个点 —— 于是距离恒为 0。
        （2026-09-26 实测：订单 38 是北京→北京，两端都退化成 116.4074/39.9042。）
        这里必须解释清楚，否则用户只会看到一个莫名其妙的「0 公里」。
        正因为这条路径在数学上必然失败，里程改为以**处置企业申报值**为准（见下方卡片）。
      -->
      <el-alert
        v-if="routeData && !routeData.distanceKm"
        type="info"
        show-icon
        :closable="false"
        title="系统估算距离为 0 —— 请以处置企业申报的里程为准"
        :description="declaredDistance
          ? `起终点解析到了同一个坐标（系统在缺少精确经纬度时按「所在城市」中心点估算，同城两端因此重合），因此系统估算为 0；本次运输以申报的 ${declaredDistance} 公里为准。`
          : '起终点解析到了同一个坐标（系统在缺少精确经纬度时按「所在城市」中心点估算，同城两端因此重合），且该订单未申报运输里程。'"
        style="margin-bottom:16px"
      />

      <!--
        ⚠️ 字段名取自后端 RouteResultVO（`GET /api/disposer/route/order/{orderId}`），它只有
        distanceKm / estimatedHours / estimatedCost / routeDetail / fromCache 五个字段。
        原先这里读的是 `distance` 与 `duration` —— 两个键后端都不返回，于是「总距离」
        「预计耗时」恒为空白、只剩单位（公里/小时）挂在页面上。
        下面「起终点信息」与「路线节点」读的 startAddress/startLng/nodes 等字段后端**从未提供**
        （计算时它们确实存在于请求参数里，但没有回填进返回的 VO），属待决策的功能缺口，
        见账本第 29 条 —— 要么后端补齐这些字段，要么把这两块从界面上撤掉。

        ★ 里程有两套数据，**必须分开标注、不可互相冒充**：
          · declaredDistance：处置企业在提交方案时**申报**的值（来源：订单详情接口）
          · routeData.distanceKm：系统按起终点坐标算的**直线距离**，同城会算成 0
        所以申报值排在最前面并注明来源；系统那三张卡在估算不可用时显示 `--` 而不是 0，
        免得出现「申报 25 公里」旁边挂着「预估成本 0 元」这种自相矛盾的画面。
      -->
      <!-- 路线概览 -->
      <el-card style="margin-bottom:20px">
        <template #header><span>运输路线概览</span></template>
        <el-row :gutter="20">
          <el-col :span="6">
            <div class="metric-card metric-card--declared">
              <div class="metric-label">运输里程</div>
              <div class="metric-value">{{ declaredDistance ?? '--' }} <small>公里</small></div>
              <div class="metric-source">处置企业申报</div>
            </div>
          </el-col>
          <el-col :span="6">
            <div class="metric-card">
              <div class="metric-label">系统估算距离</div>
              <div class="metric-value">{{ hasSystemEstimate ? routeData?.distanceKm : '--' }} <small>公里</small></div>
              <div class="metric-source">按坐标算的直线距离</div>
            </div>
          </el-col>
          <el-col :span="6">
            <div class="metric-card">
              <div class="metric-label">预计耗时</div>
              <div class="metric-value">{{ hasSystemEstimate ? routeData?.estimatedHours : '--' }} <small>小时</small></div>
              <div class="metric-source">按 60km/h 估算</div>
            </div>
          </el-col>
          <el-col :span="6">
            <div class="metric-card">
              <div class="metric-label">预估成本</div>
              <div class="metric-value">{{ hasSystemEstimate ? routeData?.estimatedCost : '--' }} <small>元</small></div>
              <div class="metric-source">按 8 元/公里估算</div>
            </div>
          </el-col>
        </el-row>
      </el-card>

      <!-- 起终点信息：路线算不出来时，订单侧的信息（固废名称/产生企业）仍应展示 -->
      <el-card v-if="routeData || orderInfo" style="margin-bottom:20px">
        <template #header><span>起终点信息</span></template>
        <!--
          这里必须用 `routeData?.` —— 路线失败时 routeData 为 null，直接读它的属性会在
          **渲染期**抛 TypeError，把这张卡的内容整块打掉（连已经取到的订单信息也一起没了）。
        -->
        <el-descriptions :column="2" border>
          <el-descriptions-item label="起点">{{ routeData?.startAddress || '--' }}</el-descriptions-item>
          <el-descriptions-item label="终点">{{ routeData?.endAddress || '--' }}</el-descriptions-item>
          <el-descriptions-item label="起点经度">{{ routeData?.startLng || '--' }}</el-descriptions-item>
          <el-descriptions-item label="起点纬度">{{ routeData?.startLat || '--' }}</el-descriptions-item>
          <el-descriptions-item label="终点经度">{{ routeData?.endLng || '--' }}</el-descriptions-item>
          <el-descriptions-item label="终点纬度">{{ routeData?.endLat || '--' }}</el-descriptions-item>
          <el-descriptions-item label="固废名称">{{ orderInfo?.wasteName || '--' }}</el-descriptions-item>
          <el-descriptions-item label="产生企业">{{ orderInfo?.producerName || '--' }}</el-descriptions-item>
        </el-descriptions>
      </el-card>

      <!-- 路线节点 -->
      <el-card v-if="routeData && routeData.nodes && routeData.nodes.length > 0">
        <template #header><span>路线节点</span></template>
        <el-timeline>
          <el-timeline-item
            v-for="(node, index) in routeData.nodes"
            :key="index"
            :timestamp="node.address || '节点 ' + (index + 1)"
            :type="index === 0 ? 'primary' : index === routeData.nodes.length - 1 ? 'success' : ''"
          >
            {{ node.description || '' }}
            <template v-if="node.distanceFromStart">
              <span style="color:#909399;font-size:12px">距离起点 {{ node.distanceFromStart }} 公里</span>
            </template>
          </el-timeline-item>
        </el-timeline>
      </el-card>

      <el-empty v-if="!loading && !routeData && !routeError" description="暂无路线数据" />
    </div>
  </div>
</template>

<script setup>
/**
 * 运输路线页面 —— 展示固废运输路线信息
 *
 * 内容：
 * - 路线概览：运输里程（处置企业申报）、系统估算距离、预计耗时、预估成本
 * - 起终点信息：地址、经纬度
 * - 路线节点时间线
 *
 * 数据来源：calculateRouteByOrder() + getOrderDetail()，并行请求。
 * ⚠️ 里程以**申报值**为准（来自订单详情），系统估算只作交叉参考：
 *    系统那条路依赖经纬度，而本项目没有可靠的坐标来源，同城必算出 0。
 */
import { ref, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { calculateRouteByOrder, getOrderDetail } from '../../api/disposer'
import PageHeader from '@/components/PageHeader.vue'

const route = useRoute()

/** 页面加载状态 */
const loading = ref(false)

/** 路线数据 */
const routeData = ref(null)

/**
 * 路线计算失败的原因（后端返回的业务提示文案）
 * <p>
 * 非空时页面顶部显示一条 warning 提示，而不是渲染一堆 `--`。
 */
const routeError = ref('')

/** 关联订单信息 */
const orderInfo = ref(null)

/**
 * 处置企业申报的运输里程（公里）
 * <p>
 * 来自订单详情接口（`DisposalOrderVO.declaredDistance`），**不是**算出来的：
 * 系统按坐标算的那条路在同城场景下必然得出 0，所以页面上以申报值为准。
 */
const declaredDistance = computed(() => orderInfo.value?.declaredDistance ?? null)

/**
 * 系统估算是否可用
 * <p>
 * `distanceKm` 为 0（或缺失）时说明起终点落到了同一个点，那三张卡显示 `--` 而不是 0
 * —— 否则会出现「申报 25 公里」旁边写着「预估成本 0 元」的自相矛盾画面。
 */
const hasSystemEstimate = computed(() => Number(routeData.value?.distanceKm) > 0)

onMounted(async () => {
  loading.value = true
  // ⚠️ 两个请求**各自独立处理**，不能用 Promise.all：
  // 只要路线接口失败，Promise.all 就会整体 reject，连已经成功的订单详情也一起丢掉 ——
  // 表现是「固废名称」「产生企业」也变成 `--`，看起来像订单数据也没了，实际只是被牵连。
  const [routeRes, orderRes] = await Promise.allSettled([
    calculateRouteByOrder(route.params.orderId),
    getOrderDetail(route.params.orderId)
  ])

  if (orderRes.status === 'fulfilled') {
    orderInfo.value = orderRes.value.data
  }

  if (routeRes.status === 'fulfilled') {
    routeData.value = routeRes.value.data
  } else {
    // 后端业务异常返回的是 HTTP 200 + code!=200，拦截器 reject 出的是 new Error(res.message)
    // （没有 response 对象），HTTP 层错误才带 error.response.data.message —— 两种都取。
    routeError.value = routeRes.reason?.response?.data?.message
      || routeRes.reason?.message
      || '路线计算失败，请稍后重试'
  }

  loading.value = false
})
</script>

<style scoped>
.transport-route h3 { font-size: 20px; color: #303133; }
.metric-card { text-align: center; padding: 16px; background: #f5f7fa; border-radius: 8px; }
.metric-label { font-size: 13px; color: #909399; margin-bottom: 8px; }
.metric-value { font-size: 28px; font-weight: bold; color: #303133; }
.metric-value small { font-size: 14px; color: #909399; font-weight: normal; }
/* 数据来源标注 —— 申报值 / 系统估算必须一眼可辨，不能让人以为两个数是一回事 */
.metric-source { font-size: 12px; color: #c0c4cc; margin-top: 6px; }
/* 申报里程是这一页真正可用的里程，视觉上要突出 */
.metric-card--declared { background: #f0f9eb; }
.metric-card--declared .metric-value { color: #529b2e; }
</style>
