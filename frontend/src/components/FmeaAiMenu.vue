<script setup lang="ts">
import type { FmeaAiLayer } from '@/api/fmea'
import type { FmeaAiMenuItem } from '@/utils/fmeaAiMenu'

defineProps<{
  items: FmeaAiMenuItem[]
  hint: string | null
  busy: boolean
}>()

const emit = defineEmits<{
  generate: [layer: FmeaAiLayer]
  close: []
}>()

function run(item: FmeaAiMenuItem) {
  if (!item.enabled) return
  emit('generate', item.layer)
}
</script>

<template>
  <div class="ai-menu" role="menu" aria-label="AI 辅助生成"
       @pointerdown.stop @wheel.stop @contextmenu.prevent>
    <header class="ai-menu-head">
      <span>{{ hint ?? 'AI 辅助生成' }}</span>
      <button type="button" class="ai-menu-close" title="关闭（Esc）" @click="emit('close')">×</button>
    </header>

    <div class="ai-menu-list">
      <button v-for="item in items" :key="item.layer" type="button" class="ai-menu-item"
              :class="{ 'is-disabled': !item.enabled || busy }"
              :disabled="!item.enabled || busy"
              :title="item.reason ?? item.label"
              role="menuitem"
              @click="run(item)">
        <span class="ai-badge">AI</span>
        <span class="ai-menu-label">{{ item.label }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped lang="scss">
.ai-menu {
  position: absolute;
  z-index: 32;
  width: 168px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-md);
}

.ai-menu-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  min-height: 30px;
  padding: var(--space-1) var(--space-3);
  border-bottom: 1px solid var(--color-border-subtle);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-2xs);
  line-height: 1.3;
}

.ai-menu-close {
  width: 18px;
  height: 18px;
  flex: none;
  border: 0;
  border-radius: var(--radius-sm);
  color: var(--color-text-tertiary);
  background: transparent;
  font-size: var(--font-size-sm);
  line-height: 1;
  cursor: pointer;

  &:hover {
    color: var(--color-text-primary);
    background: var(--color-bg-subtle);
  }
}

.ai-menu-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: var(--space-1);
}

.ai-menu-item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  min-height: 32px;
  padding: 0 var(--space-2);
  border: 0;
  border-radius: var(--radius-sm);
  color: var(--color-text-secondary);
  background: transparent;
  font-family: inherit;
  font-size: var(--font-size-sm);
  text-align: left;
  cursor: pointer;
  transition: color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);

  &:not(:disabled):hover {
    color: var(--color-text-primary);
    background: var(--color-bg-subtle);
  }

  &:not(:disabled):focus-visible {
    outline: 2px solid var(--color-border-focus);
    outline-offset: -2px;
  }

  &.is-disabled {
    color: var(--color-text-disabled);
    cursor: not-allowed;
  }

  &.is-disabled .ai-badge {
    color: var(--color-text-disabled);
    background: var(--color-bg-subtle);
  }
}

.ai-badge {
  display: grid;
  place-items: center;
  width: 22px;
  height: 16px;
  flex: none;
  border-radius: var(--radius-xs);
  color: var(--color-action-primary-text);
  background: var(--color-action-primary-soft);
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-bold);
  line-height: 1;
}

.ai-menu-label {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
