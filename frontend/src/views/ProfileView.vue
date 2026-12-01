<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import { changeMyPassword } from '../api/user'
import { fetchReceivedReviews } from '../api/review'
import { formatDateTime } from '../utils/order'

const router = useRouter()
const authStore = useAuthStore()

const loading = ref(false)
const saving = ref(false)
const passwordSaving = ref(false)
const passwordVisible = ref(false)
const profileFormRef = ref()
const passwordFormRef = ref()

const REVIEW_PAGE_SIZE = 5
const receivedLoading = ref(false)
const receivedData = ref(null)
const receivedPage = ref(1)

const receivedList = computed(
  () => (Array.isArray(receivedData.value?.list) ? receivedData.value.list : [])
)
const receivedSummary = computed(() => receivedData.value?.summary || null)

function formatRate(value) {
  const number = Number(value)

  return Number.isFinite(number) ? number.toFixed(2) : '0.00'
}

async function loadReceivedReviews() {
  receivedLoading.value = true

  try {
    receivedData.value = await fetchReceivedReviews({
      reviewType: 'MERCHANT_TO_BUYER',
      page: receivedPage.value,
      size: REVIEW_PAGE_SIZE,
    })
  } catch {
    receivedData.value = null
  } finally {
    receivedLoading.value = false
  }
}

function handleReceivedPageChange(nextPage) {
  receivedPage.value = nextPage
  loadReceivedReviews()
}

const profileForm = reactive({
  realName: '',
  phone: '',
  email: '',
  avatar: '',
  city: '',
  gender: '',
  bankAccount: '',
})

const passwordForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
})

const roleLabels = {
  USER: '普通用户',
  MERCHANT: '商家',
  ADMIN: '管理员',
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

function validatePhone(rule, value, callback) {
  if (!value) {
    callback()
    return
  }

  if (!/^1[3-9]\d{9}$/.test(value)) {
    callback(new Error('手机号格式不正确'))
    return
  }

  callback()
}

function validateConfirmPassword(rule, value, callback) {
  if (!value) {
    callback(new Error('请再次输入新密码'))
    return
  }

  if (value !== passwordForm.newPassword) {
    callback(new Error('两次输入的密码不一致'))
    return
  }

  callback()
}

const profileRules = {
  realName: [
    { max: 50, message: '真实姓名不能超过50位', trigger: 'blur' },
  ],
  phone: [
    { validator: validatePhone, trigger: 'blur' },
  ],
  email: [
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' },
    { max: 100, message: '邮箱不能超过100位', trigger: 'blur' },
  ],
  avatar: [
    { max: 500, message: '头像地址不能超过500位', trigger: 'blur' },
  ],
  city: [
    { max: 50, message: '城市不能超过50位', trigger: 'blur' },
  ],
  bankAccount: [
    { validator: validateBankAccount, trigger: 'blur' },
  ],
}

const passwordRules = {
  oldPassword: [
    { required: true, message: '请输入原密码', trigger: 'blur' },
  ],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 72, message: '密码长度必须为6到72位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, validator: validateConfirmPassword, trigger: 'blur' },
  ],
}

function fillProfileForm() {
  const user = authStore.userInfo || {}

  profileForm.realName = user.realName || ''
  profileForm.phone = user.phone || ''
  profileForm.email = user.email || ''
  profileForm.avatar = user.avatar || ''
  profileForm.city = user.city || ''
  profileForm.gender = user.gender || ''
  profileForm.bankAccount = user.bankAccount || ''
}

onMounted(async () => {
  fillProfileForm()
  loading.value = true

  try {
    await authStore.fetchCurrentUser()
    fillProfileForm()
  } catch {
    // 401 已由 Axios 拦截器统一处理，其余错误已提示
  } finally {
    loading.value = false
  }
})

onMounted(loadReceivedReviews)

async function handleSaveProfile() {
  if (saving.value) {
    return
  }

  saving.value = true

  try {
    if (!profileFormRef.value) {
      return
    }

    const valid = await profileFormRef.value.validate().catch(() => false)

    if (!valid) {
      return
    }

    const payload = {}

    if (profileForm.realName.trim()) {
      payload.realName = profileForm.realName.trim()
    }

    if (profileForm.phone.trim()) {
      payload.phone = profileForm.phone.trim()
    }

    if (profileForm.email.trim()) {
      payload.email = profileForm.email.trim()
    }

    if (profileForm.avatar.trim()) {
      payload.avatar = profileForm.avatar.trim()
    }

    if (profileForm.city.trim()) {
      payload.city = profileForm.city.trim()
    }

    if (profileForm.gender) {
      payload.gender = profileForm.gender
    }

    if (profileForm.bankAccount.trim()) {
      payload.bankAccount = profileForm.bankAccount.trim()
    }

    await authStore.updateProfile(payload)
    fillProfileForm()
    ElMessage.success('资料修改成功')
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '资料修改失败，请稍后重试')
    }
  } finally {
    saving.value = false
  }
}

