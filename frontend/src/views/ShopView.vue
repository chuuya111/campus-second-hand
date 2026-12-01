<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getShopInfo, getShopProducts, getShopReviews } from '../api/shop'
import ProductCard from '../components/ProductCard.vue'
import { formatDateTime } from '../utils/order'

const route = useRoute()
const router = useRouter()

const REVIEW_SIZE_OPTIONS = [10, 20, 50]
const PRODUCT_PAGE_SIZE = 10

const PRODUCT_STATUS_OPTIONS = [
  { value: 'ON_SALE', label: '在售商品', empty: '该店铺暂时没有在售商品' },
  { value: 'SOLD', label: '已售商品', empty: '该店铺暂时没有已售商品' },
  { value: 'OFF_SALE', label: '已下架商品', empty: '该店铺暂时没有已下架商品' },
]

const merchantId = computed(() => String(route.params.id ?? ''))

const info = ref(null)
const infoLoading = ref(false)
const infoError = ref('')

const reviewList = ref([])
const reviewTotal = ref(0)
const reviewPage = ref(1)
const reviewSize = ref(10)
const reviewLoading = ref(false)
const reviewError = ref('')

const productRecords = ref([])
const productTotal = ref(0)
const productPage = ref(1)
const productLoading = ref(false)
const productError = ref('')
const productStatus = ref('ON_SALE')

const currentProductOption = computed(
  () =>
    PRODUCT_STATUS_OPTIONS.find((item) => item.value === productStatus.value) ||
    PRODUCT_STATUS_OPTIONS[0]
)

let infoSeq = 0
let reviewSeq = 0
let productSeq = 0

const hasValidReviews = computed(
  () => Number(info.value?.validReviewCount ?? 0) > 0
)

const shopInitial = computed(() => {
  const name = String(info.value?.shopName || '店').trim()

  return name.slice(0, 1)
})

function formatRate(value) {
  const number = Number(value)

  return Number.isFinite(number) ? number.toFixed(2) : '0.00'
}

function formatScore(value) {
  const number = Number(value)

  return Number.isFinite(number) ? number.toFixed(2) : '-'
}

function isValidId(id) {
  return /^\d+$/.test(id)
}

async function loadInfo() {
  const id = merchantId.value
  const seq = ++infoSeq

  info.value = null
  infoError.value = ''
  infoLoading.value = true

  if (!isValidId(id)) {
    infoLoading.value = false
    infoError.value = '店铺不存在或暂未开放'
    return
  }

  try {
    const data = await getShopInfo(id)

    if (seq !== infoSeq) {
      return
    }

    info.value = data || null

    if (!info.value) {
      infoError.value = '店铺不存在或暂未开放'
    }
  } catch (error) {
    if (seq !== infoSeq) {
      return
    }

    infoError.value = error.response?.status === 404
      ? '店铺不存在或暂未开放'
      : error.message || '店铺信息加载失败，请稍后重试'
  } finally {
    if (seq === infoSeq) {
      infoLoading.value = false
    }
  }
}

async function loadReviews() {
  const id = merchantId.value
  const seq = ++reviewSeq

  reviewList.value = []
  reviewTotal.value = 0
  reviewError.value = ''
  reviewLoading.value = true

  if (!isValidId(id)) {
    reviewLoading.value = false
    reviewError.value = '店铺不存在或暂未开放'
    return
  }

  try {
    const data = await getShopReviews(id, {
      page: reviewPage.value,
      size: reviewSize.value,
    })

    if (seq !== reviewSeq) {
      return
    }

    reviewList.value = Array.isArray(data?.list) ? data.list : []
    reviewTotal.value = Number(data?.total) || 0
  } catch (error) {
    if (seq !== reviewSeq) {
      return
    }

    reviewError.value = error.message || '店铺评价加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(reviewError.value)
    }
  } finally {
    if (seq === reviewSeq) {
      reviewLoading.value = false
    }
  }
}

async function loadProducts() {
  const id = merchantId.value
  const seq = ++productSeq

  productRecords.value = []
  productTotal.value = 0
  productError.value = ''
  productLoading.value = true

  if (!isValidId(id)) {
    productLoading.value = false
    productError.value = '店铺不存在或暂未开放'
    return
  }

  try {
    const data = await getShopProducts(id, {
      status: productStatus.value,
      page: productPage.value,
      size: PRODUCT_PAGE_SIZE,
    })

    if (seq !== productSeq) {
      return
    }

    productRecords.value = Array.isArray(data?.records) ? data.records : []
    productTotal.value = Number(data?.total) || 0
  } catch (error) {
    if (seq !== productSeq) {
      return
    }

    productError.value = error.message || '店铺商品加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(productError.value)
    }
  } finally {
    if (seq === productSeq) {
      productLoading.value = false
    }
  }
}

function loadAll() {
  reviewPage.value = 1
  productPage.value = 1
  productStatus.value = 'ON_SALE'

  loadInfo()
  loadReviews()
  loadProducts()
}

