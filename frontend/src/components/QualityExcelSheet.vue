<script setup lang="ts">
import { computed } from 'vue'

/**
 * 只读类 Excel 预览表（替代 Handsontable 评估授权版本）。
 *
 * <p>当前唯一调用方是控制计划「Excel 视图」的只读预览，因此用 Element Plus Table 渲染；
 * 嵌套表头按「父 / 子」拼成单层标题，编辑仍在业务表格里完成。</p>
 */
export interface SheetColumn {
  title: string
  width?: number
  type?: 'text' | 'numeric' | 'dropdown' | 'date'
  source?: string[]
  readOnly?: boolean
  children?: SheetColumn[]
}

interface LeafColumn {
  key: string
  title: string
  width?: number
}

const props = withDefaults(defineProps<{
  modelValue: (string | number | null)[][]
  columns: SheetColumn[]
  rowHeaders?: boolean | string[]
  height?: number
  readOnlyColumns?: number[]
}>(), {
  rowHeaders: true,
  height: 420,
  readOnlyColumns: () => [],
})

function flatten(columns: SheetColumn[], prefix = ''): LeafColumn[] {
  const result: LeafColumn[] = []
  for (const column of columns) {
    const title = prefix ? `${prefix} / ${column.title}` : column.title
    if (column.children?.length) {
      result.push(...flatten(column.children, title))
    } else {
      result.push({ key: `c${result.length}`, title, width: column.width })
    }
  }
  return result
}

const leafColumns = computed(() => flatten(props.columns))

const rows = computed(() =>
  props.modelValue.map((cells, rowIndex) => {
    const row: Record<string, string | number | null> = { __index: rowIndex + 1 }
    leafColumns.value.forEach((column, colIndex) => {
      row[column.key] = cells[colIndex] ?? ''
    })
    return row
  }),
)

/** 与旧组件保持同一 API：返回空单元格坐标（忽略只读列），供业务侧校验。 */
function validate(): { row: number; col: number }[] {
  const result: { row: number; col: number }[] = []
  props.modelValue.forEach((cells, rowIndex) => {
    leafColumns.value.forEach((_column, colIndex) => {
      if (props.readOnlyColumns.includes(colIndex)) {
        return
      }
      const cell = cells[colIndex]
      if (cell == null || cell === undefined || String(cell).trim() === '') {
        result.push({ row: rowIndex, col: colIndex })
      }
    })
  })
  return result
}

defineExpose({ validate })
</script>

<template>
  <div class="quality-sheet">
    <el-table :data="rows" :height="height" size="small" border stripe>
      <el-table-column v-if="rowHeaders" label="#" width="52" align="center">
        <template #default="{ row }">{{ row.__index }}</template>
      </el-table-column>
      <el-table-column v-for="column in leafColumns" :key="column.key"
                       :prop="column.key" :label="column.title"
                       :width="column.width" show-overflow-tooltip />
    </el-table>
  </div>
</template>

<style scoped>
.quality-sheet {
  width: 100%;
}
</style>