function openPasswordDialog() {
  passwordForm.oldPassword = ''
  passwordForm.newPassword = ''
  passwordForm.confirmPassword = ''
  passwordVisible.value = true
}

async function handleChangePassword() {
  if (passwordSaving.value) {
    return
  }

  passwordSaving.value = true

  try {
    if (!passwordFormRef.value) {
      return
    }

    const valid = await passwordFormRef.value.validate().catch(() => false)

    if (!valid) {
      return
    }

    const body = await changeMyPassword({
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword,
    })

    ElMessage.success(body?.message || '密码修改成功')
    passwordVisible.value = false
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '密码修改失败，请稍后重试')
    }
  } finally {
    passwordSaving.value = false
  }
}

async function handleLogout() {
  authStore.logout()
  ElMessage.success('已退出登录')

  try {
    await router.replace({ name: 'login' })
  } catch {
    // 状态已清理，跳转失败不影响退出结果
  }
}
</script>

<template>
  <div class="profile-page">
    <el-card class="profile-card" shadow="never" v-loading="loading">
      <div class="profile-header">
        <div>
          <h1>个人资料</h1>
          <p>用户名：{{ authStore.userInfo?.username || '-' }}</p>
        </div>
        <el-tag type="success">
          {{ roleLabels[authStore.userInfo?.role] || authStore.userInfo?.role || '-' }}
        </el-tag>
      </div>

      <el-descriptions :column="1" border>
        <el-descriptions-item label="真实姓名">
          {{ authStore.userInfo?.realName || '未填写' }}
        </el-descriptions-item>
        <el-descriptions-item label="手机号">
          {{ authStore.userInfo?.phone || '未填写' }}
        </el-descriptions-item>
        <el-descriptions-item label="邮箱">
          {{ authStore.userInfo?.email || '未填写' }}
        </el-descriptions-item>
        <el-descriptions-item label="头像地址">
          {{ authStore.userInfo?.avatar || '未填写' }}
        </el-descriptions-item>
        <el-descriptions-item label="所在城市">
          {{ authStore.userInfo?.city || '未填写' }}
        </el-descriptions-item>
        <el-descriptions-item label="性别">
          {{ authStore.userInfo?.gender || '未填写' }}
        </el-descriptions-item>
        <el-descriptions-item label="银行账号">
          {{ authStore.userInfo?.bankAccount || '未填写' }}
        </el-descriptions-item>
      </el-descriptions>

      <el-divider content-position="left">修改资料</el-divider>

      <el-form
        ref="profileFormRef"
        :model="profileForm"
        :rules="profileRules"
        label-position="top"
        @submit.prevent="handleSaveProfile"
      >
        <el-form-item label="真实姓名" prop="realName">
          <el-input v-model.trim="profileForm.realName" placeholder="请输入真实姓名" />
        </el-form-item>

        <el-form-item label="手机号" prop="phone">
          <el-input v-model.trim="profileForm.phone" placeholder="请输入手机号" />
        </el-form-item>

        <el-form-item label="邮箱" prop="email">
          <el-input v-model.trim="profileForm.email" placeholder="请输入邮箱" />
        </el-form-item>

        <el-form-item label="头像地址" prop="avatar">
          <el-input v-model.trim="profileForm.avatar" placeholder="请输入头像图片地址" />
        </el-form-item>

        <el-form-item label="所在城市" prop="city">
          <el-input v-model.trim="profileForm.city" placeholder="请输入所在城市" />
        </el-form-item>

        <el-form-item label="性别" prop="gender">
          <el-select
            v-model="profileForm.gender"
            placeholder="请选择性别"
            clearable
            style="width: 100%"
          >
            <el-option label="男" value="男" />
            <el-option label="女" value="女" />
            <el-option label="保密" value="保密" />
          </el-select>
        </el-form-item>

        <el-form-item label="银行账号" prop="bankAccount">
          <el-input
            v-model.trim="profileForm.bankAccount"
            maxlength="16"
            placeholder="请输入16位银行账号"
          />
        </el-form-item>

        <div class="profile-actions">
          <el-button type="primary" native-type="submit" :loading="saving">
            保存资料
          </el-button>
          <el-button @click="router.push({ name: 'wallet' })">我的钱包</el-button>
          <el-button @click="router.push({ name: 'points' })">我的积分</el-button>
          <el-button @click="openPasswordDialog">修改密码</el-button>
          <el-button type="danger" plain @click="handleLogout">退出登录</el-button>
          <el-button link type="primary" @click="router.push({ name: 'home' })">
            返回首页
          </el-button>
        </div>
      </el-form>
    </el-card>

    <el-card class="profile-card" shadow="never">
      <div class="profile-header">
        <div>
          <h1>我收到的评价</h1>
          <p>展示商家在真实交易完成后对我的评价</p>
        </div>
        <el-tag type="success">
          买家好评率 {{ formatRate(receivedSummary?.positiveRate) }}%
        </el-tag>
      </div>

      <div class="review-summary">
        <div class="summary-item">
          <span class="summary-label">买家好评率</span>
          <span class="summary-value">{{ formatRate(receivedSummary?.positiveRate) }}%</span>
          <span class="summary-tip">有效评价中 4 星及以上占比</span>
        </div>
        <div class="summary-item">
          <span class="summary-label">星级均值</span>
          <span class="summary-value">{{ formatRate(receivedSummary?.averageRating) }}</span>
          <span class="summary-tip">与好评率口径不同</span>
        </div>
        <div class="summary-item">
          <span class="summary-label">有效评价</span>
          <span class="summary-value">{{ receivedSummary?.validReviewCount ?? 0 }}</span>
          <span class="summary-tip">共 {{ receivedSummary?.reviewCount ?? 0 }} 条</span>
        </div>
      </div>

      <el-empty
        v-if="!receivedLoading && receivedList.length === 0"
        description="暂未收到商家评价"
      />

      <div v-else class="review-list" v-loading="receivedLoading">
        <div v-for="review in receivedList" :key="review.id" class="review-item">
          <div class="review-head">
            <span class="review-user">{{ review.reviewerName || '商家' }}</span>
            <el-tag size="small" type="info">{{ review.shopName || '商家' }}</el-tag>
            <el-rate :model-value="review.rating" disabled size="small" />
            <span class="review-time">{{ formatDateTime(review.createdAt) }}</span>
          </div>
          <div class="review-product">商品：{{ review.productName || '-' }}</div>
          <p class="review-content">{{ review.content || '商家未填写评价内容' }}</p>
        </div>
      </div>

      <el-pagination
        v-if="Number(receivedData?.total ?? 0) > REVIEW_PAGE_SIZE"
        class="review-pagination"
        background
        layout="total, prev, pager, next"
        :total="Number(receivedData?.total ?? 0)"
        :page-size="REVIEW_PAGE_SIZE"
        :current-page="receivedPage"
        :disabled="receivedLoading"
        @current-change="handleReceivedPageChange"
      />
    </el-card>

    <el-dialog v-model="passwordVisible" title="修改密码" width="420px">
      <el-form
        ref="passwordFormRef"
        :model="passwordForm"
        :rules="passwordRules"
        label-position="top"
        @submit.prevent="handleChangePassword"
      >
        <el-form-item label="原密码" prop="oldPassword">
          <el-input
            v-model="passwordForm.oldPassword"
            type="password"
            autocomplete="current-password"
            placeholder="请输入原密码"
            show-password
          />
        </el-form-item>

        <el-form-item label="新密码" prop="newPassword">
          <el-input
            v-model="passwordForm.newPassword"
            type="password"
            autocomplete="new-password"
            placeholder="请输入6到72位新密码"
            show-password
          />
        </el-form-item>

        <el-form-item label="确认新密码" prop="confirmPassword">
          <el-input
            v-model="passwordForm.confirmPassword"
            type="password"
            autocomplete="new-password"
            placeholder="请再次输入新密码"
            show-password
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="passwordVisible = false">取消</el-button>
        <el-button type="primary" :loading="passwordSaving" @click="handleChangePassword">
          确认修改
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.profile-page {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  min-height: 100%;
  padding: 32px 16px;
}

.profile-card {
  width: 100%;
  max-width: 640px;
}

.profile-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}

.profile-header h1 {
  margin: 0 0 8px;
  font-size: 22px;
}

.profile-header p {
  margin: 0;
  color: #606266;
}

.profile-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}

.review-summary {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.summary-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px;
  background: #f5f7fa;
  border-radius: 8px;
}

.summary-label {
  color: #909399;
  font-size: 13px;
}

.summary-value {
  color: #303133;
  font-size: 22px;
  font-weight: 700;
}

.summary-tip {
  color: #c0c4cc;
  font-size: 12px;
}

.review-list {
  display: flex;
  flex-direction: column;
}

.review-item {
  padding: 14px 0;
  border-bottom: 1px solid #f0f2f5;
}

.review-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.review-user {
  font-weight: 600;
}

.review-time {
  margin-left: auto;
  color: #909399;
  font-size: 12px;
}

.review-product {
  margin-top: 6px;
  color: #909399;
  font-size: 12px;
}

.review-content {
  margin: 8px 0 0;
  color: #606266;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.review-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
