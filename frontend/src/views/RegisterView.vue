<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getCaptcha, register } from '../api/auth'

const router = useRouter()
const formRef = ref()
const submitting = ref(false)
const captchaLoading = ref(false)
const captchaId = ref('')
const captchaImage = ref('')
const form = reactive({
  username: '',
  password: '',
  confirmPassword: '',
  realName: '',
  phone: '',
  email: '',
  city: '',
  gender: '',
  bankAccount: '',
  captchaCode: '',
})

async function loadCaptcha() {
  captchaLoading.value = true

  try {
    const data = await getCaptcha()

    captchaId.value = data?.captchaId || ''
    captchaImage.value = data?.imageBase64 || ''
    form.captchaCode = ''
  } catch {
    captchaId.value = ''
    captchaImage.value = ''
  } finally {
    captchaLoading.value = false
  }
}

onMounted(loadCaptcha)

function validateConfirmPassword(rule, value, callback) {
  if (!value) {
    callback(new Error('请再次输入密码'))
    return
  }

  if (value !== form.password) {
    callback(new Error('两次输入的密码不一致'))
    return
  }

  callback()
}

function validateBankAccount(rule, value, callback) {
  if (!value) {
    callback()
    return
  }

  if (!/^\d{16}$/.test(value)) {
    callback(new Error('银行账号必须为16位数字'))
    return
  }

  callback()
}

const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 50, message: '用户名长度必须为3到50位', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 72, message: '密码长度必须为6到72位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, validator: validateConfirmPassword, trigger: 'blur' },
  ],
  realName: [
    { max: 50, message: '真实姓名不能超过50位', trigger: 'blur' },
  ],
  phone: [
    { max: 20, message: '手机号不能超过20位', trigger: 'blur' },
  ],
  email: [
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' },
    { max: 100, message: '邮箱不能超过100位', trigger: 'blur' },
  ],
  city: [
    { max: 50, message: '城市不能超过50位', trigger: 'blur' },
  ],
  bankAccount: [
    { validator: validateBankAccount, trigger: 'blur' },
  ],
  captchaCode: [
    { required: true, message: '请输入图片验证码', trigger: 'blur' },
    { min: 4, max: 4, message: '图片验证码为4位', trigger: 'blur' },
  ],
}

async function handleSubmit() {
  if (submitting.value) {
    return
  }

  submitting.value = true
  let registered = false

  try {
    if (!formRef.value) {
      return
    }

    const valid = await formRef.value.validate().catch(() => false)

    if (!valid) {
      return
    }

    if (!captchaId.value) {
      ElMessage.warning('验证码已失效，请点击图片刷新')
      await loadCaptcha()
      return
    }

    await register({
      username: form.username.trim(),
      password: form.password,
      realName: form.realName.trim() || null,
      phone: form.phone.trim() || null,
      email: form.email.trim() || null,
      city: form.city.trim() || null,
      gender: form.gender || null,
      bankAccount: form.bankAccount.trim() || null,
      captchaId: captchaId.value,
      captchaCode: form.captchaCode.trim(),
    })

    registered = true
    ElMessage.success('注册成功，请等待管理员审核通过后再登录')
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '注册失败，请稍后重试')
    }

    // 验证码一次性使用，注册失败后必须刷新
    await loadCaptcha()
  } finally {
    submitting.value = false
  }

  if (!registered) {
    return
  }

  try {
    await router.replace({ name: 'login' })
  } catch {
    // 注册已完成，跳转失败不影响注册结果
  }
}
</script>

<template>
  <div class="register-page">
    <el-card class="register-card" shadow="never">
      <div class="register-header">
        <h1>注册新账号</h1>
        <p>注册后需等待管理员审核通过才能登录</p>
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
            placeholder="请输入3到50位用户名"
            size="large"
          />
        </el-form-item>

        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            autocomplete="new-password"
            placeholder="请输入6到72位密码"
            show-password
            size="large"
          />
        </el-form-item>

        <el-form-item label="确认密码" prop="confirmPassword">
          <el-input
            v-model="form.confirmPassword"
            type="password"
            autocomplete="new-password"
            placeholder="请再次输入密码"
            show-password
            size="large"
          />
        </el-form-item>

        <el-form-item label="真实姓名" prop="realName">
          <el-input
            v-model.trim="form.realName"
            placeholder="请输入真实姓名（选填）"
            size="large"
          />
        </el-form-item>

        <el-form-item label="手机号" prop="phone">
          <el-input
            v-model.trim="form.phone"
            placeholder="请输入手机号（选填）"
            size="large"
          />
        </el-form-item>

        <el-form-item label="邮箱" prop="email">
          <el-input
            v-model.trim="form.email"
            placeholder="请输入邮箱（选填）"
            size="large"
          />
        </el-form-item>

        <el-form-item label="所在城市" prop="city">
          <el-input
            v-model.trim="form.city"
            placeholder="请输入所在城市（选填）"
            size="large"
          />
        </el-form-item>

        <el-form-item label="性别" prop="gender">
          <el-select
            v-model="form.gender"
            placeholder="请选择性别（选填）"
            clearable
            size="large"
            style="width: 100%"
          >
            <el-option label="男" value="男" />
            <el-option label="女" value="女" />
            <el-option label="保密" value="保密" />
          </el-select>
        </el-form-item>

        <el-form-item label="银行账号" prop="bankAccount">
          <el-input
            v-model.trim="form.bankAccount"
            maxlength="16"
            placeholder="请输入16位银行账号（选填）"
            size="large"
          />
        </el-form-item>

        <el-form-item label="图片验证码" prop="captchaCode">
          <div class="captcha-row">
            <el-input
              v-model.trim="form.captchaCode"
              maxlength="4"
              placeholder="请输入右侧验证码"
              size="large"
            />
            <div
              class="captcha-image"
              title="看不清？点击刷新"
              @click="loadCaptcha"
            >
              <img
                v-if="captchaImage"
                :src="captchaImage"
                alt="图片验证码"
              />
              <span v-else class="captcha-placeholder">点击获取</span>
            </div>
          </div>
        </el-form-item>

        <el-button
          class="register-button"
          type="primary"
          native-type="submit"
          size="large"
          :loading="submitting"
        >
          注册
        </el-button>

        <div class="register-footer">
          <span>已有账号？</span>
          <el-button link type="primary" @click="router.replace({ name: 'login' })">
            返回登录
          </el-button>
        </div>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.register-page {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  padding: 40px 16px;
}

.register-card {
  width: 100%;
  max-width: 460px;
}

.register-header {
  margin-bottom: 24px;
  text-align: center;
}

.register-header h1 {
  margin: 0 0 12px;
  font-size: 24px;
}

.register-header p {
  margin: 0;
  color: #606266;
}

.register-button {
  width: 100%;
  margin-top: 8px;
}

.captcha-row {
  display: flex;
  gap: 12px;
  width: 100%;
}

.captcha-image {
  display: flex;
  flex: 0 0 120px;
  align-items: center;
  justify-content: center;
  height: 40px;
  overflow: hidden;
  background: #f7f9fc;
  border: 1px solid #dcdfe6;
  border-radius: 4px;
  cursor: pointer;
}

.captcha-image img {
  width: 100%;
  height: 100%;
}

.captcha-placeholder {
  color: #909399;
  font-size: 13px;
}

.register-footer {
  margin-top: 16px;
  text-align: center;
  color: #606266;
}
</style>
