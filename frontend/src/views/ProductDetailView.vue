<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Picture } from '@element-plus/icons-vue'
import { getProductDetail } from '../api/product'
import { fetchProductReviews } from '../api/review'
import { buyNow } from '../api/order'
import { formatDateTime } from '../utils/order'
import { resolveFileUrl } from '../utils/fileUrl'
import {
  formatProductPrice,
  hasOriginalPriceDiscount,
} from '../utils/product'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const cartStore = useCartStore()

const loading = ref(false)
const errorMessage = ref('')
const detail = ref(null)
const activeImageIndex = ref(0)
const quantity = ref(1)
const adding = ref(false)
const buying = ref(false)

const REVIEW_PAGE_SIZE = 5
const reviewLoading = ref(false)
const reviewData = ref(null)
const reviewPage = ref(1)

const reviewList = computed(
  () => (Array.isArray(reviewData.value?.list) ? reviewData.value.list : [])
)
const reviewSummary = computed(() => reviewData.value?.summary || null)
const hasValidReviews = computed(
  () => Number(reviewSummary.value?.validReviewCount ?? 0) > 0
)

const product = computed(() => detail.value?.product || null)
const imageUrls = computed(() => {
  const list = Array.isArray(detail.value?.imageUrls) ? detail.value.imageUrls : []

  return list.map((url) => resolveFileUrl(url))
})
const activeImageUrl = computed(() => imageUrls.value[activeImageIndex.value] || '')
const priceText = computed(() => formatProductPrice(product.value?.price))
const originalPriceText = computed(
  () => formatProductPrice(product.value?.originalPrice)
)
const showDiscount = computed(() => hasOriginalPriceDiscount(product.value))
const sizeText = computed(() => product.value?.size || '未填写')
const negotiableText = computed(
  () => (product.value?.negotiable === 1 ? '支持议价' : '不支持议价')
)
const stock = computed(() => {
  const value = Number(product.value?.stock)

  return Number.isFinite(value) ? value : 0
})
const soldOut = computed(() => stock.value <= 0)
const offSale = computed(() => product.value?.status === 'OFF_SALE')
const unavailable = computed(() => soldOut.value || offSale.value)
const statusTagText = computed(() => {
  if (offSale.value) {
    return '已下架'
  }

  return soldOut.value ? '已售罄' : '在售'
})
const statusTagType = computed(() => {
  if (offSale.value) {
    return 'info'
  }

  return soldOut.value ? 'danger' : 'success'
})

watch(stock, (value) => {
  if (value <= 0) {
    quantity.value = 1
    return
  }

  if (quantity.value > value) {
    quantity.value = value
  }
})

async function handleAddToCart() {
  if (!product.value || unavailable.value) {
    ElMessage.warning(
      offSale.value ? '该商品已下架，无法购买' : '该商品当前库存不足'
    )
    return
  }

  if (!authStore.isLoggedIn) {
    ElMessage.warning('请先登录后再加入购物车')
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }

  if (adding.value) {
    return
  }

  adding.value = true

  try {
    const body = await cartStore.addItem(product.value.id, quantity.value)
    ElMessage.success(body?.message || '商品已加入购物车')
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '加入购物车失败，请稍后重试')
    }
  } finally {
    adding.value = false
  }
}

// 立即购买：不经过购物车直接创建待支付订单，支付仍需用户在订单详情页确认
async function handleBuyNow() {
  if (!product.value || unavailable.value) {
    ElMessage.warning(
      offSale.value ? '该商品已下架，无法购买' : '该商品当前库存不足'
    )
    return
  }

  if (!authStore.isLoggedIn) {
    ElMessage.warning('请先登录后再购买')
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }

  if (buying.value || adding.value) {
    return
  }

  buying.value = true

  try {
    const body = await buyNow(product.value.id, quantity.value)
    const created = body?.data || {}
    ElMessage.success(body?.message || '订单创建成功')

    if (created.orderId !== undefined && created.orderId !== null) {
      router.push({ name: 'orderDetail', params: { id: created.orderId } })
    } else {
      router.push({ name: 'orderList' })
    }
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '购买失败，请稍后重试')
    }
  } finally {
    buying.value = false
  }
}

