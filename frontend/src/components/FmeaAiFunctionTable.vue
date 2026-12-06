<script setup lang="ts">
import type { FmeaAiFunctionRow } from '@/api/fmea'

defineProps<{
  rows: FmeaAiFunctionRow[]
  disabled?: boolean
}>()
</script>

<template>
  <el-table :data="rows" border size="small" max-height="460">
    <el-table-column width="46" align="center">
      <template #default="{ row }">
        <el-checkbox v-model="row.selected" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="功能（动词+名词）" min-width="220">
      <template #default="{ row }">
        <el-input v-model="row.functionDesc" type="textarea" :autosize="{ minRows: 1, maxRows: 3 }"
                  :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="功能分类" width="130">
      <template #default="{ row }">
        <el-input v-model="row.functionCategory" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="可测量要求" min-width="220">
      <template #default="{ row }">
        <el-input v-model="row.requirement" type="textarea" :autosize="{ minRows: 1, maxRows: 3 }"
                  :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="依据" min-width="160">
      <template #default="{ row }">
        <el-input v-model="row.rationale" type="textarea" :autosize="{ minRows: 1, maxRows: 2 }"
                  :disabled="disabled" />
      </template>
    </el-table-column>
  </el-table>
</template>
