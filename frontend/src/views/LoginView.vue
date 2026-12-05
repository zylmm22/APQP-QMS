<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const form = reactive({ username: 'admin', password: '' })
const loading = ref(false)
const appVersion = import.meta.env.VITE_APP_VERSION

async function submit() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    await userStore.login(form.username, form.password)
    if (userStore.mustChangePassword) {
      await router.replace('/change-password')
      return
    }
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/dashboard'
    await router.replace(redirect)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <!-- 左：品牌与能力说明，右：登录卡片 -->
    <div class="login-brand">
      <div class="logo">
        <span class="logo-mark">APQP</span>
        <span class="logo-divider" />
        <span class="logo-sub">质量管理系统</span>
      </div>
      <h1 class="brand-headline">先期产品质量策划<br />五大工具一体化</h1>
      <p class="brand-desc">
        APQP 五阶段门径、FMEA 七步法、控制计划、SPC、MSA 与 PPAP，
        共用同一套产品与过程数据，交付物按 AIAG 手册样式归档。
      </p>
      <ul class="brand-list">
        <li><span class="dot" />五阶段门径卡点，必选交付物未批准无法推进</li>
        <li><span class="dot" />PFMEA → 控制计划 → SPC 监控项一路贯穿</li>
        <li><span class="dot" />Word / Excel 导出与 A4 打印归档</li>
      </ul>
      <div class="brand-foot">v{{ appVersion }} · AIAG APQP / FMEA / MSA / SPC / PPAP</div>
    </div>

    <div class="login-panel">
      <div class="login-card">
        <div class="login-head">
          <h2 class="login-title">登录</h2>
          <p class="login-sub">使用企业账号进入质量管理系统</p>
        </div>
        <el-form label-position="top" @submit.prevent="submit">
          <el-form-item label="用户名">
            <el-input v-model="form.username" size="large" placeholder="请输入用户名" autofocus />
          </el-form-item>
          <el-form-item label="密码">
            <el-input v-model="form.password" type="password" size="large" show-password
                      placeholder="请输入密码" @keyup.enter="submit" />
          </el-form-item>
          <el-button type="primary" size="large" class="login-btn" :loading="loading" @click="submit">
            登录
          </el-button>
        </el-form>
        <p class="login-tip">初始账号 admin / Admin@123，登录后请立即修改密码。</p>
      </div>
    </div>
  </div>
</template>

<style scoped lang="scss">
.login-page {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(420px, 0.9fr);
  height: 100%;
  background: var(--apqp-sidebar);
}

/* ---------------------------------------------------------- 品牌侧 */

.login-brand {
  display: flex;
  flex-direction: column;
  justify-content: center;
  padding: 64px clamp(40px, 6vw, 88px);
  background:
    radial-gradient(circle at 15% 20%, rgba(37, 99, 235, 0.28) 0%, transparent 55%),
    radial-gradient(circle at 85% 80%, rgba(37, 99, 235, 0.14) 0%, transparent 50%),
    var(--apqp-sidebar);
  color: #fff;
}

.logo {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 48px;
}

.logo-mark {
  font-size: 22px;
  font-weight: 700;
  letter-spacing: 4px;
}

.logo-divider {
  width: 1px;
  height: 18px;
  background: rgba(255, 255, 255, 0.24);
}

.logo-sub {
  font-size: 13px;
  color: rgba(255, 255, 255, 0.66);
}

.brand-headline {
  margin: 0;
  font-size: clamp(28px, 3vw, 38px);
  font-weight: 700;
  line-height: 1.35;
  letter-spacing: 0.5px;
}

.brand-desc {
  max-width: 460px;
  margin: 20px 0 0;
  font-size: 14px;
  line-height: 1.8;
  color: rgba(255, 255, 255, 0.62);
}

.brand-list {
  margin: 32px 0 0;
  padding: 0;
  list-style: none;
}

.brand-list li {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 0;
  font-size: 13px;
  color: rgba(255, 255, 255, 0.78);
}

.dot {
  flex: none;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #3b82f6;
}

.brand-foot {
  margin-top: 56px;
  font-size: 11px;
  letter-spacing: 0.4px;
  color: rgba(255, 255, 255, 0.38);
}

/* ---------------------------------------------------------- 登录卡片 */

.login-panel {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px;
  background: var(--apqp-bg);
}

.login-card {
  width: 100%;
  max-width: 380px;
  padding: 36px 32px 28px;
  background: var(--apqp-card);
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius-lg);
  box-shadow: 0 12px 40px rgba(15, 23, 42, 0.10);
}

.login-head {
  margin-bottom: 24px;
}

.login-title {
  margin: 0;
  font-size: 22px;
  font-weight: 600;
}

.login-sub {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--apqp-text-muted);
}

.login-btn {
  width: 100%;
  margin-top: 4px;
}

.login-tip {
  margin: 18px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--apqp-text-muted);
  text-align: center;
}

@media (max-width: 980px) {
  .login-page {
    grid-template-columns: 1fr;
  }

  .login-brand {
    display: none;
  }
}
</style>
