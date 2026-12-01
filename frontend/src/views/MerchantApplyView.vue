<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import { applyMerchant, fetchMyMerchant } from '../api/merchant'
import { uploadImage } from '../api/file'
import { formatDateTime } from '../utils/order'
import { resolveFileUrl } from '../utils/fileUrl'

const router = useRouter()
const authStore = useAuthStore()

const STATUS_TEXT = {
  PENDING: '待审核',
  APPROVED: '审核通过',
  REJECTED: '审核拒绝',
}

const STATUS_TAG_TYPE = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
}

const formRef = ref(null)
const loading = ref(false)
const loadError = ref(false)
const loadErrorMessage = ref('')
const merchant = ref(null)
const submitting = ref(false)
const uploadingIdCard = ref(false)
const uploadingLicense = ref(false)

const form = reactive({
  shopName: '',
  shopDescription: '',
  realName: '',
  gender: '',
  phone: '',
  bankAccount: '',
  idCardImage: '',
  businessLicenseImage: '',
})

function validateBankAccount(rule, value, callback) {
  if (!value) {
    callback(new Error('银行账号不能为空'))
    return
  }

  if (!/^\d{16}$/.test(value)) {
    callback(new Error('银行账号必须为16位数字'))
    return
  }

  callback()
}

function validateIdCard(rule, value, callback) {
  if (!value) {
    callback(new Error('请上传身份证图片'))
    return
  }

  callback()
}

function validateLicense(rule, value, callback) {
  if (!value) {
    callback(new Error('请上传营业执照图片'))
    return
  }

  callback()
}

const rules = {
  shopName: [
    { required: true, message: '店铺名称不能为空', trigger: 'blur' },
    { max: 100, message: '店铺名称不能超过100个字符', trigger: 'blur' },
  ],
  realName: [
    { required: true, message: '申请人姓名不能为空', trigger: 'blur' },
    { max: 50, message: '申请人姓名不能超过50个字符', trigger: 'blur' },
  ],
  gender: [
    { required: true, message: '请选择性别', trigger: 'change' },
  ],
  phone: [
    { required: true, message: '手机号不能为空', trigger: 'blur' },
    {
      pattern: /^1[3-9]\d{9}$/,
      message: '手机号格式不正确',
      trigger: 'blur',
    },
  ],
  bankAccount: [
    { validator: validateBankAccount, trigger: 'blur' },
  ],
  idCardImage: [
    { validator: validateIdCard, trigger: 'change' },
  ],
  businessLicenseImage: [
    { validator: validateLicense, trigger: 'change' },
  ],
}

const auditStatus = computed(() => merchant.value?.auditStatus || '')
const statusText = computed(
  () => STATUS_TEXT[auditStatus.value] || auditStatus.value || '-'
)
const statusTagType = computed(
  () => STATUS_TAG_TYPE[auditStatus.value] || 'info'
)
const canApply = computed(
  () => !authStore.isAdmin && (!merchant.value || auditStatus.value === 'REJECTED')
)
const isReapply = computed(
  () => Boolean(merchant.value) && auditStatus.value === 'REJECTED'
)

function applyMerchantToForm(data) {
  form.shopName = data?.shopName || ''
  form.shopDescription = data?.shopDescription || ''
  form.realName = data?.realName || ''
  form.gender = data?.gender || ''
  form.phone = data?.phone || ''
  form.bankAccount = data?.bankAccount || ''
  form.idCardImage = data?.idCardImage || ''
  form.businessLicenseImage = data?.businessLicenseImage || ''
}

async function loadMerchant() {
  loading.value = true
  loadError.value = false
  loadErrorMessage.value = ''

  try {
    const data = await fetchMyMerchant()

    merchant.value = data

    if (data?.auditStatus === 'REJECTED') {
      applyMerchantToForm(data)
    }
  } catch (error) {
    merchant.value = null
    loadError.value = true
    loadErrorMessage.value = error.message || '商家申请信息加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(loadErrorMessage.value)
    }
  } finally {
    loading.value = false
  }
}

function beforeUpload(file) {
  const allowed = ['image/jpeg', 'image/png', 'image/gif', 'image/webp']

  if (!allowed.includes(file.type)) {
    ElMessage.error('只支持 JPG、PNG、GIF、WEBP 格式的图片')
    return false
  }

  if (file.size > 2 * 1024 * 1024) {
    ElMessage.error('图片大小不能超过2MB')
    return false
  }

  return true
}

