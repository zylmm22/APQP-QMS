<script setup lang="ts">
import { computed, watch } from 'vue'
import { useRouter } from 'vue-router'
import type { FormData, FormSchema, FormSection } from '@/api/apqp'

/**
 * APQP 交付物表单渲染器。
 *
 * 按后端下发的 schema（classpath:forms/*.json）渲染真实表单：
 * 抬头（编号 / 版本 / 依据标准 / 目的）、分区字段、明细表格、签署栏。
 * 数据与模板分离，schema 升级不影响历史数据（form_rev 标记版本）。
 */
const props = defineProps<{
  schema: FormSchema
  readonly?: boolean
  /** 后端给出的未完成必填项（标签或分区标题） */
  missing?: string[]
}>()

const model = defineModel<FormData>({ required: true })
const router = useRouter()

const missingSet = computed(() => new Set(props.missing ?? []))

const signRoles = computed(() =>
  props.schema.signRoles?.length ? props.schema.signRoles : ['编制', '审核', '批准'],
)

function blankRow(section: FormSection): Record<string, string> {
  const row: Record<string, string> = {}
  for (const column of section.columns ?? []) {
    row[column.k] = ''
  }
  return row
}

/** 预置行：清单类表单把标准条目印在表上，固定列只读 */
function presetRows(section: FormSection): Array<Record<string, string>> {
  return (section.defaultRows ?? []).map((preset) => {
    const row: Record<string, string> = {}
    for (const column of section.columns ?? []) {
      row[column.k] = preset[column.k] ?? ''
    }
    return row
  })
}

/** 补齐字段与表格行的初始骨架，保证输入框永远有绑定目标 */
function ensureData() {
  const data = model.value
  data.fields ??= {}
  data.tables ??= {}
  data.sign ??= {}
  for (const section of props.schema.sections ?? []) {
    if (section.type === 'fields') {
      for (const field of section.fields ?? []) {
        if (data.fields[field.k] === undefined) {
          data.fields[field.k] = field.defaultValue ?? ''
        }
      }
    } else if (section.type === 'table') {
      let rows = Array.isArray(data.tables[section.key]) ? data.tables[section.key] : []
      // 预置行还没落库时，用模板里的标准条目铺开；固定列始终以模板为准
      if (!rows.length && section.defaultRows?.length) {
        rows = presetRows(section)
      }
      while (rows.length < (section.rows ?? 3)) {
        rows.push(blankRow(section))
      }
      for (const row of rows) {
        for (const column of section.columns ?? []) {
          if (row[column.k] === undefined) {
            row[column.k] = ''
          }
        }
      }
      data.tables[section.key] = rows
    }
  }
  if (props.schema.sign) {
    for (let index = 0; index < signRoles.value.length; index++) {
      data.sign[`role${index}`] ??= ''
      data.sign[`date${index}`] ??= ''
    }
  }
}

watch(() => props.schema, ensureData, { immediate: true })

const rowsOf = (section: FormSection) => model.value.tables[section.key] ?? []

/** 清单行锁定：标准条目必须与手册一致，不允许漏项或改动 */
const isLocked = (section: FormSection) => Boolean(section.lockRows)

function addRow(section: FormSection) {
  const rows = model.value.tables[section.key] ?? []
  rows.push(blankRow(section))
  model.value.tables[section.key] = rows
}

function removeRow(section: FormSection, index: number) {
  const rows = model.value.tables[section.key] ?? []
  rows.splice(index, 1)
  if (!rows.length) {
    rows.push(blankRow(section))
  }
}

/**
 * 预置行之外的追加行：固定列在追加行里没有预置内容，允许自行填写。
 * 否则「+ 添加一行」得到的是一整排只读空格，等于加不了。
 */
function isPresetRow(section: FormSection, index: number) {
  return index < (section.defaultRows?.length ?? 0)
}

