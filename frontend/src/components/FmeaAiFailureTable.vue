<script setup lang="ts">
import type { FmeaAiFailureRow } from '@/api/fmea'

defineProps<{
  rows: FmeaAiFailureRow[]
  disabled?: boolean
}>()

const emit = defineEmits<{
  recalc: [row: FmeaAiFailureRow]
}>()

const causeTypeOptions = [
  { label: '人 MAN', value: 'MAN' },
  { label: '机 MACHINE', value: 'MACHINE' },
  { label: '料 MATERIAL', value: 'MATERIAL' },
  { label: '法 METHOD', value: 'METHOD' },
  { label: '环 ENVIRONMENT', value: 'ENVIRONMENT' },
]

function causeCategory(type: string | null): string | null {
  return {
    MAN: '人',
    MACHINE: '机',
    MATERIAL: '料',
    METHOD: '法',
    ENVIRONMENT: '环',
  }[type ?? ''] ?? null
}

function syncCauseCategory(row: FmeaAiFailureRow) {
  row.causeCategory = causeCategory(row.causeType)
}

function characteristicSummary(row: FmeaAiFailureRow): string {
  return (row.characteristics ?? [])
    .map((item) => `${item.code ? `[${item.code}] ` : ''}${item.charName}`
      + `${item.isSpecial ? ` ${item.specialSymbol || 'CC/SC'}` : ''}`)
    .filter(Boolean)
    .join('；')
}
</script>

