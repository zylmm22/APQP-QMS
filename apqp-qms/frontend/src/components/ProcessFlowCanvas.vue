<script setup lang="ts">
/**
 * 已下线组件占位。
 *
 * <p>Phase 1 联调页下线后本组件没有任何页面引用，实际 PFD 画布使用 PfdDesigner（AntV X6）。
 * 删除源文件在本环境中被权限策略拦截，因此保留一个空组件占位，
 * 后续在版本库中直接删除本文件即可。</p>
 */
</script>

<template>
  <div class="flow-canvas-retired">旧流程画布已下线（无页面引用）</div>
</template>

<style scoped>
.flow-canvas-retired {
  padding: 12px;
  color: var(--apqp-text-secondary);
  font-size: var(--apqp-font-xs);
}
</style>
