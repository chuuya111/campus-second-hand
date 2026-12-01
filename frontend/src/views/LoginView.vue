<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const formRef = ref()
const submitting = ref(false)
const form = reactive({
  username: '',
  password: '',
})

const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
  ],
}

async function handleSubmit() {
  if (submitting.value) {
    return
  }

  // 异步校验开始前即上锁，避免校验期间重复提交
  submitting.value = true
  let loginSucceeded = false

  try {
    if (!formRef.value) {
      return
    }

    const valid = await formRef.value.validate().catch(() => false)

    if (!valid) {
      return
    }

    await authStore.login({
      username: form.username,
      password: form.password,
    })

    loginSucceeded = true
    ElMessage.success('登录成功')
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '登录失败，请稍后重试')
    }
  } finally {
    submitting.value = false
  }

  if (!loginSucceeded) {
    return
  }

  const redirect = route.query.redirect
  const target = typeof redirect === 'string'
    && redirect.startsWith('/')
    && !redirect.startsWith('//')
    ? redirect
    : '/'

  try {
    await router.replace(target)
  } catch {
    // 登录已成功，跳转失败不视为登录接口失败
  }
}
</script>

<template>
  <div class="login-page">
    <el-card class="login-card" shadow="never">
      <div class="login-header">
        <h1>校园二手交易平台</h1>
        <p>请使用已审核通过的账号登录</p>
      </div>

      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-position="top"
        @submit.prevent="handleSubmit"
      >
        <el-form-item label="用户名" prop="username">
          <el-input
            v-model.trim="form.username"
            autocomplete="username"
            placeholder="请输入用户名"
            size="large"
          />
        </el-form-item>

        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            autocomplete="current-password"
            placeholder="请输入密码"
            show-password
            size="large"
          />
        </el-form-item>

        <el-button
          class="login-button"
          type="primary"
          native-type="submit"
          size="large"
          :loading="submitting"
        >
          登录
        </el-button>

        <div class="login-footer">
          <span>还没有账号？</span>
          <el-button link type="primary" @click="router.replace({ name: 'register' })">
            立即注册
          </el-button>
        </div>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.login-page {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  padding: 40px 16px;
}

.login-card {
  width: 100%;
  max-width: 420px;
}

.login-header {
  margin-bottom: 28px;
  text-align: center;
}

.login-header h1 {
  margin: 0 0 12px;
  font-size: 24px;
}

.login-header p {
  margin: 0;
  color: #606266;
}

.login-button {
  width: 100%;
  margin-top: 8px;
}

.login-footer {
  margin-top: 16px;
  text-align: center;
  color: #606266;
}
</style>