function formatRate(value) {
  const number = Number(value)

  return Number.isFinite(number) ? number.toFixed(2) : '0.00'
}

async function loadReviews() {
  const id = String(route.params.id ?? '')

  if (!/^\d+$/.test(id)) {
    return
  }

  reviewLoading.value = true

  try {
    reviewData.value = await fetchProductReviews(id, {
      page: reviewPage.value,
      size: REVIEW_PAGE_SIZE,
    })
  } catch (error) {
    reviewData.value = null
  } finally {
    reviewLoading.value = false
  }
}

function handleReviewPageChange(nextPage) {
  reviewPage.value = nextPage
  loadReviews()
}

async function loadDetail() {
  const id = String(route.params.id ?? '')

  detail.value = null
  errorMessage.value = ''
  activeImageIndex.value = 0
  reviewData.value = null
  reviewPage.value = 1

  if (!/^\d+$/.test(id)) {
    errorMessage.value = '商品不存在或当前未上架'
    return
  }

  loading.value = true

  try {
    const data = await getProductDetail(id)

    if (!data?.product) {
      errorMessage.value = '商品不存在或当前未上架'
      return
    }

    detail.value = data
    await loadReviews()
  } catch (error) {
    errorMessage.value = error.message || '商品加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

watch(() => route.params.id, loadDetail, { immediate: true })
</script>

<template>
  <div class="detail-page">
    <div class="detail-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" @click="router.push({ name: 'cart' })">
        我的购物车
      </el-button>
    </div>

    <el-card class="detail-card" shadow="never" v-loading="loading">
      <el-result
        v-if="errorMessage && !loading"
        icon="warning"
        title="无法查看该商品"
        :sub-title="errorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="router.push({ name: 'home' })">
            返回首页
          </el-button>
          <el-button @click="loadDetail">重试</el-button>
        </template>
      </el-result>

      <div v-else-if="product" class="detail-body">
        <div class="detail-gallery">
          <div class="detail-main-image">
            <el-image
              v-if="activeImageUrl"
              :src="activeImageUrl"
              fit="contain"
              class="main-image"
            >
              <template #error>
                <div class="image-placeholder">
                  <el-icon><Picture /></el-icon>
                  <span>图片加载失败</span>
                </div>
              </template>
            </el-image>
            <div v-else class="image-placeholder">
              <el-icon><Picture /></el-icon>
              <span>暂无图片</span>
            </div>
          </div>

          <div v-if="imageUrls.length > 1" class="detail-thumbnails">
            <div
              v-for="(url, index) in imageUrls"
              :key="url + index"
              class="thumbnail-item"
              :class="{ active: index === activeImageIndex }"
              @click="activeImageIndex = index"
            >
              <el-image :src="url" fit="cover" class="thumbnail-image">
                <template #error>
                  <div class="thumbnail-error">!</div>
                </template>
              </el-image>
            </div>
          </div>
        </div>

        <div class="detail-info">
          <h1 class="detail-name">{{ product.name }}</h1>

          <div class="detail-price">
            <span class="price-symbol">¥</span>
            <span class="price-value">{{ priceText }}</span>
            <span v-if="showDiscount" class="price-original">
              原价 ¥{{ originalPriceText }}
            </span>
          </div>

          <div class="detail-tags">
            <el-tag type="info">成色：{{ product.conditionLevel || '未标注' }}</el-tag>
            <el-tag :type="product.negotiable === 1 ? 'warning' : 'info'">
              {{ negotiableText }}
            </el-tag>
            <el-tag :type="statusTagType">{{ statusTagText }}</el-tag>
          </div>

          <el-descriptions :column="2" border class="detail-descriptions">
            <el-descriptions-item label="库存">
              {{ product.stock ?? '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="销量">
              {{ product.sales ?? '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="尺寸">
              {{ sizeText }}
            </el-descriptions-item>
          </el-descriptions>

          <div class="detail-description">
            <h2>商品描述</h2>
            <p>{{ product.description || '卖家暂未填写商品描述' }}</p>
          </div>

          <div class="detail-cart-actions">
            <template v-if="unavailable">
              <el-tag :type="statusTagType">
                {{ offSale ? '已下架，无法购买' : '已售罄' }}
              </el-tag>
            </template>
            <template v-else>
              <span class="quantity-label">购买数量</span>
              <el-input-number
                v-model="quantity"
                :min="1"
                :max="stock"
                :disabled="adding"
                size="default"
                controls-position="right"
              />
            </template>

            <el-button
              type="primary"
              :loading="adding"
              :disabled="unavailable || buying"
              @click="handleAddToCart"
            >
              加入购物车
            </el-button>

            <el-button
              type="danger"
              :loading="buying"
              :disabled="unavailable || adding"
              @click="handleBuyNow"
            >
              立即购买
            </el-button>

            <el-button link type="primary" @click="router.push({ name: 'cart' })">
              前往购物车
            </el-button>
          </div>
        </div>
      </div>

      <div v-if="product" class="detail-reviews">
        <el-divider content-position="left">商家与评价</el-divider>

        <div class="merchant-panel">
          <div class="merchant-name">
            <span>{{ reviewData?.shopName || '商家' }}</span>
            <el-button
              v-if="reviewData?.merchantId"
              link
              type="primary"
              @click="router.push({ name: 'shop', params: { id: reviewData.merchantId } })"
            >
              进入店铺
            </el-button>
          </div>

          <div class="merchant-metrics">
            <span>
              商家满意度
              <strong v-if="hasValidReviews">{{ formatRate(reviewData?.satisfactionRate) }}%</strong>
              <strong v-else>暂无评价数据</strong>
            </span>
            <span>商品星级 <strong>{{ formatRate(reviewSummary?.averageRating) }}</strong></span>
            <span>有效评价 <strong>{{ reviewSummary?.validReviewCount ?? 0 }}</strong></span>
            <span>评价总数 <strong>{{ reviewSummary?.reviewCount ?? 0 }}</strong></span>
          </div>
        </div>

        <el-empty
          v-if="!reviewLoading && reviewList.length === 0"
          description="暂无商品评价"
        />

        <div v-else class="review-list" v-loading="reviewLoading">
          <div v-for="review in reviewList" :key="review.id" class="review-item">
            <div class="review-head">
              <span class="review-user">{{ review.reviewerName || '匿名用户' }}</span>
              <el-rate :model-value="review.rating" disabled size="small" />
              <el-tag v-if="review.valid === false" type="info" size="small">退款交易</el-tag>
              <span class="review-time">{{ formatDateTime(review.createdAt) }}</span>
            </div>
            <p class="review-content">{{ review.content || '用户未填写评价内容' }}</p>
          </div>
        </div>

        <el-pagination
          v-if="Number(reviewData?.total ?? 0) > REVIEW_PAGE_SIZE"
          class="review-pagination"
          background
          layout="total, prev, pager, next"
          :total="Number(reviewData?.total ?? 0)"
          :page-size="REVIEW_PAGE_SIZE"
          :current-page="reviewPage"
          :disabled="reviewLoading"
          @current-change="handleReviewPageChange"
        />
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.detail-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.detail-topbar {
  max-width: 1100px;
  margin: 0 auto 12px;
}

.detail-card {
  max-width: 1100px;
  margin: 0 auto;
  min-height: 320px;
}

.detail-body {
  display: grid;
  grid-template-columns: 420px minmax(0, 1fr);
  gap: 32px;
  align-items: start;
}

.detail-gallery {
  max-width: 100%;
}

.detail-main-image {
  width: 100%;
  height: 400px;
  background:
    radial-gradient(circle at 28% 18%, rgba(59, 130, 246, 0.12), transparent 55%),
    radial-gradient(circle at 78% 82%, rgba(20, 184, 166, 0.14), transparent 55%),
    #f6faff;
  border: 1px solid #e6eef8;
  border-radius: 16px;
  overflow: hidden;
}

.main-image {
  width: 100%;
  height: 100%;
}

.image-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
  height: 100%;
  color: #7d9dc4;
  font-size: 13px;
  background:
    radial-gradient(circle at 30% 20%, rgba(59, 130, 246, 0.14), transparent 55%),
    radial-gradient(circle at 75% 80%, rgba(20, 184, 166, 0.16), transparent 55%),
    #f5faff;
}

.image-placeholder .el-icon {
  font-size: 40px;
  color: #9cc0fb;
}

.detail-thumbnails {
  display: flex;
  gap: 8px;
  margin-top: 10px;
  flex-wrap: wrap;
}

.thumbnail-item {
  width: 68px;
  height: 68px;
  border: 2px solid transparent;
  border-radius: 10px;
  overflow: hidden;
  cursor: pointer;
  background: #f5faff;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}

.thumbnail-item:hover {
  border-color: #bcd7fb;
}

.thumbnail-item.active {
  border-color: #3b82f6;
  box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.14);
}

.thumbnail-image {
  width: 100%;
  height: 100%;
  display: block;
}

.thumbnail-error {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  color: #c0c4cc;
}

.detail-info {
  flex: 1;
  min-width: 260px;
}

.detail-name {
  margin: 0 0 14px;
  font-size: 24px;
  line-height: 1.42;
  letter-spacing: 0.2px;
}

.detail-price {
  display: flex;
  align-items: baseline;
  gap: 2px;
  margin-bottom: 16px;
  padding: 12px 16px;
  border-radius: 12px;
  background: var(--brand-orange-soft);
}

.price-symbol {
  font-size: 18px;
  color: var(--brand-orange);
  font-weight: 600;
}

.price-value {
  font-size: 34px;
  font-weight: 800;
}

.price-original {
  margin-left: 10px;
  color: #a8abb2;
  font-size: 14px;
  text-decoration: line-through;
}

.detail-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}

.detail-descriptions {
  margin-bottom: 20px;
}

.detail-description {
  padding: 16px 18px;
  border-radius: 14px;
  background: #f8fbff;
  border: 1px solid #eef3fa;
}

.detail-description h2 {
  margin: 0 0 8px;
  font-size: 16px;
}

.detail-description p {
  margin: 0;
  color: #606266;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.detail-cart-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 18px;
  padding: 16px 18px;
  border-radius: 14px;
  background: linear-gradient(120deg, #f4f9ff 0%, #f2fbf8 100%);
  border: 1px solid #e6eef8;
}

.quantity-label {
  color: #606266;
  font-size: 14px;
}

.detail-reviews {
  margin-top: 28px;
  padding-top: 20px;
  border-top: 1px dashed #e6eef8;
}

.merchant-panel {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding: 14px 16px;
  background: #f8fbff;
  border: 1px solid #eef3fa;
  border-radius: 14px;
}

.merchant-name {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 16px;
  font-weight: 600;
}

.merchant-metrics {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
  color: #909399;
  font-size: 13px;
}

.merchant-metrics strong {
  color: #303133;
  font-size: 15px;
}

.review-list {
  margin-top: 8px;
}

.review-item {
  padding: 14px 0;
  border-bottom: 1px solid #f0f2f5;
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

@media (max-width: 900px) {
  .detail-body {
    grid-template-columns: 1fr;
    gap: 20px;
  }

  .detail-main-image {
    height: 320px;
  }
}

@media (max-width: 640px) {
  .detail-name {
    font-size: 20px;
  }

  .price-value {
    font-size: 28px;
  }

  .detail-main-image {
    height: 260px;
  }

  .detail-cart-actions {
    gap: 10px;
  }

  .detail-cart-actions :deep(.el-button) {
    flex: 1 1 auto;
  }
}
</style>
