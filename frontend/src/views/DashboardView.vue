<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { apqpApi, type ProjectOverview } from '@/api/apqp'
import { fmeaApi, gaugeApi, ppapApi, spcApi,
  type CalibrationAlert, type FmeaCanvas, type PpapGate, type SpcSummaryItem } from '@/api/quality'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'
import type { UiTagType } from '@/types/ui'

const router = useRouter()
const projectStore = useProjectStore()
const userStore = useUserStore()

const loading = ref(false)
const overview = ref<ProjectOverview | null>(null)
const fmea = ref<FmeaCanvas | null>(null)
const spc = ref<SpcSummaryItem[]>([])
const ppap = ref<PpapGate | null>(null)
const alerts = ref<CalibrationAlert[]>([])

const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 12) return '上午好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

const displayName = computed(() => userStore.profile?.displayName ?? '')

const approval = computed(() => {
  if (!overview.value || overview.value.totalDeliverables === 0) {
    return { percent: 0, approved: 0, total: 0 }
  }
  const { approvedDeliverables, totalDeliverables } = overview.value
  return {
    percent: Math.round((approvedDeliverables / totalDeliverables) * 100),
    approved: approvedDeliverables,
    total: totalDeliverables,
  }
})

const stages = computed(() => overview.value?.stages ?? [])

const apHigh = computed(() => fmea.value?.apSummary.H ?? 0)
const apPending = computed(
  () => (fmea.value?.rows ?? []).filter((row) => row.decisionRequired).length,
)

const spcItems = computed(() => spc.value)
const spcViolations = computed(
  () => spc.value.reduce((sum, item) => sum + item.violations, 0),
)
const spcBelowTarget = computed(
  () => spc.value.filter((item) => item.cpk != null && Number(item.cpk) < Number(item.cpkTarget)),
)

const overdueGauges = computed(() => alerts.value.filter((alert) => alert.level === '逾期'))
const soonGauges = computed(() => alerts.value.filter((alert) => alert.level === '临期'))

/** 需要处理的事情，按紧急程度排序；每项都带跳转目标 */
const todos = computed(() => {
  const items: { key: string; level: 'danger' | 'warning' | 'info'; text: string; path: string }[] = []
  const pending = overview.value?.pendingReviewDeliverables ?? 0
  if (pending) {
    items.push({
      key: 'pending',
      level: 'warning',
      text: `${pending} 份交付物待审批`,
      path: `/apqp/gate?phase=${overview.value?.currentPhase ?? 1}`,
    })
  }
  if (apPending.value) {
    items.push({
      key: 'ap',
      level: 'danger',
      text: `PFMEA 有 ${apPending.value} 行 AP=高未处置`,
      path: '/tools/fmea',
    })
  }
  if (spcViolations.value) {
    items.push({
      key: 'spc',
      level: 'danger',
      text: `SPC ${spcViolations.value} 个判异点待分析`,
      path: '/tools/spc',
    })
  }
  if (spcBelowTarget.value.length) {
    items.push({
      key: 'cpk',
      level: 'warning',
      text: `${spcBelowTarget.value.length} 个监控项 Cpk 未达目标`,
      path: '/tools/spc',
    })
  }
  if (overdueGauges.value.length) {
    items.push({
      key: 'gauge',
      level: 'danger',
      text: `${overdueGauges.value.length} 台量具校准逾期`,
      path: '/tools/gauges',
    })
  }
  if (soonGauges.value.length) {
    items.push({
      key: 'gauge-soon',
      level: 'warning',
      text: `${soonGauges.value.length} 台量具校准临期`,
      path: '/tools/gauges',
    })
  }
  if (ppap.value && !ppap.value.unlocked) {
    items.push({
      key: 'ppap',
      level: 'info',
      text: `PPAP 门禁未解锁（${ppap.value.approvedRequired}/${ppap.value.totalRequired}）`,
      path: '/tools/ppap',
    })
  }
  return items
})

const phaseStatus = (status: string): UiTagType => {
  if (status === '已完成') return 'success'
  if (status === '进行中') return 'primary'
  return 'info'
}

const cpkTone = (item: SpcSummaryItem): UiTagType => {
  if (item.cpk == null) return 'info'
  return Number(item.cpk) >= Number(item.cpkTarget) ? 'success' : 'danger'
}

