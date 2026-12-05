<script setup lang="ts"></script>

<template>
  <!-- 顶层只做进入淡入：登录 ↔ 布局不位移整个应用骨架，也不留离场空白帧 -->
  <router-view v-slot="{ Component }">
    <transition name="route-fade" mode="out-in">
      <component :is="Component" />
    </transition>
  </router-view>
</template>
