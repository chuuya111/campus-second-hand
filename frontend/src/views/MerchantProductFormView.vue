<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getCategories } from '../api/category'
import { uploadImage } from '../api/file'
import {
  createProduct,
  getMyProducts,
  updateProduct,
} from '../api/product'
import { resolveFileUrl } from '../utils/fileUrl'
import {
  MAX_IMAGE_URL_LENGTH,
  MAX_PRODUCT_IMAGES,
  MAX_PRODUCT_SIZE_LENGTH,
} from '../utils/product'

const route = useRoute()
const router = useRouter()

const productId = computed(() => route.params.id)
const isEdit = computed(() => Boolean(productId.value))

const formRef = ref(null)
const loading = ref(false)
const loadError = ref(false)
const loadErrorMessage = ref('')
const submitting = ref(false)
const categories = ref([])
const categoriesError = ref(false)
const readOnly = ref(false)

const form = reactive({
  name: '',
  description: '',
  conditionLevel: '',
  price: null,
  originalPrice: null,
  size: '',
  stock: 0,
  negotiable: 0,
  categoryId: null,
  imageUrls: [],
})

const encoder = new TextEncoder()

function validateDescription(_rule, value, callback) {
  if (value && encoder.encode(value).length > 65535) {
    callback(new Error('商品描述过长，最多支持65535字节'))
    return
  }

  callback()
}

function validatePrice(_rule, value, callback) {
  if (value === null || value === undefined || value === '') {
    callback(new Error('商品价格必须大于0'))
    return
  }

  const price = Number(value)

  if (!Number.isFinite(price) || price <= 0) {
    callback(new Error('商品价格必须大于0'))
    return
  }

  if (price > 99999999.99) {
    callback(new Error('商品价格不能超过99999999.99'))
    return
  }

  if (Math.round(price * 100) !== Number((price * 100).toFixed(6))) {
    callback(new Error('商品价格最多保留2位小数'))
    return
  }

  callback()
}

function validateOriginalPrice(_rule, value, callback) {
  // 原价选填；为空表示不设置原价
  if (value === null || value === undefined || value === '') {
    callback()
    return
  }

  const originalPrice = Number(value)

  if (!Number.isFinite(originalPrice) || originalPrice <= 0) {
    callback(new Error('商品原价必须大于0'))
    return
  }

  if (originalPrice > 99999999.99) {
    callback(new Error('商品原价不能超过99999999.99'))
    return
  }

  if (Math.round(originalPrice * 100) !== Number((originalPrice * 100).toFixed(6))) {
    callback(new Error('商品原价最多保留2位小数'))
    return
  }

  const price = Number(form.price)

  if (Number.isFinite(price) && originalPrice < price) {
    callback(new Error('商品原价不能小于当前销售价格'))
    return
  }

  callback()
}

function validateStock(_rule, value, callback) {
  if (value === null || value === undefined || value === '') {
    callback(new Error('商品库存不能小于0'))
    return
  }

  const stock = Number(value)

  if (!Number.isInteger(stock) || stock < 0) {
    callback(new Error('商品库存必须为不小于0的整数'))
    return
  }

  callback()
}

const rules = {
  name: [
    { required: true, message: '商品名称不能为空', trigger: 'blur' },
    { max: 150, message: '商品名称不能超过150个字符', trigger: 'blur' },
  ],
  description: [
    { validator: validateDescription, trigger: 'blur' },
  ],
  conditionLevel: [
    { required: true, message: '商品成色不能为空', trigger: 'blur' },
    { max: 30, message: '商品成色不能超过30个字符', trigger: 'blur' },
  ],
  price: [
    { validator: validatePrice, trigger: 'change' },
  ],
  originalPrice: [
    { validator: validateOriginalPrice, trigger: 'change' },
  ],
  size: [
    {
      max: MAX_PRODUCT_SIZE_LENGTH,
      message: `商品尺寸不能超过${MAX_PRODUCT_SIZE_LENGTH}个字符`,
      trigger: 'blur',
    },
  ],
  stock: [
    { validator: validateStock, trigger: 'change' },
  ],
}

const canAddImage = computed(
  () => form.imageUrls.length < MAX_PRODUCT_IMAGES
)

// 并发上传计数：只有全部上传任务结束，页面才视为上传完成
const uploadingCount = ref(0)
const uploadingImage = computed(() => uploadingCount.value > 0)

// 已通过选择校验、等待发起请求的图片名额，防止多文件同时通过数量检查
const reservedUploadSlots = ref(0)