function createUploadHandler(field, loadingRef, label) {
  return async ({ file, onSuccess, onError }) => {
    loadingRef.value = true

    try {
      const url = await uploadImage(file)

      if (!url) {
        throw new Error(`${label}上传失败`)
      }

      form[field] = url
      formRef.value?.validateField(field)
      ElMessage.success(`${label}上传成功`)
      onSuccess?.(url)
    } catch (error) {
      if (!error.isMessageShown) {
        ElMessage.error(error.message || `${label}上传失败`)
      }

      onError?.(error)
    } finally {
      loadingRef.value = false
    }
  }
}

const handleIdCardUpload = createUploadHandler(
  'idCardImage',
  uploadingIdCard,
  '身份证图片'
)

const handleLicenseUpload = createUploadHandler(
  'businessLicenseImage',
  uploadingLicense,
  '营业执照图片'
)

async function handleSubmit() {
  if (submitting.value || authStore.isAdmin) {
    return
  }

  if (!formRef.value) {
    return
  }

  try {
    await formRef.value.validate()
  } catch {
    return
  }

  submitting.value = true

  try {
    const body = await applyMerchant({
      shopName: form.shopName.trim(),
      shopDescription: form.shopDescription || null,
      realName: form.realName.trim(),
      gender: form.gender,
      phone: form.phone.trim(),
      bankAccount: form.bankAccount.trim(),
      idCardImage: form.idCardImage,
      businessLicenseImage: form.businessLicenseImage,
    })

    ElMessage.success(body?.message || '商家入驻申请提交成功')

    if (formRef.value) {
      formRef.value.clearValidate()
    }

    await loadMerchant()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '商家入驻申请提交失败')
    }
  } finally {
    submitting.value = false
  }
}

onMounted(loadMerchant)
</script>

