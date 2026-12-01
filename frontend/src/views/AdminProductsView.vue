<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Picture } from '@element-plus/icons-vue'
import { auditProduct, getPendingAuditProducts } from '../api/product'
import { formatDateTime } from '../utils/order'
import { resolveFileUrl } from '../utils/fileUrl'
import { productStatusTagType, productStatusText } from '../utils/product'

const router = useRouter()

const products = ref([])
const loading = ref(false)
const loadError = ref(false)
const loadErrorMessage = ref('')
const auditingId = ref(null)
const auditingStatus = ref('')

const rejectDialogVisible = ref(false)
const rejectTarget = ref(null)
const rejectRemark = ref('')
const rejecting = ref(false)

const MAX_AUDIT_REMARK_LENGTH = 500

const isEmpty = computed(
  () => !loading.value && !loadError.value && products.value.length === 0
)

function productImages(product) {
  const list = Array.isArray(product?.imageUrls) ? product.imageUrls : []

  return list.map((url) => resolveFileUrl(url))
}

function negotiableText(product) {
  return product?.negotiable === 1 ? '支持议价' : '不支持议价'
}

function isBusy() {
  return auditingId.value !== null
}

function isAuditing(product, status) {
  return auditingId.value === product.id && auditingStatus.value === status
}

async function loadProducts() {
  loading.value = true
  loadError.value = false
  loadErrorMessage.value = ''

  try {
    products.value = await getPendingAuditProducts()
  } catch (error) {
    products.value = []
    loadError.value = true
    loadErrorMessage.value = error.message || '待审核商品加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(loadErrorMessage.value)
    }
  } finally {
    loading.value = false
  }
}

async function handleApprove(product) {
  if (isBusy()) {
    return
  }

  try {
    await ElMessageBox.confirm(
      `确定审核通过商品“${product.name || '该商品'}”吗？通过后商品状态变为审核通过，仍需商家自行上架。`,
      '审核通过',
      {
        type: 'warning',
        confirmButtonText: '通过',
        cancelButtonText: '取消',
      }
    )
  } catch {
    return
  }

  auditingId.value = product.id
  auditingStatus.value = 'APPROVED'

  try {
    const body = await auditProduct(product.id, 'APPROVED')
    ElMessage.success(body?.message || '商品审核通过')
    await loadProducts()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '审核失败，请稍后重试')
    }
  } finally {
    auditingId.value = null
    auditingStatus.value = ''
  }
}

function openRejectDialog(product) {
  if (isBusy()) {
    return
  }

  rejectTarget.value = product
  rejectRemark.value = ''
  rejectDialogVisible.value = true
}

function closeRejectDialog() {
  if (rejecting.value) {
    return
  }

  rejectDialogVisible.value = false
  rejectTarget.value = null
  rejectRemark.value = ''
}

async function submitReject() {
  if (rejecting.value || !rejectTarget.value) {
    return
  }

  const remark = rejectRemark.value

  // 备注选填，但最多 500 个字符
  if (remark.length > MAX_AUDIT_REMARK_LENGTH) {
    ElMessage.warning('审核备注不能超过500个字符')
    return
  }

  const product = rejectTarget.value

  rejecting.value = true
  auditingId.value = product.id
  auditingStatus.value = 'REJECTED'

  try {
    const body = await auditProduct(product.id, 'REJECTED', remark)
    ElMessage.success(body?.message || '商品审核已拒绝')
    rejectDialogVisible.value = false
    rejectTarget.value = null
    rejectRemark.value = ''
    await loadProducts()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '审核失败，请稍后重试')
    }
  } finally {
    rejecting.value = false
    auditingId.value = null
    auditingStatus.value = ''
  }
}

onMounted(loadProducts)
</script>