let overLimitNoticeShown = false

function notifyOverLimit() {
  if (overLimitNoticeShown) {
    return
  }

  overLimitNoticeShown = true
  ElMessage.warning(`最多上传 ${MAX_PRODUCT_IMAGES} 张图片，超出部分已忽略`)

  setTimeout(() => {
    overLimitNoticeShown = false
  }, 0)
}

function beforeImageUpload(file) {
  const allowed = ['image/jpeg', 'image/png', 'image/gif', 'image/webp']

  if (!allowed.includes(file.type)) {
    ElMessage.error('只支持 JPG、PNG、GIF、WEBP 格式的图片')
    return false
  }

  if (file.size > 2 * 1024 * 1024) {
    ElMessage.error('图片大小不能超过2MB')
    return false
  }

  const remaining = MAX_PRODUCT_IMAGES
    - form.imageUrls.length
    - reservedUploadSlots.value

  if (remaining <= 0) {
    notifyOverLimit()
    return false
  }

  reservedUploadSlots.value += 1
  return true
}

async function handleImageUpload({ file, onSuccess, onError }) {
  // 预约名额转为“上传中”任务，失败时随任务结束一并释放
  if (reservedUploadSlots.value > 0) {
    reservedUploadSlots.value -= 1
  }

  uploadingCount.value += 1

  try {
    const url = await uploadImage(file)

    if (!url) {
      throw new Error('图片上传失败')
    }

    if (form.imageUrls.length >= MAX_PRODUCT_IMAGES) {
      notifyOverLimit()
      onSuccess?.(url)
      return
    }

    form.imageUrls.push(url)
    ElMessage.success('图片上传成功')
    onSuccess?.(url)
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '图片上传失败')
    }

    onError?.(error)
  } finally {
    uploadingCount.value = Math.max(0, uploadingCount.value - 1)
  }
}

function addImage() {
  if (!canAddImage.value) {
    return
  }

  form.imageUrls.push('')
}

function removeImage(index) {
  form.imageUrls.splice(index, 1)
}

function moveImage(index, offset) {
  const target = index + offset

  if (target < 0 || target >= form.imageUrls.length) {
    return
  }

  const [item] = form.imageUrls.splice(index, 1)
  form.imageUrls.splice(target, 0, item)
}

function validateImageUrls() {
  for (const url of form.imageUrls) {
    const value = typeof url === 'string' ? url.trim() : ''

    if (!value) {
      return '商品图片地址不能为空'
    }

    if (value.length > MAX_IMAGE_URL_LENGTH) {
      return '商品图片地址不能超过500个字符'
    }
  }

  return ''
}

async function loadCategories() {
  categoriesError.value = false

  try {
    const data = await getCategories()

    categories.value = Array.isArray(data) ? data : []
  } catch {
    categories.value = []
    categoriesError.value = true
  }
}

function fillForm(product) {
  form.name = product.name || ''
  form.description = product.description || ''
  form.conditionLevel = product.conditionLevel || ''
  form.price = product.price === null || product.price === undefined
    ? null
    : Number(product.price)
  form.originalPrice = product.originalPrice === null
    || product.originalPrice === undefined
    ? null
    : Number(product.originalPrice)
  form.size = product.size || ''
  form.stock = Number(product.stock) || 0
  form.negotiable = Number(product.negotiable) === 1 ? 1 : 0
  form.categoryId = product.categoryId ?? null
  // GET /products/my 不返回图片，无法回显已保存图片
  form.imageUrls = []
}

/**
 * 编辑历史商品时，如果原分类已停用（不再出现在启用分类列表中），
 * 保留一个只用于回显的选项，避免保存时被迫修改历史分类。
 * 后端允许原分类保持不变，但不允许切换到其他停用分类。
 */
function keepOriginalCategoryOption(categoryId) {
  if (categoryId === null || categoryId === undefined) {
    return
  }

  const exists = categories.value.some(
    (item) => String(item.id) === String(categoryId)
  )

  if (!exists) {
    categories.value = [
      ...categories.value,
      { id: categoryId, name: '原分类（已停用）', status: 0 },
    ]
  }
}

async function loadProduct() {
  loading.value = true
  loadError.value = false
  loadErrorMessage.value = ''

  try {
    const list = await getMyProducts()
    const product = list.find(
      (item) => String(item.id) === String(productId.value)
    )

    if (!product) {
      loadError.value = true
      loadErrorMessage.value = '商品不存在，或不属于当前登录商家'
      return
    }

    fillForm(product)
    keepOriginalCategoryOption(product.categoryId)

    if (product.status === 'ON_SALE') {
      readOnly.value = true
    }
  } catch (error) {
    loadError.value = true
    loadErrorMessage.value = error.message || '商品加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(loadErrorMessage.value)
    }
  } finally {
    loading.value = false
  }
}

