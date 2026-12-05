<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api/system'
import { useUserStore } from '@/stores/user'

const router = useRouter()
const userStore = useUserStore()
const saving = ref(false)
const form = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

async function submit() {
  if (!form.oldPassword || !form.newPassword) {
    ElMessage.warning('请填写原密码和新密码')
    return
  }
  if (form.newPassword.length < 8) {
    ElMessage.warning('新密码长度不能少于 8 位')
    return
  }
  if (form.newPassword !== form.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  saving.value = true
  try {
    await authApi.changePassword(form.oldPassword, form.newPassword)
    ElMessage.success('密码已修改，请使用新密码重新登录')
    userStore.clearSession()
    await router.replace('/login')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="change-page">
    <div class="change-card">
      <h1>修改初始密码</h1>
      <p class="change-hint">首次登录或密码被管理员重置后，必须先设置新密码才能进入系统。</p>
      <el-form label-position="top" @submit.prevent="submit">
        <el-form-item label="原密码">
          <el-input v-model="form.oldPassword" type="password" show-password size="large"
                    placeholder="请输入当前密码" @keyup.enter="submit" />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="form.newPassword" type="password" show-password size="large"
                    placeholder="至少 8 位" @keyup.enter="submit" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="form.confirmPassword" type="password" show-password size="large"
                    placeholder="再次输入新密码" @keyup.enter="submit" />
        </el-form-item>
        <el-button type="primary" size="large" class="change-btn" :loading="saving" @click="submit">
          保存并重新登录
        </el-button>
      </el-form>
    </div>
  </div>
</template>

<style scoped>
.change-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f4f7fb;
  padding: 24px;
}

.change-card {
  width: 420px;
  max-width: 100%;
  background: #fff;
  border-radius: 12px;
  padding: 32px;
  box-shadow: 0 12px 32px rgba(15, 23, 42, 0.08);
}

.change-card h1 {
  margin: 0 0 8px;
  font-size: 22px;
}

.change-hint {
  margin: 0 0 20px;
  color: #64748b;
  font-size: 13px;
  line-height: 1.6;
}

.change-btn {
  width: 100%;
}
</style>
