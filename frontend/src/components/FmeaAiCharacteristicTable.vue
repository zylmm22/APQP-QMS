<script setup lang="ts">
import type { FmeaAiCharacteristicRow } from '@/api/fmea'

defineProps<{
  rows: FmeaAiCharacteristicRow[]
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
    <el-table-column prop="functionDesc" label="所属功能" min-width="160" show-overflow-tooltip />
    <el-table-column label="编号" width="100">
      <template #default="{ row }">
        <el-input v-model="row.code" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="特性名称" min-width="180">
      <template #default="{ row }">
        <el-input v-model="row.charName" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="分类" width="120">
      <template #default="{ row }">
        <el-input v-model="row.category" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="技术要求" min-width="180">
      <template #default="{ row }">
        <el-input v-model="row.technicalRequirement" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="特殊特性" width="110" align="center">
      <template #default="{ row }">
        <el-checkbox v-model="row.isSpecial" :disabled="disabled" />
      </template>
    </el-table-column>
    <el-table-column label="符号" width="100">
      <template #default="{ row }">
        <el-input v-model="row.specialSymbol" :disabled="disabled || !row.isSpecial" />
      </template>
    </el-table-column>
    <el-table-column label="依据" min-width="150">
      <template #default="{ row }">
        <el-input v-model="row.rationale" :disabled="disabled" />
      </template>
    </el-table-column>
  </el-table>
</template>