<template>
  <el-table :data="rows" border size="small" max-height="520">
    <el-table-column type="expand" width="42">
      <template #default="{ row }">
        <div class="draft-detail">
          <section class="draft-section">
            <h4>失效影响</h4>
            <div class="detail-grid">
              <el-form-item label="影响层级">
                <el-select v-model="row.effectLevel" :disabled="disabled">
                  <el-option label="本工位/下工步" value="LINE" />
                  <el-option label="下游工厂/客户工厂" value="PLANT" />
                  <el-option label="终端用户" value="USER" />
                </el-select>
              </el-form-item>
              <el-form-item label="严重度 S">
                <el-input-number v-model="row.severity" :min="1" :max="10"
                                 controls-position="right" :disabled="disabled"
                                 @change="emit('recalc', row)" />
              </el-form-item>
              <el-form-item label="影响描述" class="span-two">
                <el-input v-model="row.effectDescription" type="textarea"
                          :autosize="{ minRows: 2, maxRows: 4 }" :disabled="disabled" />
              </el-form-item>
            </div>
          </section>

          <section class="draft-section">
            <h4>失效原因与控制</h4>
            <div class="detail-grid">
              <el-form-item label="4M1E 分类">
                <el-select v-model="row.causeType" clearable :disabled="disabled"
                           @change="syncCauseCategory(row)">
                  <el-option v-for="item in causeTypeOptions" :key="item.value"
                             :label="item.label" :value="item.value" />
                </el-select>
              </el-form-item>
              <el-form-item label="频度 O">
                <el-input-number v-model="row.occurrence" :min="1" :max="10"
                                 controls-position="right" :disabled="disabled"
                                 @change="emit('recalc', row)" />
              </el-form-item>
              <el-form-item label="失效原因 FC" class="span-two">
                <el-input v-model="row.causeDescription" type="textarea"
                          :autosize="{ minRows: 2, maxRows: 4 }" :disabled="disabled" />
              </el-form-item>
              <el-form-item label="预防控制建议 PC">
                <el-input v-model="row.preventionControls" type="textarea"
                          :autosize="{ minRows: 2, maxRows: 4 }" :disabled="disabled" />
              </el-form-item>
              <el-form-item label="探测控制建议 DC">
                <el-input v-model="row.detectionControls" type="textarea"
                          :autosize="{ minRows: 2, maxRows: 4 }" :disabled="disabled" />
              </el-form-item>
              <el-form-item label="探测度 D">
                <el-input-number v-model="row.detection" :min="1" :max="10"
                                 controls-position="right" :disabled="disabled"
                                 @change="emit('recalc', row)" />
              </el-form-item>
              <el-form-item label="措施类型">
                <el-select v-model="row.actionType" :disabled="disabled">
                  <el-option label="预防" value="预防" />
                  <el-option label="探测" value="探测" />
                </el-select>
              </el-form-item>
              <el-form-item label="优化措施" class="span-two">
                <el-input v-model="row.suggestedOptimization" type="textarea"
                          :autosize="{ minRows: 2, maxRows: 4 }" :disabled="disabled" />
              </el-form-item>
              <el-form-item label="推荐依据" class="span-two">
                <el-input v-model="row.rationale" type="textarea"
                          :autosize="{ minRows: 2, maxRows: 4 }" :disabled="disabled" />
              </el-form-item>
            </div>
          </section>
        </div>
      </template>
    </el-table-column>
    <el-table-column width="46" align="center">
      <template #default="{ row }">
        <el-checkbox v-model="row.selected" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="功能" min-width="150">
      <template #default="{ row }">
        <span class="table-text">{{ row.functionDesc || '—' }}</span>
      </template>
    </el-table-column>
    <el-table-column label="特性" min-width="140">
      <template #default="{ row }">
        <span class="table-text">{{ characteristicSummary(row) || '—' }}</span>
      </template>
    </el-table-column>
    <el-table-column label="影响 FE" min-width="170">
      <template #default="{ row }">
        <el-input v-model="row.effectDescription" type="textarea"
                  :autosize="{ minRows: 1, maxRows: 3 }" :disabled="disabled" />
        <el-tag size="small" effect="plain">{{ row.effectLevel }}</el-tag>
      </template>
    </el-table-column>
    <el-table-column label="失效模式 FM" min-width="150">
      <template #default="{ row }">
        <el-input v-model="row.failureMode" type="textarea"
                  :autosize="{ minRows: 1, maxRows: 3 }" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="失效原因 FC" min-width="170">
      <template #default="{ row }">
        <el-input v-model="row.causeDescription" type="textarea"
                  :autosize="{ minRows: 1, maxRows: 3 }" :disabled="disabled" />
        <el-tag v-if="row.causeCategory" size="small" effect="plain">{{ row.causeCategory }}</el-tag>
      </template>
    </el-table-column>
    <el-table-column label="S" width="78">
      <template #default="{ row }">
        <el-input-number v-model="row.severity" :min="1" :max="10" size="small"
                         controls-position="right" style="width: 100%" :disabled="disabled"
                         @change="emit('recalc', row)" />
      </template>
    </el-table-column>
    <el-table-column label="O" width="78">
      <template #default="{ row }">
        <el-input-number v-model="row.occurrence" :min="1" :max="10" size="small"
                         controls-position="right" style="width: 100%" :disabled="disabled"
                         @change="emit('recalc', row)" />
      </template>
    </el-table-column>
    <el-table-column label="D" width="78">
      <template #default="{ row }">
        <el-input-number v-model="row.detection" :min="1" :max="10" size="small"
                         controls-position="right" style="width: 100%" :disabled="disabled"
                         @change="emit('recalc', row)" />
      </template>
    </el-table-column>
    <el-table-column label="AP" width="66" align="center">
      <template #default="{ row }">
        <el-tag v-if="row.actionPriority" size="small" effect="plain">
          {{ row.actionPriority }}
        </el-tag>
        <span v-else class="muted">待算</span>
      </template>
    </el-table-column>
  </el-table>
</template>

<style scoped lang="scss">
.draft-detail {
  padding: var(--space-3) var(--space-5) var(--space-5);
  background: var(--color-bg-subtle);
}

.draft-section {
  padding: var(--space-3) 0 var(--space-4);
  border-bottom: 1px solid var(--color-border-subtle);

  &:last-child {
    border-bottom: 0;
  }

  h4 {
    margin: 0 0 var(--space-3);
    color: var(--color-text-primary);
    font-size: var(--font-size-sm);
  }
}

.detail-grid {
  display: grid;
  gap: var(--space-3) var(--space-4);
  grid-template-columns: repeat(2, minmax(0, 1fr));

  .span-two {
    grid-column: 1 / -1;
  }
}

.table-text {
  color: var(--color-text-secondary);
  white-space: normal;
}

@media (max-width: 900px) {
  .detail-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
