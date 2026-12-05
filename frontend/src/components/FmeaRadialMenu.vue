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
              class="hotbox-action" :class="{ disabled: !enabled(item.action) }"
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
  background: rgba(15, 23, 42, 0.025);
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
  border: 26px solid rgba(120, 120, 120, 0.55);
  border-radius: 50%;
  box-shadow: 0 10px 28px rgba(15, 23, 42, 0.08);
  pointer-events: none;
}

.hotbox-center,
.hotbox-action,
.hotbox-pill {
  position: absolute;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid rgba(148, 163, 184, 0.24);
  font-family: inherit;
  color: #222;
  background: rgba(255, 255, 255, 0.98);
  box-shadow: 0 3px 10px rgba(0, 0, 0, 0.12);
  cursor: pointer;
  transition: color 120ms ease, background 120ms ease, transform 120ms ease;

  span {
    font-size: 13px;
    font-weight: 600;
    line-height: 1.1;
  }

  small {
    color: #888;
    font-size: 10px;
    line-height: 1.1;
  }

  &:not(.disabled):hover {
    border-color: transparent;
    color: #fff;
    background: #d97875;

    small {
      color: rgba(255, 255, 255, 0.84);
    }
  }

  &.disabled {
    color: #bdbdbd;
    background: rgba(255, 255, 255, 0.78);
    box-shadow: none;
    cursor: not-allowed;

    small {
      color: #cfcfcf;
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
  color: #fff;
  background: #d65b57;
  transform: translate(-50%, -50%);

  small {
    color: rgba(255, 255, 255, 0.82);
  }

  &.disabled {
    color: #e2e8f0;
    background: #a7b1bd;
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

.hotbox-pill {
  top: 177px;
  min-width: 124px;
  height: 38px;
  flex-direction: row;
  gap: 7px;
  padding: 0 14px;
  border-radius: 19px;
  transform: translate(-50%, -50%);

  &.function-network {
    left: -68px;
  }

  &.failure-network {
    left: 68px;
  }
}
</style>
