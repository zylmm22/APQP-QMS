<script setup lang="ts">
import { computed } from 'vue'
import {
  RADIAL_ACTIONS,
  isRadialActionEnabled,
  type FmeaRadialNodeKind,
  type RadialAction,
} from '@/utils/fmeaRadial'

const props = defineProps<{
  x: number
  y: number
  nodeKind: FmeaRadialNodeKind
  isRoot: boolean
  hasChildren: boolean
  readonly: boolean
}>()

const emit = defineEmits<{
  close: []
  action: [action: RadialAction]
}>()

const permission = computed(() => ({
  isRoot: props.isRoot,
  hasChildren: props.hasChildren,
  readonly: props.readonly,
}))

function enabled(action: RadialAction): boolean {
  return isRadialActionEnabled(action, props.nodeKind, permission.value)
}

function actionStyle(angle: number) {
  const radius = 132
  const radians = (angle - 90) * Math.PI / 180
  return {
    transform: `translate(calc(-50% + ${Math.cos(radians) * radius}px), calc(-50% + ${Math.sin(radians) * radius}px))`,
  }
}

function run(action: RadialAction) {
  if (!enabled(action)) return
  emit('action', action)
}
</script>

<template>
  <div class="radial-layer" @pointerdown.self="emit('close')"
       @wheel.prevent.stop="emit('close')" @contextmenu.prevent="emit('close')">
    <div class="radial-hotbox" :style="{ left: `${x}px`, top: `${y}px` }" role="menu"
         aria-label="FMEA 节点快捷菜单">
      <div class="hotbox-ring" />

      <button type="button" class="hotbox-center" :class="{ disabled: !enabled('edit') }"
              :disabled="!enabled('edit')" @click="run('edit')">
        <span>编辑</span>
        <small>F2</small>
      </button>

      <button v-for="item in RADIAL_ACTIONS" :key="item.action" type="button"
              class="hotbox-action"
              :class="{ disabled: !enabled(item.action), 'is-danger': item.action === 'delete' }"
              :disabled="!enabled(item.action)" :style="actionStyle(item.angle)"
              @click="run(item.action)">
        <span>{{ item.label }}</span>
        <small>{{ item.shortcut }}</small>
      </button>

      <button type="button" class="hotbox-pill function-network"
              :class="{ disabled: !enabled('function-network') }"
              :disabled="!enabled('function-network')" @click="run('function-network')">
        <span>功能网</span>
        <small>Alt+Q</small>
      </button>
      <button type="button" class="hotbox-pill ai-assist"
              :class="{ disabled: !enabled('ai-assist') }"
              :disabled="!enabled('ai-assist')" @click="run('ai-assist')">
        <span>AI 识别</span>
        <small>Alt+I</small>
      </button>
      <button type="button" class="hotbox-pill failure-network"
              :class="{ disabled: !enabled('failure-network') }"
              :disabled="!enabled('failure-network')" @click="run('failure-network')">
        <span>失效网</span>
        <small>Alt+W</small>
      </button>
    </div>
  </div>
</template>

<style scoped lang="scss">
.radial-layer {
  position: absolute;
  inset: 0;
  z-index: 30;
  background: var(--color-overlay-subtle);
}

.radial-hotbox {
  position: absolute;
  width: 0;
  height: 0;
}

.hotbox-ring {
  position: absolute;
  top: -154px;
  left: -154px;
  width: 308px;
  height: 308px;
  border: 26px solid var(--color-border-strong);
  border-radius: 50%;
  opacity: 0.55;
  box-shadow: var(--shadow-lg);
  pointer-events: none;
}

.hotbox-center,
.hotbox-action,
.hotbox-pill {
  position: absolute;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--color-border);
  font-family: inherit;
  color: var(--color-text-primary);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-md);
  cursor: pointer;
  transition: color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    transform var(--duration-fast) var(--ease-standard);

  span {
    font-size: var(--font-size-sm);
    font-weight: var(--font-weight-semibold);
    line-height: 1.1;
  }

  small {
    color: var(--color-text-tertiary);
    font-size: var(--font-size-2xs);
    font-family: var(--font-family-mono);
    line-height: 1.1;
  }

  &:not(.disabled):hover {
    border-color: var(--color-action-primary);
    color: var(--color-text-inverse);
    background: var(--color-action-primary);

    small {
      color: var(--color-text-inverse);
      opacity: 0.84;
    }
  }

  &:not(.disabled):focus-visible {
    outline: 2px solid var(--color-border-focus);
    outline-offset: 2px;
  }

  &.disabled {
    color: var(--color-text-disabled);
    background: var(--color-bg-subtle);
    box-shadow: none;
    cursor: not-allowed;

    small {
      color: var(--color-text-disabled);
    }
  }
}

.hotbox-center {
  top: 0;
  left: 0;
  width: 68px;
  height: 68px;
  flex-direction: column;
  gap: 2px;
  border: 0;
  border-radius: 50%;
  color: var(--color-text-inverse);
  background: var(--color-action-primary);
  /* 外圈按钮都用 translate(-50%, -50%) 以 hotbox 原点为圆心，
     中心按钮漏了这一步，左上角贴着原点，圆心就偏到了右下方。 */
  transform: translate(-50%, -50%);

  small {
    color: var(--color-text-inverse);
    opacity: 0.82;
  }

  &.disabled {
    color: var(--color-text-disabled);
    background: var(--color-bg-muted);

    small {
      color: var(--color-text-disabled);
    }
  }
}

.hotbox-action {
  top: 0;
  left: 0;
  width: 60px;
  height: 60px;
  flex-direction: column;
  gap: 2px;
  border-radius: 50%;
}

/* 只有「删除」是破坏性操作，才用危险色；其余动作统一主色，避免整圈红灯 */
.hotbox-action.is-danger:not(.disabled) {
  color: var(--color-status-danger);

  small {
    color: var(--color-status-danger);
    opacity: 0.75;
  }

  &:hover {
    border-color: var(--color-status-danger);
    background: var(--color-status-danger);

    small {
      color: var(--color-text-inverse);
      opacity: 0.84;
    }
  }
}

.hotbox-pill {
  top: 177px;
  min-width: 124px;
  height: var(--control-height);
  flex-direction: row;
  gap: var(--space-3);
  padding: 0 var(--space-5);
  border-radius: var(--radius-xl);
  transform: translate(-50%, -50%);

  &.function-network {
    left: -138px;
  }

  &.ai-assist {
    left: 0;
  }

  &.failure-network {
    left: 138px;
  }
}
</style>