async function handleSubmit() {
  if (submitting.value || readOnly.value || loadError.value) {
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

  const imageError = validateImageUrls()

  if (imageError) {
    ElMessage.warning(imageError)
    return
  }

  submitting.value = true

  const payload = {
    name: form.name.trim(),
    description: form.description || null,
    conditionLevel: form.conditionLevel.trim(),
    price: Number(form.price),
    originalPrice: form.originalPrice === null
      || form.originalPrice === undefined
      || form.originalPrice === ''
      ? null
      : Number(form.originalPrice),
    size: form.size?.trim() ? form.size.trim() : null,
    stock: Number(form.stock),
    negotiable: form.negotiable === 1 ? 1 : 0,
    categoryId: form.categoryId ?? null,
    imageUrls: form.imageUrls.map((url) => url.trim()),
  }

  try {
    const body = isEdit.value
      ? await updateProduct(productId.value, payload)
      : await createProduct(payload)

    ElMessage.success(body?.message || (isEdit.value ? '商品修改成功，已重新提交审核' : '商品发布成功，等待管理员审核'))
    router.replace({ name: 'myProducts' })
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '保存失败，请稍后重试')
    }
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  await loadCategories()

  if (isEdit.value) {
    await loadProduct()
  }
})
</script>

<template>
  <div class="product-form-page">
    <div class="form-topbar">
      <el-button link @click="router.push({ name: 'myProducts' })">
        返回我的商品
      </el-button>
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
    </div>

    <el-card class="form-card" shadow="never">
      <template #header>
        <div class="form-header">
          <span class="form-title">
            {{ isEdit ? '编辑商品' : '发布商品' }}
          </span>
        </div>
      </template>

      <el-result
        v-if="loadError"
        icon="error"
        title="商品信息加载失败"
        :sub-title="loadErrorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="router.push({ name: 'myProducts' })">
            返回我的商品
          </el-button>
        </template>
      </el-result>

      <div v-else v-loading="loading">
        <el-alert
          v-if="readOnly"
          type="warning"
          :closable="false"
          show-icon
          title="出售中的商品不能编辑"
          description="请先在我的商品列表中下架该商品，再回来编辑。编辑会重新提交管理员审核。"
        />

        <el-alert
          v-if="isEdit && !readOnly"
          class="form-alert"
          type="info"
          :closable="false"
          show-icon
          title="当前接口不返回已有商品图片，无法回显"
          description="保存时会用下方填写的图片地址整体替换原有图片，若留空将清空原有图片。"
        />

        <el-form
          ref="formRef"
          class="product-form"
          :model="form"
          :rules="rules"
          :disabled="readOnly"
          label-width="110px"
          @submit.prevent
        >
          <el-form-item label="商品名称" prop="name">
            <el-input
              v-model="form.name"
              maxlength="150"
              show-word-limit
              clearable
              placeholder="请输入商品名称"
            />
          </el-form-item>

          <el-form-item label="商品描述" prop="description">
            <el-input
              v-model="form.description"
              type="textarea"
              :rows="4"
              placeholder="请输入商品描述（选填）"
            />
          </el-form-item>

          <el-form-item label="商品成色" prop="conditionLevel">
            <el-input
              v-model="form.conditionLevel"
              maxlength="30"
              show-word-limit
              clearable
              placeholder="如：九成新"
            />
          </el-form-item>

          <el-form-item label="商品价格" prop="price">
            <el-input-number
              v-model="form.price"
              :min="0.01"
              :max="99999999.99"
              :precision="2"
              :step="0.01"
              controls-position="right"
            />
            <span class="form-hint">单位：元，最多两位小数</span>
          </el-form-item>

          <el-form-item label="商品原价" prop="originalPrice">
            <el-input-number
              v-model="form.originalPrice"
              :min="0.01"
              :max="99999999.99"
              :precision="2"
              :step="0.01"
              controls-position="right"
              placeholder="选填"
            />
            <span class="form-hint">
              选填，用于展示优惠前价格；不得低于当前销售价，不参与实际扣款
            </span>
          </el-form-item>

          <el-form-item label="商品尺寸" prop="size">
            <el-input
              v-model="form.size"
              :maxlength="MAX_PRODUCT_SIZE_LENGTH"
              show-word-limit
              clearable
              placeholder="选填，如：长 120cm × 宽 60cm"
            />
          </el-form-item>

          <el-form-item label="商品库存" prop="stock">
            <el-input-number
              v-model="form.stock"
              :min="0"
              :precision="0"
              :step="1"
              controls-position="right"
            />
          </el-form-item>

          <el-form-item label="是否议价">
            <el-radio-group v-model="form.negotiable">
              <el-radio :label="1">支持议价</el-radio>
              <el-radio :label="0">不支持议价</el-radio>
            </el-radio-group>
          </el-form-item>

          <el-form-item label="商品分类">
            <el-select
              v-model="form.categoryId"
              clearable
              placeholder="请选择商品分类（选填）"
              :loading="loading"
            >
              <el-option
                v-for="category in categories"
                :key="category.id"
                :label="category.name"
                :value="category.id"
              />
            </el-select>
            <span v-if="categoriesError" class="form-hint form-hint--error">
              分类加载失败，可稍后刷新重试
            </span>
          </el-form-item>

          <el-form-item label="商品图片">
            <div class="image-editor">
              <div
                v-for="(url, index) in form.imageUrls"
                :key="index"
                class="image-row"
              >
                <span class="image-index">{{ index + 1 }}</span>
                <img
                  v-if="url"
                  :src="resolveFileUrl(url)"
                  alt="商品图片预览"
                  class="image-preview"
                />
                <el-input
                  v-model="form.imageUrls[index]"
                  maxlength="500"
                  clearable
                  placeholder="图片 URL，最多 500 个字符"
                />
                <el-button
                  link
                  type="primary"
                  :disabled="index === 0"
                  @click="moveImage(index, -1)"
                >
                  上移
                </el-button>
                <el-button
                  link
                  type="primary"
                  :disabled="index === form.imageUrls.length - 1"
                  @click="moveImage(index, 1)"
                >
                  下移
                </el-button>
                <el-button link type="danger" @click="removeImage(index)">
                  删除
                </el-button>
              </div>

              <div class="image-upload-row">
                <el-upload
                  :show-file-list="false"
                  :before-upload="beforeImageUpload"
                  :http-request="handleImageUpload"
                  :disabled="!canAddImage || uploadingImage"
                  multiple
                  accept="image/jpeg,image/png,image/gif,image/webp"
                >
                  <el-button
                    type="primary"
                    plain
                    :loading="uploadingImage"
                    :disabled="!canAddImage"
                  >
                    选择本地图片上传
                  </el-button>
                </el-upload>
                <el-button :disabled="!canAddImage" @click="addImage">
                  添加图片 URL
                </el-button>
              </div>
              <span class="form-hint">
                可连续选择多张本地图片上传，也可手动填写图片 URL；
                最多 {{ MAX_PRODUCT_IMAGES }} 张，顺序即展示顺序
              </span>
            </div>
          </el-form-item>

          <el-form-item>
            <el-button
              type="primary"
              :loading="submitting"
              :disabled="readOnly"
              @click="handleSubmit"
            >
              {{ isEdit ? '保存并重新提交审核' : '发布商品' }}
            </el-button>
          </el-form-item>
        </el-form>

        <p class="form-tip">
          {{ isEdit
            ? '保存后商品状态将变为待审核，需管理员重新审核。'
            : '发布后商品状态为待审核，审核通过后还需手动上架。' }}
        </p>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.product-form-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.form-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 900px;
  margin: 0 auto 12px;
}

.form-card {
  max-width: 900px;
  margin: 0 auto;
}

.form-title {
  font-size: 17px;
  font-weight: 700;
}

.form-alert {
  margin-bottom: 16px;
}

.product-form {
  max-width: 720px;
}

.form-hint {
  margin-left: 8px;
  color: #909399;
  font-size: 12px;
}

.form-hint--error {
  color: #f56c6c;
}

.image-editor {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.image-row {
  display: flex;
  align-items: center;
  gap: 4px;
}

.image-index {
  flex: 0 0 20px;
  color: #909399;
  font-size: 12px;
}

.image-preview {
  flex: 0 0 48px;
  width: 48px;
  height: 48px;
  object-fit: cover;
  border: 1px solid #ebeef5;
  border-radius: 4px;
  background: #fafafa;
}

.image-upload-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.form-tip {
  margin: 4px 0 0;
  color: #909399;
  font-size: 12px;
}

@media (max-width: 640px) {
  .product-form {
    padding-right: 0;
  }
}
</style>