<template>
  <div class="admin-product-page">
    <div class="admin-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" :loading="loading" @click="loadProducts">
        刷新
      </el-button>
    </div>

    <el-card class="admin-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">商品审核</span>
          <span class="admin-count">待审核 {{ products.length }} 件</span>
        </div>
      </template>

      <el-result
        v-if="loadError"
        icon="error"
        title="待审核商品加载失败"
        :sub-title="loadErrorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="loadProducts">重试</el-button>
        </template>
      </el-result>

      <el-empty
        v-else-if="isEmpty"
        description="暂无待审核商品"
      >
        <el-button type="primary" @click="loadProducts">刷新</el-button>
      </el-empty>

      <div v-else v-loading="loading" class="product-list">
        <article
          v-for="row in products"
          :key="row.id"
          class="product-item"
        >
          <div class="product-gallery">
            <template v-if="productImages(row).length > 0">
              <el-image
                v-for="(url, index) in productImages(row)"
                :key="url + index"
                :src="url"
                :preview-src-list="productImages(row)"
                :initial-index="index"
                preview-teleported
                fit="cover"
                class="product-thumb"
              >
                <template #error>
                  <div class="thumb-placeholder">
                    <el-icon><Picture /></el-icon>
                    <span>加载失败</span>
                  </div>
                </template>
              </el-image>
            </template>
            <div v-else class="no-image">
              <el-icon><Picture /></el-icon>
              <span>暂无商品图片</span>
            </div>
          </div>

          <div class="product-info">
            <div class="product-title-row">
              <span class="product-name">{{ row.name || '-' }}</span>
              <el-tag :type="productStatusTagType(row.status)" size="small">
                {{ productStatusText(row.status) }}
              </el-tag>
            </div>

            <p class="product-description" :title="row.description || ''">
              {{ row.description || '暂无描述' }}
            </p>

            <div class="product-meta">
              <span>价格：¥{{ Number(row.price ?? 0).toFixed(2) }}</span>
              <span>库存：{{ row.stock ?? 0 }}</span>
              <span>销量：{{ row.sales ?? 0 }}</span>
              <span>成色：{{ row.conditionLevel || '-' }}</span>
              <span>{{ negotiableText(row) }}</span>
              <span>分类编号：{{ row.categoryId ?? '-' }}</span>
              <span>创建时间：{{ formatDateTime(row.createdAt) }}</span>
              <span>商品编号：{{ row.id }}</span>
            </div>
          </div>

          <div class="product-actions">
            <el-button
              type="success"
              :loading="isAuditing(row, 'APPROVED')"
              :disabled="isBusy() || rejecting"
              @click="handleApprove(row)"
            >
              审核通过
            </el-button>
            <el-button
              type="danger"
              :loading="isAuditing(row, 'REJECTED')"
              :disabled="isBusy() || rejecting"
              @click="openRejectDialog(row)"
            >
              审核拒绝
            </el-button>
          </div>
        </article>
      </div>

      <p v-if="!loadError" class="admin-tip">
        审核通过仅代表商品审核成功，商品还需商家在我的商品中手动上架后才会对买家展示。
      </p>
    </el-card>

    <el-dialog
      v-model="rejectDialogVisible"
      title="审核拒绝"
      width="480px"
      :close-on-click-modal="!rejecting"
      :close-on-press-escape="!rejecting"
      :show-close="!rejecting"
      @closed="closeRejectDialog"
    >
      <p class="reject-tip">
        确定拒绝商品“{{ rejectTarget?.name || '该商品' }}”吗？拒绝后商品不会对买家展示。
      </p>
      <el-input
        v-model="rejectRemark"
        type="textarea"
        :rows="4"
        :maxlength="MAX_AUDIT_REMARK_LENGTH"
        show-word-limit
        placeholder="拒绝原因（选填，最多500个字符）"
        :disabled="rejecting"
      />
      <template #footer>
        <el-button :disabled="rejecting" @click="closeRejectDialog">取消</el-button>
        <el-button
          type="danger"
          :loading="rejecting"
          @click="submitReject"
        >
          确认拒绝
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-product-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.admin-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1100px;
  margin: 0 auto 12px;
}

.admin-card {
  max-width: 1100px;
  margin: 0 auto;
}

.admin-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.admin-title {
  font-size: 17px;
  font-weight: 700;
}

.admin-count {
  color: #909399;
  font-size: 13px;
}

.product-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-height: 120px;
}

.product-item {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  padding: 16px;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  background: #fff;
}

.product-gallery {
  flex: 0 0 240px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-content: flex-start;
}

.product-thumb {
  width: 72px;
  height: 72px;
  border-radius: 6px;
  border: 1px solid #ebeef5;
  background: #f5f7fa;
  cursor: pointer;
}

.thumb-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  width: 100%;
  height: 100%;
  color: #c0c4cc;
  font-size: 11px;
  background: #f5f7fa;
}

.no-image {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  width: 100%;
  min-height: 72px;
  color: #c0c4cc;
  font-size: 12px;
  background: #f5f7fa;
  border: 1px dashed #dcdfe6;
  border-radius: 6px;
}

.product-info {
  flex: 1 1 320px;
  min-width: 0;
}

.product-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.product-name {
  font-size: 15px;
  font-weight: 600;
  color: #303133;
  word-break: break-all;
}

.product-description {
  margin: 0 0 8px;
  color: #606266;
  font-size: 13px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-all;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.product-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 16px;
  color: #909399;
  font-size: 12px;
}

.product-actions {
  flex: 0 0 100px;
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 8px;
}

.product-actions .el-button {
  margin-left: 0;
}

.admin-tip {
  margin: 12px 0 0;
  color: #909399;
  font-size: 12px;
}

.reject-tip {
  margin: 0 0 12px;
  color: #606266;
  font-size: 14px;
  line-height: 1.6;
}

@media (max-width: 768px) {
  .product-gallery {
    flex-basis: 100%;
  }

  .product-actions {
    flex: 1 1 100%;
    flex-direction: row;
    justify-content: flex-end;
  }
}
</style>
