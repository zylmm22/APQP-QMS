<script setup lang="ts">
import type { FmeaAiNodeKind, FmeaAiNodeRow } from '@/api/fmea'

const props = defineProps<{
  rows: FmeaAiNodeRow[]
  kind: FmeaAiNodeKind
  disabled?: boolean
}>()

const impactScopeOptions = ['本厂', '下工序', '最终用户']
const causeCategoryOptions = ['人', '机', '料', '法', '环']

const DESCRIPTION_LABEL: Record<FmeaAiNodeKind, string> = {
  failureMode: '失效模式 FM',
  failureEffect: '失效后果 FE',
  failureCause: '失效原因 FC',
  preventionControl: '预防措施 PC',
  detectionControl: '探测措施 DC',
}
</script>

<template>
  <el-table :data="props.rows" border size="small" max-height="460">
    <el-table-column width="46" align="center">
      <template #default="{ row }">
        <el-checkbox v-model="row.selected" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column :label="DESCRIPTION_LABEL[kind]" min-width="280">
      <template #default="{ row }">
        <el-input v-model="row.description" type="textarea"
                  :autosize="{ minRows: 1, maxRows: 3 }" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column v-if="kind === 'failureEffect'" label="影响范围" width="130">
      <template #default="{ row }">
        <el-select v-model="row.impactScope" :disabled="disabled">
          <el-option v-for="item in impactScopeOptions" :key="item" :label="item" :value="item" />
        </el-select>
      </template>
    </el-table-column>
    <el-table-column v-if="kind === 'failureEffect'" label="严重度 S" width="120">
      <template #default="{ row }">
        <el-input-number v-model="row.severity" :min="1" :max="10" controls-position="right"
                         :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column v-if="kind === 'failureCause'" label="4M1E" width="110">
      <template #default="{ row }">
        <el-select v-model="row.causeCategory" :disabled="disabled" clearable>
          <el-option v-for="item in causeCategoryOptions" :key="item" :label="item" :value="item" />
        </el-select>
      </template>
    </el-table-column>
    <el-table-column v-if="kind === 'failureCause' || kind === 'preventionControl'"
                     label="频度 O" width="120">
      <template #default="{ row }">
        <el-input-number v-model="row.occurrence" :min="1" :max="10" controls-position="right"
                         :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column v-if="kind === 'failureCause' || kind === 'detectionControl'"
                     label="探测度 D" width="120">
      <template #default="{ row }">
        <el-input-number v-model="row.detection" :min="1" :max="10" controls-position="right"
                         :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="依据" min-width="160">
      <template #default="{ row }">
        <el-input v-model="row.rationale" type="textarea"
                  :autosize="{ minRows: 1, maxRows: 2 }" :disabled="disabled" />
      </template>
    </el-table-column>
  </el-table>
</template>