/** 表格自带「序号」列时不再另加一行号，否则纸上会出现两个序号 */
function showIndex(section: FormSection) {
  const first = (section.columns ?? [])[0]
  return !first || (first.k !== 'no' && !first.label.includes('序号'))
}

/** 该行是否已判定：预置行只看「非模板列」，与后端 rowFilled 同规则 */
function rowTouched(section: FormSection, row: Record<string, string>, index: number) {
  const preset = isPresetRow(section, index)
  return (section.columns ?? []).some(
    (column) => ((!column.fixed && !column.prefilled) || !preset)
      && (row[column.k] ?? '').trim() !== '',
  )
}

function touchedCount(section: FormSection) {
  return rowsOf(section).filter((row, index) => rowTouched(section, row, index)).length
}

function sectionMissing(section: FormSection) {
  if (!missingSet.value.size) {
    return false
  }
  if (section.type === 'table') {
    // 逐行清单的缺项是「分区标题 · 条目名」，按前缀匹配
    return [...missingSet.value].some(
      (item) => item === section.title || item.startsWith(`${section.title} · `),
    )
  }
  return (section.fields ?? []).some((field) => missingSet.value.has(field.label))
}

function fieldMissing(label: string) {
  return missingSet.value.has(label)
}

function openModule() {
  const link = props.schema.module
  if (!link) {
    return
  }
  router.push({ path: link.path, query: link.arg ? { mode: link.arg } : {} })
}
</script>

