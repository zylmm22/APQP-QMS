<script setup lang="ts">
import type { FmeaAiStructureRow } from '@/api/fmea'

defineProps<{
  rows: FmeaAiStructureRow[]
  childNodeType: string
  disabled?: boolean
}>()

const categoryOptions = ['人', '机', '料', '法', '环']
</script>

<template>
  <el-table :data="rows" border size="small" max-height="420">
    <el-table-column width="46" align="center">
      <template #default="{ row }">
        <el-checkbox v-model="row.selected" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column :label="childNodeType || '名称'" min-width="240">
      <template #default="{ row }">
        <el-input v-model="row.name" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column v-if="childNodeType === '工作要素'" label="4M 分类" width="120">
      <template #default="{ row }">
        <el-select v-model="row.category" clearable :disabled="disabled">
          <el-option v-for="item in categoryOptions" :key="item" :label="item" :value="item" />
        </el-select>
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
