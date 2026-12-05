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

/* -------------------------------- 输入法（IME）保护 --------------------------------
 * 中文输入法用回车确认候选词时，键盘事件会冒泡到外层，被「回车提交表单」的
 * 监听器当成提交动作。这里在捕获阶段拦下组词期间的回车：
 *  - keydown/keyup 同时处理（有的组件监听 keyup.enter）；
 *  - keyCode 229 是组词期间浏览器给的占位码；
 *  - compositionend 后 80ms 内的回车也算同一次按键（keyup 常在组词结束后才到）。
 * 只阻止冒泡、不阻止默认行为，输入法自身的候选词上屏不受影响。
 */
let composing = false
let compositionEndedAt = 0

function onCompositionStart() {
  composing = true
}

function onCompositionEnd() {
  composing = false
  compositionEndedAt = Date.now()
}

function guardCompositionEnter(event: KeyboardEvent) {
  if (event.key !== 'Enter' && event.keyCode !== 229) {
    return
  }
  if (composing || event.isComposing || event.keyCode === 229
    || Date.now() - compositionEndedAt < 80) {
    event.stopPropagation()
  }
}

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
  <div class="form-paper"
       @compositionstart="onCompositionStart"
       @compositionend="onCompositionEnd"
       @keydown.capture="guardCompositionEnter"
       @keyup.capture="guardCompositionEnter">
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
      <el-row v-if="section.type === 'fields'" :gutter="20">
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
                      :class="{ 'is-number': field.type === 'number' }"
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
                  :class="{ 'cell-fixed': column.fixed && isPresetRow(section, index),
                            'is-number': column.type === 'number' }">
                <span v-if="column.fixed && isPresetRow(section, index)" class="fixed-text">
                  {{ row[column.k] }}
                </span>
                <el-select v-else-if="column.type === 'select'" v-model="row[column.k]"
                           :disabled="readonly" clearable filterable placeholder="">
                  <el-option v-for="option in column.options" :key="option" :label="option" :value="option" />
                </el-select>
                <el-date-picker v-else-if="column.type === 'date'" v-model="row[column.k]"
                                type="date" value-format="YYYY-MM-DD" :disabled="readonly" placeholder="" />
                <el-input v-else v-model="row[column.k]" :disabled="readonly"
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
                          placeholder="签字" />
                <el-date-picker v-model="model.sign[`date${index}`]" :disabled="readonly"
                                type="date" value-format="YYYY-MM-DD" placeholder="日期" />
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
  background: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  padding: var(--space-8) var(--space-9) var(--space-6);
  color: var(--color-text-primary);
  font-size: var(--font-size-sm);
  /* el-row 的 gutter 用负外边距实现，会溢出 8px；裁掉而不是让整页横向滚动 */
  overflow-x: clip;
}

/* 表单里的控件统一 13px，和标签、正文同一档；控件高度仍是 32px */
.form-paper :deep(.el-input__inner),
.form-paper :deep(.el-select__selected-item) {
  font-size: var(--font-size-sm);
}

.paper-head {
  border-bottom: 2px solid var(--color-text-primary);
  padding-bottom: var(--space-4);
  margin-bottom: var(--space-6);
}

.company {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  letter-spacing: 1px;
}

.paper-title {
  margin: var(--space-3) 0 var(--space-2);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  text-align: center;
  letter-spacing: 2px;
  line-height: var(--line-height-tight);
}

.meta {
  display: flex;
  justify-content: center;
  gap: var(--space-7);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  flex-wrap: wrap;
}

.purpose {
  margin-top: var(--space-4);
  padding: var(--space-4) var(--space-5);
  background: var(--color-bg-subtle);
  border-left: 3px solid var(--color-action-primary);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-relaxed);
  color: var(--color-text-secondary);
}

.module-link {
  margin-top: var(--space-4);
  display: flex;
  align-items: center;
  gap: var(--space-5);
  flex-wrap: wrap;
}