async function load() {
  if (!projectStore.currentId) {
    overview.value = null
    fmea.value = null
    spc.value = []
    ppap.value = null
    return
  }
  loading.value = true
  const projectId = projectStore.currentId
  // 各卡片独立失败：一个模块没数据不该让整个工作台空白
  const [overviewResult, fmeaResult, spcResult, ppapResult, alertResult] = await Promise.allSettled([
    apqpApi.overview(projectId),
    fmeaApi.canvas(projectId, 'PFMEA'),
    spcApi.summary(projectId),
    ppapApi.gate(projectId),
    gaugeApi.alerts(),
  ])
  overview.value = overviewResult.status === 'fulfilled' ? overviewResult.value : null
  fmea.value = fmeaResult.status === 'fulfilled' ? fmeaResult.value : null
  spc.value = spcResult.status === 'fulfilled' ? spcResult.value : []
  ppap.value = ppapResult.status === 'fulfilled' ? ppapResult.value : null
  alerts.value = alertResult.status === 'fulfilled' ? alertResult.value : []
  loading.value = false
}

function goPhase(phase: number) {
  router.push({ path: '/apqp/gate', query: { phase: String(phase) } })
}

onMounted(async () => {
  if (!projectStore.projects.length) {
    await projectStore.load()
  }
  await load()
})

// 顶栏切换项目后自动重算
watch(() => projectStore.currentId, load)
</script>