<template>
  <div class="form-paper">
    <!-- 抬头 -->
    <header class="paper-head">
      <div class="company">企业名称：______________________</div>
      <h2 class="paper-title">{{ schema.name }}</h2>
      <div class="meta">
        <span>文件编号：{{ schema.code }}</span>
        <span>版本：{{ schema.rev }}</span>
        <span v-if="schema.standard">依据：{{ schema.standard }}</span>
      </div>
      <div v-if="schema.purpose" class="purpose">
        <b>用途：</b>{{ schema.purpose }}
      </div>
      <div v-if="schema.module" class="module-link">
        <el-button size="small" type="primary" plain @click="openModule">
          {{ schema.module.label }}
        </el-button>
        <span class="muted">本表为汇总记录，明细数据在该模块中维护</span>
      </div>
    </header>

    <!-- 分区 -->
    <section v-for="section in schema.sections" :key="section.key" class="paper-section">
      <h3 class="section-title" :class="{ 'is-missing': sectionMissing(section) }">
        {{ section.title }}
        <el-tag v-if="section.required" size="small" type="danger" effect="plain">必填</el-tag>
        <span v-if="sectionMissing(section)" class="miss-tip">未完成</span>
      </h3>
      <p v-if="section.hint" class="section-hint">{{ section.hint }}</p>

      <!-- 字段区 -->
      <el-row v-if="section.type === 'fields'" :gutter="16">
        <el-col v-for="field in section.fields" :key="field.k" :span="field.span || 12">
          <div class="field" :class="{ 'is-missing': fieldMissing(field.label) }">
            <label class="field-label">
              <span v-if="field.required" class="req">*</span>{{ field.label }}
            </label>

            <el-select v-if="field.type === 'select'" v-model="model.fields[field.k]" :disabled="readonly"
                       clearable filterable :placeholder="field.placeholder || '请选择'" style="width: 100%">
              <el-option v-for="option in field.options" :key="option" :label="option" :value="option" />
            </el-select>

            <el-date-picker v-else-if="field.type === 'date'" v-model="model.fields[field.k]"
                            type="date" value-format="YYYY-MM-DD" :disabled="readonly"
                            :placeholder="field.placeholder || '选择日期'" style="width: 100%" />

            <el-input v-else-if="field.type === 'textarea'" v-model="model.fields[field.k]"
                      type="textarea" :rows="3" :disabled="readonly"
                      :placeholder="field.placeholder || `请填写${field.label}`" />

            <el-input v-else v-model="model.fields[field.k]" :disabled="readonly"
                      :inputmode="field.type === 'number' ? 'decimal' : undefined"
                      :placeholder="field.placeholder || `请填写${field.label}`" />

            <div v-if="field.hint" class="field-hint">{{ field.hint }}</div>
          </div>
        </el-col>
      </el-row>

      <!-- 表格区 -->
      <div v-else-if="section.type === 'table'" class="table-wrap">
        <table class="form-table">
          <thead>
            <tr>
              <th v-if="showIndex(section)" class="idx">#</th>
              <th v-for="column in section.columns" :key="column.k"
                  :style="column.width ? { width: `${column.width}px`, minWidth: `${column.width}px` } : {}">
                {{ column.label }}
              </th>
              <th v-if="!readonly && !isLocked(section)" class="ops">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(row, index) in rowsOf(section)" :key="index"
                :class="{ 'row-empty': section.requireAllRows && !rowTouched(section, row, index) }">
              <td v-if="showIndex(section)" class="idx">{{ index + 1 }}</td>
              <td v-for="column in section.columns" :key="column.k"
                  :class="{ 'cell-fixed': column.fixed && isPresetRow(section, index) }">
                <span v-if="column.fixed && isPresetRow(section, index)" class="fixed-text">
                  {{ row[column.k] }}
                </span>
                <el-select v-else-if="column.type === 'select'" v-model="row[column.k]" size="small"
                           :disabled="readonly" clearable filterable placeholder="">
                  <el-option v-for="option in column.options" :key="option" :label="option" :value="option" />
                </el-select>
                <el-date-picker v-else-if="column.type === 'date'" v-model="row[column.k]" size="small"
                                type="date" value-format="YYYY-MM-DD" :disabled="readonly" placeholder="" />
                <el-input v-else v-model="row[column.k]" size="small" :disabled="readonly"
                          :inputmode="column.type === 'number' ? 'decimal' : undefined"
                          :placeholder="column.hint || ''" />
              </td>
              <td v-if="!readonly && !isLocked(section)" class="ops">
                <el-button link type="danger" size="small" @click="removeRow(section, index)">删除</el-button>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-if="!readonly" class="table-actions">
          <el-button v-if="!isLocked(section)" size="small" type="primary" plain @click="addRow(section)">
            + 添加一行
          </el-button>
          <span v-if="section.requireAllRows" class="muted table-note">
            共 {{ rowsOf(section).length }} 行，已判定 {{ touchedCount(section) }} 行
          </span>
          <span v-else-if="isLocked(section)" class="muted table-note">
            标准条目共 {{ rowsOf(section).length }} 行，行数锁定
          </span>
        </div>
      </div>
    </section>

    <!-- 签署栏 -->
    <section v-if="schema.sign" class="paper-section">
      <h3 class="section-title">签署</h3>
      <table class="sign-table">
        <tbody>
          <tr>
            <td v-for="(role, index) in signRoles" :key="`h${index}`" class="sign-role">{{ role }}</td>
          </tr>
          <tr>
            <td v-for="(_role, index) in signRoles" :key="`i${index}`">
              <div class="sign-cell">
                <el-input v-model="model.sign[`role${index}`]" :disabled="readonly"
                          size="small" placeholder="签字" />
                <el-date-picker v-model="model.sign[`date${index}`]" :disabled="readonly"
                                size="small" type="date" value-format="YYYY-MM-DD" placeholder="日期" />
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </section>

    <footer class="paper-foot">
      <span>本表随 APQP 项目归档，保存于质量管理系统</span>
      <span>{{ schema.code }} Rev.{{ schema.rev }}</span>
    </footer>
  </div>
</template>

<style scoped lang="scss">
.form-paper {
  background: #fff;
  border: 1px solid #dcdfe6;
  border-radius: 6px;
  padding: 22px 28px 16px;
  color: #303133;
  font-size: 13px;
  /* el-row 的 gutter 用负外边距实现，会溢出 8px；裁掉而不是让整页横向滚动 */
  overflow-x: clip;
}