function handleProductStatusChange(nextStatus) {
  if (productStatus.value === nextStatus) {
    return
  }

  productStatus.value = nextStatus
  productPage.value = 1
  loadProducts()
}

function productStatusTag(product) {
  if (!product) {
    return ''
  }

  if (product.status === 'OFF_SALE') {
    return '已下架'
  }

  if (product.status === 'ON_SALE' && Number(product.stock) <= 0) {
    return '已售出'
  }

  return ''
}

function handleReviewPageChange(nextPage) {
  reviewPage.value = nextPage
  loadReviews()
}

function handleReviewSizeChange(nextSize) {
  reviewSize.value = nextSize
  reviewPage.value = 1
  loadReviews()
}

function handleProductPageChange(nextPage) {
  productPage.value = nextPage
  loadProducts()
}

function goDetail(id) {
  if (id === null || id === undefined) {
    return
  }

  router.push({ name: 'productDetail', params: { id } })
}

function goBack() {
  if (window.history.length > 1) {
    router.back()
    return
  }

  router.push({ name: 'home' })
}

watch(() => route.params.id, loadAll, { immediate: true })
</script>

<template>
  <div class="shop-page">
    <div class="shop-topbar">
      <el-button link @click="goBack">返回上一页</el-button>
      <el-button link type="primary" @click="router.push({ name: 'home' })">
        返回首页
      </el-button>
    </div>

    <el-card class="shop-card" shadow="never" v-loading="infoLoading">
      <el-result
        v-if="infoError && !infoLoading"
        icon="warning"
        title="无法查看该店铺"
        :sub-title="infoError"
      >
        <template #extra>
          <el-button type="primary" @click="goBack">返回上一页</el-button>
          <el-button @click="loadAll">重试</el-button>
        </template>
      </el-result>

      <div v-else-if="info" class="shop-info">
        <div class="shop-header">
          <div class="shop-avatar">{{ shopInitial }}</div>

          <div class="shop-headline">
            <h1 class="shop-name">{{ info.shopName }}</h1>
            <p class="shop-desc">{{ info.shopDescription || '暂无店铺简介' }}</p>
            <div class="shop-tags">
              <el-tag type="warning" size="small">
                商家等级 Lv.{{ info.level ?? '-' }}
              </el-tag>
              <el-tag type="info" size="small">
                在售商品 {{ info.onSaleProductCount ?? 0 }} 件
              </el-tag>
            </div>
          </div>
        </div>

        <div class="shop-metrics">
          <div class="metric">
            <span class="metric-label">商家好评率</span>
            <strong v-if="hasValidReviews">
              {{ formatRate(info.positiveRate) }}%
            </strong>
            <strong v-else class="metric-empty">暂无评分</strong>
          </div>
          <div class="metric">
            <span class="metric-label">商家满意度</span>
            <strong v-if="hasValidReviews">
              {{ formatRate(info.satisfactionRate) }}%
            </strong>
            <strong v-else class="metric-empty">暂无评分</strong>
          </div>
          <div class="metric">
            <span class="metric-label">平均星级</span>
            <strong v-if="hasValidReviews">
              {{ formatScore(info.averageRating) }}
            </strong>
            <strong v-else class="metric-empty">暂无评分</strong>
          </div>
          <div class="metric">
            <span class="metric-label">有效评价</span>
            <strong>{{ info.validReviewCount ?? 0 }}</strong>
            <span class="metric-sub">/ 共 {{ info.reviewCount ?? 0 }} 条</span>
          </div>
        </div>
      </div>
    </el-card>

    <el-card class="shop-card" shadow="never">
      <template #header>
        <div class="section-header">
          <span>店铺评价</span>
          <span class="section-sub">买家对商家的公开评价</span>
        </div>
      </template>

      <div v-loading="reviewLoading" class="section-body">
        <div v-if="reviewError" class="section-error">
          <span>{{ reviewError }}</span>
          <el-button size="small" @click="loadReviews">重新加载</el-button>
        </div>

        <el-empty
          v-else-if="!reviewLoading && reviewList.length === 0"
          description="暂无评价"
        />

        <div v-else class="review-list">
          <div v-for="review in reviewList" :key="review.id" class="review-item">
            <div class="review-head">
              <span class="review-user">{{ review.reviewerName || '匿名用户' }}</span>
              <el-rate :model-value="review.rating" disabled size="small" />
              <el-tag v-if="review.refunded" type="info" size="small">
                退款交易
              </el-tag>
              <span class="review-time">{{ formatDateTime(review.createdAt) }}</span>
            </div>

            <p v-if="review.productName" class="review-product">
              商品：{{ review.productName }}
            </p>

            <p class="review-content">
              {{ review.content || '用户未填写评价内容' }}
            </p>
          </div>
        </div>

        <el-pagination
          v-if="reviewTotal > 0"
          class="section-pagination"
          background
          layout="total, sizes, prev, pager, next"
          :total="reviewTotal"
          :page-sizes="REVIEW_SIZE_OPTIONS"
          :page-size="reviewSize"
          :current-page="reviewPage"
          :disabled="reviewLoading"
          @size-change="handleReviewSizeChange"
          @current-change="handleReviewPageChange"
        />
      </div>
    </el-card>

    <el-card class="shop-card" shadow="never">
      <template #header>
        <div class="section-header">
          <span>{{ currentProductOption.label }}</span>
          <span class="section-sub">共 {{ productTotal }} 件</span>
        </div>
        <el-radio-group
          :model-value="productStatus"
          size="small"
          class="product-status-filter"
          @change="handleProductStatusChange"
        >
          <el-radio-button
            v-for="option in PRODUCT_STATUS_OPTIONS"
            :key="option.value"
            :value="option.value"
          >
            {{ option.label }}
          </el-radio-button>
        </el-radio-group>
      </template>

      <div v-loading="productLoading" class="section-body">
        <div v-if="productError" class="section-error">
          <span>{{ productError }}</span>
          <el-button size="small" @click="loadProducts">重新加载</el-button>
        </div>

        <el-empty
          v-else-if="!productLoading && productRecords.length === 0"
          :description="currentProductOption.empty"
        />

        <div v-else class="product-grid">
          <div
            v-for="item in productRecords"
            :key="item.product?.id"
            class="product-cell"
          >
            <el-tag
              v-if="productStatusTag(item.product)"
              class="product-status-tag"
              :type="item.product?.status === 'OFF_SALE' ? 'info' : 'danger'"
              size="small"
            >
              {{ productStatusTag(item.product) }}
            </el-tag>
            <ProductCard
              :product="item.product || {}"
              :image-url="item.imageUrls?.[0] || ''"
              :show-shop="false"
              @view="goDetail(item.product?.id)"
            />
          </div>
        </div>

        <el-pagination
          v-if="productTotal > 0"
          class="section-pagination"
          background
          layout="total, prev, pager, next"
          :total="productTotal"
          :page-size="PRODUCT_PAGE_SIZE"
          :current-page="productPage"
          :disabled="productLoading"
          @current-change="handleProductPageChange"
        />
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.shop-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.product-status-filter {
  margin-top: 8px;
}