<template>
  <div class="merchant-page">
    <div class="merchant-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" :loading="loading" @click="loadMerchant">
        刷新
      </el-button>
    </div>

    <el-card class="merchant-card" shadow="never">
      <template #header>
        <div class="merchant-header">
          <span class="merchant-title">商家入驻</span>
          <el-tag v-if="merchant" :type="statusTagType" size="small">
            {{ statusText }}
          </el-tag>
        </div>
      </template>

      <el-result
        v-if="loadError"
        icon="error"
        title="商家申请信息加载失败"
        :sub-title="loadErrorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="loadMerchant">重试</el-button>
          <el-button @click="router.push({ name: 'home' })">返回首页</el-button>
        </template>
      </el-result>

      <div v-else v-loading="loading">
        <el-alert
          v-if="authStore.isAdmin"
          type="warning"
          :closable="false"
          show-icon
          title="管理员账号不能申请商家"
          description="如需入驻商家，请使用普通用户账号登录后提交申请。"
        />

        <template v-else>
          <el-alert
            v-if="merchant && auditStatus === 'PENDING'"
            type="info"
            :closable="false"
            show-icon
            title="申请已提交，等待管理员审核"
            description="审核期间不能重复提交，请耐心等待审核结果。"
          />

          <el-alert
            v-if="merchant && auditStatus === 'APPROVED'"
            type="success"
            :closable="false"
            show-icon
            title="你已成为审核通过的商家"
            description="已通过审核的商家不能重复提交入驻申请。"
          />

          <el-alert
            v-if="merchant && auditStatus === 'REJECTED'"
            type="error"
            :closable="false"
            show-icon
            title="商家申请未通过"
            description="后端未返回拒绝原因字段，如需了解详情请联系管理员。你可以修改资料后重新提交申请。"
          />

          <el-descriptions
            v-if="merchant"
            class="merchant-info"
            :column="1"
            border
          >
            <el-descriptions-item label="店铺名称">
              {{ merchant.shopName || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="店铺介绍">
              {{ merchant.shopDescription || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="申请人姓名">
              {{ merchant.realName || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="性别">
              {{ merchant.gender || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="手机号">
              {{ merchant.phone || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="银行账号">
              {{ merchant.bankAccount || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="身份证图片">
              <el-image
                v-if="merchant.idCardImage"
                class="merchant-doc"
                :src="resolveFileUrl(merchant.idCardImage)"
                :preview-src-list="[resolveFileUrl(merchant.idCardImage)]"
                fit="cover"
                preview-teleported
              />
              <span v-else>-</span>
            </el-descriptions-item>
            <el-descriptions-item label="营业执照图片">
              <el-image
                v-if="merchant.businessLicenseImage"
                class="merchant-doc"
                :src="resolveFileUrl(merchant.businessLicenseImage)"
                :preview-src-list="[resolveFileUrl(merchant.businessLicenseImage)]"
                fit="cover"
                preview-teleported
              />
              <span v-else>-</span>
            </el-descriptions-item>
            <el-descriptions-item label="申请时间">
              {{ formatDateTime(merchant.createdAt) }}
            </el-descriptions-item>
            <el-descriptions-item label="审核状态">
              <el-tag :type="statusTagType" size="small">{{ statusText }}</el-tag>
            </el-descriptions-item>
          </el-descriptions>

          <el-form
            v-if="canApply"
            ref="formRef"
            class="merchant-form"
            :model="form"
            :rules="rules"
            label-width="120px"
            @submit.prevent
          >
            <div class="form-title">
              {{ isReapply ? '重新提交入驻申请' : '提交入驻申请' }}
            </div>

            <el-form-item label="店铺名称" prop="shopName">
              <el-input
                v-model="form.shopName"
                maxlength="100"
                show-word-limit
                clearable
                placeholder="请输入店铺名称"
              />
            </el-form-item>

            <el-form-item label="店铺介绍" prop="shopDescription">
              <el-input
                v-model="form.shopDescription"
                type="textarea"
                :rows="3"
                placeholder="请输入店铺介绍（选填）"
              />
            </el-form-item>

            <el-form-item label="申请人姓名" prop="realName">
              <el-input
                v-model.trim="form.realName"
                maxlength="50"
                placeholder="请输入申请人真实姓名"
              />
            </el-form-item>

            <el-form-item label="性别" prop="gender">
              <el-select
                v-model="form.gender"
                placeholder="请选择性别"
                style="width: 100%"
              >
                <el-option label="男" value="男" />
                <el-option label="女" value="女" />
              </el-select>
            </el-form-item>

            <el-form-item label="手机号" prop="phone">
              <el-input
                v-model.trim="form.phone"
                maxlength="11"
                placeholder="请输入11位手机号"
              />
            </el-form-item>

            <el-form-item label="银行账号" prop="bankAccount">
              <el-input
                v-model.trim="form.bankAccount"
                maxlength="16"
                placeholder="请输入16位结算银行账号"
              />
            </el-form-item>

            <el-form-item label="身份证图片" prop="idCardImage">
              <div class="upload-block">
                <el-upload
                  :show-file-list="false"
                  :before-upload="beforeUpload"
                  :http-request="handleIdCardUpload"
                  accept="image/jpeg,image/png,image/gif,image/webp"
                >
                  <el-button :loading="uploadingIdCard">
                    {{ form.idCardImage ? '重新上传' : '上传身份证图片' }}
                  </el-button>
                </el-upload>
                <el-image
                  v-if="form.idCardImage"
                  class="upload-preview"
                  :src="resolveFileUrl(form.idCardImage)"
                  :preview-src-list="[resolveFileUrl(form.idCardImage)]"
                  fit="cover"
                  preview-teleported
                />
                <span v-else class="upload-tip">尚未上传</span>
              </div>
            </el-form-item>

            <el-form-item label="营业执照图片" prop="businessLicenseImage">
              <div class="upload-block">
                <el-upload
                  :show-file-list="false"
                  :before-upload="beforeUpload"
                  :http-request="handleLicenseUpload"
                  accept="image/jpeg,image/png,image/gif,image/webp"
                >
                  <el-button :loading="uploadingLicense">
                    {{ form.businessLicenseImage ? '重新上传' : '上传营业执照图片' }}
                  </el-button>
                </el-upload>
                <el-image
                  v-if="form.businessLicenseImage"
                  class="upload-preview"
                  :src="resolveFileUrl(form.businessLicenseImage)"
                  :preview-src-list="[resolveFileUrl(form.businessLicenseImage)]"
                  fit="cover"
                  preview-teleported
                />
                <span v-else class="upload-tip">尚未上传</span>
              </div>
            </el-form-item>

            <el-form-item>
              <el-button
                type="primary"
                :loading="submitting"
                @click="handleSubmit"
              >
                {{ isReapply ? '重新提交申请' : '提交申请' }}
              </el-button>
            </el-form-item>
          </el-form>
        </template>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.merchant-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.merchant-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 900px;
  margin: 0 auto 12px;
}

.merchant-card {
  max-width: 900px;
  margin: 0 auto;
}

.merchant-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.merchant-title {
  font-size: 17px;
  font-weight: 700;
}

.merchant-info {
  margin-top: 16px;
}

.merchant-doc {
  width: 120px;
  height: 90px;
  border-radius: 4px;
}

.merchant-form {
  margin-top: 20px;
  max-width: 680px;
}

.form-title {
  margin-bottom: 16px;
  font-size: 15px;
  font-weight: 600;
}

.upload-block {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.upload-preview {
  width: 120px;
  height: 90px;
  border: 1px solid #ebeef5;
  border-radius: 4px;
}

.upload-tip {
  color: #909399;
  font-size: 13px;
}

@media (max-width: 640px) {
  .merchant-form {
    padding-right: 0;
  }
}
</style>