<template>
  <div class="page" v-loading="loading">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">{{ greeting }}，{{ displayName }}</h1>
        <p class="page-desc">
          {{ projectStore.current
            ? `${projectStore.current.code} · ${projectStore.current.name} · ${projectStore.current.customer || '未填客户'}`
            : '尚未选择项目，请从顶栏选择一个 APQP 项目' }}
        </p>
      </div>
      <div class="page-actions">
        <el-button @click="router.push('/tools/fmea')">FMEA</el-button>
        <el-button @click="router.push('/tools/spc')">SPC</el-button>
        <el-button type="primary" @click="router.push('/apqp/gate')">进入门径</el-button>
      </div>
    </div>

    <!-- 指标行 -->
    <div class="stat-grid">
      <div class="stat">
        <div class="stat-label">交付物批准率</div>
        <div class="stat-value is-primary">{{ approval.percent }}<span class="unit">%</span></div>
        <el-progress :percentage="approval.percent" :stroke-width="4" :show-text="false"
                     :status="approval.percent === 100 ? 'success' : undefined" class="stat-bar" />
        <div class="stat-foot num">{{ approval.approved }} / {{ approval.total }} 份已批准</div>
      </div>
      <div class="stat">
        <div class="stat-label">当前阶段</div>
        <div class="stat-value">
          P{{ overview?.currentPhase ?? '-' }}
          <span class="unit-sm">{{ stages.find(s => s.phase === overview?.currentPhase)?.name ?? '' }}</span>
        </div>
        <div class="stat-foot">
          {{ overview ? `待审批 ${overview.pendingReviewDeliverables} 份` : '暂无项目数据' }}
        </div>
      </div>
      <div class="stat">
        <div class="stat-label">PFMEA 风险</div>
        <div class="stat-value" :class="apHigh ? 'is-danger' : 'is-success'">{{ apHigh }}</div>
        <div class="stat-foot">
          AP=高 {{ apHigh }} 项 · 待处置 {{ apPending }} 行
        </div>
      </div>
      <div class="stat">
        <div class="stat-label">SPC 过程能力</div>
        <div class="stat-value" :class="spcViolations ? 'is-danger' : 'is-success'">
          {{ spcItems.length }}<span class="unit-sm">项监控</span>
        </div>
        <div class="stat-foot">
          判异 {{ spcViolations }} 点 · Cpk 未达标 {{ spcBelowTarget.length }} 项
        </div>
      </div>
      <div class="stat">
        <div class="stat-label">量具校准</div>
        <div class="stat-value" :class="overdueGauges.length ? 'is-danger' : 'is-success'">
          {{ overdueGauges.length }}<span class="unit-sm">逾期</span>
        </div>
        <div class="stat-foot">临期 {{ soonGauges.length }} 台 · 共 {{ alerts.length }} 条预警</div>
      </div>
    </div>

    <div class="dash-cols">
      <!-- 五阶段 -->
      <div class="card">
        <div class="card-head">
          <span class="card-title">APQP 五阶段</span>
          <span class="card-hint">点击阶段查看交付物</span>
        </div>

        <div v-if="!stages.length" class="empty-block">
          <el-empty description="暂无阶段数据" :image-size="80" />
        </div>

        <div v-else class="phase-list">
          <button v-for="stage in stages" :key="stage.id" type="button" class="phase-row"
                  :class="{ 'is-current': stage.phase === overview?.currentPhase }"
                  @click="goPhase(stage.phase)">
            <span class="phase-no num">P{{ stage.phase }}</span>
            <span class="phase-main">
              <span class="phase-name">{{ stage.name }}</span>
              <el-progress :percentage="stage.totalCount
                              ? Math.round((stage.approvedCount / stage.totalCount) * 100) : 0"
                           :stroke-width="4" :show-text="false"
                           :status="stage.status === '已完成' ? 'success' : undefined" />
            </span>
            <span class="phase-count num">{{ stage.approvedCount }}/{{ stage.totalCount }}</span>
            <el-tag :type="phaseStatus(stage.status)" size="small" effect="plain">
              {{ stage.status }}
            </el-tag>
          </button>
        </div>
      </div>

      <!-- 待办 -->
      <div class="card">
        <div class="card-head">
          <span class="card-title">待处理</span>
          <span class="card-hint">{{ todos.length }} 项</span>
        </div>
        <div v-if="!todos.length" class="empty-block">
          <el-empty description="当前没有需要处理的事项" :image-size="80" />
        </div>
        <ul v-else class="todo-list">
          <li v-for="item in todos" :key="item.key">
            <button type="button" class="todo-item" @click="router.push(item.path)">
              <span class="todo-dot" :class="`is-${item.level}`" />
              <span class="todo-text">{{ item.text }}</span>
              <span class="todo-arrow">→</span>
            </button>
          </li>
        </ul>

        <div v-if="ppap" class="gate-strip">
          <span class="card-hint">PPAP 门禁</span>
          <el-tag :type="ppap.unlocked ? 'success' : 'warning'" size="small">
            {{ ppap.unlocked ? '已解锁' : '未解锁' }}
          </el-tag>
        </div>
      </div>
    </div>

    <!-- SPC 监控项 -->
    <div v-if="spcItems.length" class="card">
      <div class="card-head">
        <span class="card-title">SPC 监控项</span>
        <el-button link type="primary" size="small" @click="router.push('/tools/spc')">
          查看全部
        </el-button>
      </div>
      <el-table border :data="spcItems.slice(0, 6)" size="small">
        <el-table-column prop="code" label="编号" width="120" />
        <el-table-column prop="name" label="监控项" min-width="160" show-overflow-tooltip />
        <el-table-column prop="chartType" label="控制图" width="100" />
        <el-table-column label="Cpk" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="cpkTone(row)" size="small" effect="plain">{{ row.cpk ?? '—' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="判异" width="90" align="center">
          <template #default="{ row }">
            <span :class="row.violations ? 'text-danger num' : 'muted num'">{{ row.violations }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="verdict" label="判定" min-width="180" show-overflow-tooltip />
      </el-table>
    </div>
  </div>
</template>

<style scoped lang="scss">
.unit {
  margin-left: 2px;
  font-size: 16px;
  font-weight: 500;
  color: var(--apqp-text-muted);
}

.unit-sm {
  margin-left: 6px;
  font-size: 13px;
  font-weight: 400;
  color: var(--apqp-text-muted);
}

.stat-bar {
  margin: 10px 0 6px;
}

.dash-cols {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: var(--apqp-space-4);
  margin-top: var(--apqp-space-4);
}

@media (max-width: 1100px) {
  .dash-cols {
    grid-template-columns: 1fr;
  }
}

/* 五阶段列表 */
.phase-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.phase-row {
  display: grid;
  grid-template-columns: 34px minmax(0, 1fr) 56px auto;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  background: transparent;
  border: 1px solid transparent;
  border-radius: 6px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: background-color 160ms ease, border-color 160ms ease;
}

.phase-row:hover {
  background: var(--apqp-bg-subtle);
  border-color: var(--apqp-border);
}

.phase-row.is-current {
  background: var(--apqp-primary-soft);
  border-color: var(--apqp-primary-border);
}

.phase-no {
  font-size: 13px;
  font-weight: 600;
  color: var(--apqp-primary);
}

.phase-main {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.phase-name {
  font-size: 13px;
  color: var(--apqp-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.phase-count {
  font-size: 12px;
  color: var(--apqp-text-muted);
  text-align: right;
}

/* 待办 */
.todo-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.todo-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 9px 10px;
  background: transparent;
  border: none;
  border-radius: 6px;
  font-family: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: background-color 160ms ease;
}

.todo-item:hover {
  background: var(--apqp-bg-subtle);
}

.todo-dot {
  flex: none;
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.todo-dot.is-danger { background: var(--apqp-danger); }
.todo-dot.is-warning { background: var(--apqp-warning); }
.todo-dot.is-info { background: var(--apqp-info); }

.todo-text {
  flex: 1;
  min-width: 0;
  color: var(--apqp-text-secondary);
}

.todo-arrow {
  color: var(--apqp-text-placeholder);
}

.gate-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--apqp-border);
}
</style>