.product-cell {
  position: relative;
}

.product-status-tag {
  position: absolute;
  top: 8px;
  left: 8px;
  z-index: 2;
}

.shop-topbar {
  display: flex;
  gap: 8px;
  max-width: 1100px;
  margin: 0 auto 12px;
}

.shop-card {
  max-width: 1100px;
  margin: 0 auto 16px;
}

.shop-header {
  display: flex;
  align-items: flex-start;
  gap: 16px;
}

.shop-avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 64px;
  width: 64px;
  height: 64px;
  border-radius: 50%;
  background: #ecf5ff;
  color: #409eff;
  font-size: 26px;
  font-weight: 700;
}

.shop-headline {
  flex: 1;
  min-width: 0;
}

.shop-name {
  margin: 0 0 6px;
  font-size: 22px;
  line-height: 1.4;
  word-break: break-all;
}

.shop-desc {
  margin: 0 0 10px;
  color: #909399;
  font-size: 13px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}

.shop-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.shop-metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 12px;
  margin-top: 20px;
}

.metric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 14px 16px;
  background: #f5f7fa;
  border-radius: 8px;
}

.metric-label {
  color: #909399;
  font-size: 13px;
}

.metric strong {
  color: #303133;
  font-size: 20px;
  font-weight: 700;
}

.metric-empty {
  font-size: 15px !important;
  color: #c0c4cc !important;
  font-weight: 500 !important;
}

.metric-sub {
  color: #c0c4cc;
  font-size: 12px;
}

.section-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  font-size: 16px;
  font-weight: 600;
}

.section-sub {
  color: #909399;
  font-size: 13px;
  font-weight: 400;
}

.section-body {
  min-height: 120px;
}

.section-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px;
  color: #f56c6c;
  background: #fef0f0;
  border-radius: 6px;
  font-size: 14px;
}

.review-item {
  padding: 14px 0;
  border-bottom: 1px solid #f0f2f5;
}

.review-item:last-child {
  border-bottom: none;
}

.review-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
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
  margin: 8px 0 0;
  color: #909399;
  font-size: 12px;
  word-break: break-all;
}

.review-content {
  margin: 8px 0 0;
  color: #606266;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.product-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 16px;
}

.section-pagination {
  margin-top: 20px;
  justify-content: flex-end;
}

@media (max-width: 640px) {
  .shop-page {
    padding: 10px;
  }

  .shop-header {
    flex-direction: column;
    align-items: center;
    text-align: center;
  }

  .shop-tags {
    justify-content: center;
  }

  .shop-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .section-pagination {
    justify-content: center;
  }

  .review-time {
    margin-left: 0;
    width: 100%;
  }

  .product-grid {
    grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
    gap: 12px;
  }
}
</style>