.paper-head {
  border-bottom: 2px solid #303133;
  padding-bottom: 10px;
  margin-bottom: 16px;
}

.company {
  font-size: 12px;
  color: #909399;
  letter-spacing: 1px;
}

.paper-title {
  margin: 6px 0 4px;
  font-size: 20px;
  font-weight: 700;
  text-align: center;
  letter-spacing: 2px;
}

.meta {
  display: flex;
  justify-content: center;
  gap: 22px;
  font-size: 12px;
  color: #606266;
  flex-wrap: wrap;
}

.purpose {
  margin-top: 8px;
  padding: 8px 10px;
  background: #f5f7fa;
  border-left: 3px solid #2563eb;
  font-size: 12px;
  line-height: 1.7;
  color: #4b5563;
}

.module-link {
  margin-top: 8px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.paper-section {
  margin-bottom: 18px;
}

.section-title {
  font-size: 14px;
  font-weight: 600;
  margin: 0 0 6px;
  padding-left: 8px;
  border-left: 3px solid #303133;
  display: flex;
  align-items: center;
  gap: 8px;

  &.is-missing {
    border-left-color: #dc2626;
    color: #dc2626;
  }
}

.miss-tip {
  font-size: 11px;
  font-weight: 400;
  color: #dc2626;
}

.section-hint {
  margin: 0 0 8px;
  font-size: 12px;
  color: #909399;
}

.field {
  margin-bottom: 10px;

  &.is-missing .field-label {
    color: #dc2626;
  }
}

.field-label {
  display: block;
  font-size: 12px;
  color: #606266;
  margin-bottom: 4px;
}

.req {
  color: #dc2626;
  margin-right: 2px;
}

.field-hint {
  font-size: 11px;
  color: #a8abb2;
  margin-top: 2px;
  line-height: 1.5;
}

/* 表格：模拟纸质表单的实线网格 */
.table-wrap {
  overflow-x: auto;
}

.form-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;

  th,
  td {
    border: 1px solid #dcdfe6;
    padding: 2px 4px;
    vertical-align: middle;
  }

  th {
    background: #f5f7fa;
    font-weight: 600;
    color: #606266;
    padding: 6px 4px;
    white-space: nowrap;
  }

  td :deep(.el-input__wrapper),
  td :deep(.el-select__wrapper) {
    box-shadow: none;
    background: transparent;
    padding: 0 6px;
  }

  td :deep(.el-input__wrapper.is-focus),
  td :deep(.el-select__wrapper.is-focused) {
    box-shadow: inset 0 0 0 1px #2563eb;
  }

  tbody tr:hover td {
    background: #fafcff;
  }
}

.idx {
  width: 38px;
  text-align: center;
  color: #909399;
}

.ops {
  width: 62px;
  text-align: center;
}

.table-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 6px;
}

.table-note {
  font-size: 12px;
}

/* 预置清单里尚未判定的行，淡淡标出，提醒逐条处理 */
.row-empty td {
  background: #fffbf0;
}

.cell-fixed {
  background: #fafafa;
}

.fixed-text {
  display: block;
  padding: 3px 6px;
  line-height: 1.5;
  color: #303133;
}

/* 签署栏 */
.sign-table {
  width: 100%;
  table-layout: fixed;
  border-collapse: collapse;

  td {
    border: 1px solid #dcdfe6;
    padding: 6px 8px;
    text-align: center;
    vertical-align: middle;
  }
}

.sign-role {
  background: #f5f7fa;
  font-weight: 600;
  color: #606266;
  padding: 6px;
}

.sign-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.paper-foot {
  display: flex;
  justify-content: space-between;
  border-top: 1px dashed #dcdfe6;
  padding-top: 8px;
  margin-top: 4px;
  font-size: 11px;
  color: #a8abb2;
}
</style>