/* 分区间留白 24px，字段行之间的 12px 由 .field 负责 */
.paper-section {
  margin-bottom: var(--space-8);
}

.section-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-semibold);
  margin: 0 0 var(--space-3);
  padding-left: var(--space-4);
  border-left: 3px solid var(--color-text-primary);
  display: flex;
  align-items: center;
  gap: var(--space-4);
  line-height: var(--line-height-snug);

  &.is-missing {
    border-left-color: var(--color-status-danger);
    color: var(--color-status-danger);
  }
}

.miss-tip {
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-regular);
  color: var(--color-status-danger);
}

.section-hint {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  line-height: var(--line-height-normal);
}

/* 字段纵向间距 12px，标签 13px / 500，控件 32px（Element Plus 默认档） */
.field {
  margin-bottom: var(--space-5);
  min-width: 0;

  &.is-missing .field-label {
    color: var(--color-status-danger);
  }
}

.field-label {
  display: block;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
  margin-bottom: var(--space-1);
  line-height: var(--line-height-snug);
}

.req {
  color: var(--color-status-danger);
  margin-right: 2px;
}

.field-hint {
  font-size: var(--font-size-2xs);
  color: var(--color-text-placeholder);
  margin-top: 2px;
  line-height: var(--line-height-normal);
}

/* 数值字段：等宽数字，右对齐后小数点成列 */
.is-number :deep(.el-input__inner) {
  font-variant-numeric: tabular-nums;
  text-align: right;
}

/* 表格：模拟纸质表单的实线网格 */
.table-wrap {
  overflow-x: auto;
}

.form-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--font-size-xs);
  font-variant-numeric: tabular-nums;

  th,
  td {
    border: 1px solid var(--color-border);
    padding: 2px var(--space-2);
    vertical-align: middle;
  }

  th {
    background: var(--color-bg-subtle);
    font-weight: var(--font-weight-semibold);
    color: var(--color-text-secondary);
    padding: var(--space-3) var(--space-2);
    white-space: nowrap;
  }

  td :deep(.el-input__wrapper),
  td :deep(.el-select__wrapper) {
    box-shadow: none;
    background: transparent;
    padding: 0 var(--space-3);
  }

  td :deep(.el-input__wrapper.is-focus),
  td :deep(.el-select__wrapper.is-focused) {
    box-shadow: inset 0 0 0 1px var(--color-border-focus);
  }

  tbody tr:hover td {
    background: var(--color-bg-subtle);
  }
}

.idx {
  width: 38px;
  text-align: center;
  color: var(--color-text-tertiary);
  font-variant-numeric: tabular-nums;
}

.ops {
  width: 62px;
  text-align: center;
}

.table-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-5);
  margin-top: var(--space-3);
}

.table-note {
  font-size: var(--font-size-xs);
}

/* 预置清单里尚未判定的行，淡淡标出，提醒逐条处理 */
.row-empty td {
  background: var(--color-status-warning-soft);
}

.cell-fixed {
  background: var(--color-bg-subtle);
}

.fixed-text {
  display: block;
  padding: var(--space-1) var(--space-3);
  line-height: var(--line-height-normal);
  color: var(--color-text-primary);
}

/* 签署栏 */
.sign-table {
  width: 100%;
  table-layout: fixed;
  border-collapse: collapse;

  td {
    border: 1px solid var(--color-border);
    padding: var(--space-3) var(--space-4);
    text-align: center;
    vertical-align: middle;
  }
}

.sign-role {
  background: var(--color-bg-subtle);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-secondary);
  padding: var(--space-3);
}

.sign-cell {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.paper-foot {
  display: flex;
  justify-content: space-between;
  gap: var(--space-4);
  flex-wrap: wrap;
  border-top: 1px dashed var(--color-border);
  padding-top: var(--space-4);
  margin-top: var(--space-2);
  font-size: var(--font-size-2xs);
  color: var(--color-text-placeholder);
  font-variant-numeric: tabular-nums;
}
</style>
