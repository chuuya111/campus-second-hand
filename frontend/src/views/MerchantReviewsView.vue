<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { fetchMerchantReviews } from '../api/review'
import { formatDateTime } from '../utils/order'

const route = useRoute()
const router = useRouter()

const PAGE_SIZE = 10

const loading = ref(false)
const errorMessage = ref('')
const data = ref(null)
const page = ref(1)

const list = computed(() => (Array.isArray(data.value?.list) ? data.value.list : []))
const summary = computed(() => data.value?.summary || null)
const shopName = computed(() => data.value?.shopName || '商家')
const merchantId = computed(() => data.value?.merchantId ?? route.params.id)
const hasValidReviews = computed(
  () => Number(summary.value?.validReviewCount ?? 0) > 0
)

function formatRate(value) {
  const number = Number(value)

  return Number.isFinite(number) ? number.toFixed(2) : '0.00'
}

function formatPercent(value) {
  return `${formatRate(value)}%`
}

async function loadReviews() {
  const id = String(route.params.id ?? '')

  if (!/^\d+$/.test(id)) {
    data.value = null
    errorMessage.value = '商家不存在'
    return
  }

  loading.value = true
  errorMessage.value = ''

  try {
    data.value = await fetchMerchantReviews(id, {
      page: page.value,
      size: PAGE_SIZE,
    })
  } catch (error) {
    data.value = null
    errorMessage.value = error?.message || '商家评价加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function handlePageChange(nextPage) {
  page.value = nextPage
  loadReviews()
}

watch(
  () => route.params.id,
  () => {
    page.value = 1
    loadReviews()
  },
  { immediate: true }
)
</script>

<template>
  <div class="merchant-reviews-page">
    <div class="reviews-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" :loading="loading" @click="loadReviews">刷新</el-button>
    </div>

    <el-card class="reviews-card" shadow="never" v-loading="loading">
      <el-result
        v-if="errorMessage"
        icon="warning"
        title="无法查看商家评价"
        :sub-title="errorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="loadReviews">重试</el-button>
          <el-button @click="router.push({ name: 'home' })">返回首页</el-button>
        </template>
      </el-result>

      <template v-else>
        <div class="shop-header">
          <h1 class="shop-name">{{ shopName }}</h1>
          <el-tag type="success">商家 {{ merchantId }}</el-tag>
        </div>

        <div class="summary-grid">
          <div class="summary-item">
            <span class="summary-label">商家满意度</span>
            <span class="summary-value">
              {{ hasValidReviews ? formatPercent(data?.satisfactionRate) : '暂无评价数据' }}
            </span>
            <span class="summary-tip">有效评价平均星级 ÷ 5</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">星级均值</span>
            <span class="summary-value">
              {{ hasValidReviews ? formatRate(summary?.averageRating) : '暂无评价数据' }}
            </span>
            <span class="summary-tip">非满意度，仅代表平均星级</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">有效评价</span>
            <span class="summary-value">{{ summary?.validReviewCount ?? 0 }}</span>
            <span class="summary-tip">共 {{ summary?.reviewCount ?? 0 }} 条评价</span>
          </div>
        </div>

        <el-divider content-position="left">买家评价</el-divider>

        <el-empty v-if="list.length === 0" description="暂无商家评价" />

        <template v-else>
          <div class="review-list">
            <div v-for="review in list" :key="review.id" class="review-item">
              <div class="review-head">
                <span class="review-user">{{ review.reviewerName || '匿名用户' }}</span>
                <el-rate :model-value="review.rating" disabled size="small" />
                <el-tag v-if="review.valid === false" type="info" size="small">退款交易</el-tag>
                <span class="review-time">{{ formatDateTime(review.createdAt) }}</span>
              </div>
              <div class="review-product">商品：{{ review.productName || '-' }}</div>
              <p class="review-content">{{ review.content || '用户未填写评价内容' }}</p>
            </div>
          </div>

          <el-pagination
            class="reviews-pagination"
            background
            layout="total, prev, pager, next"
            :total="Number(data?.total ?? 0)"
            :page-size="PAGE_SIZE"
            :current-page="page"
            :disabled="loading"
            @current-change="handlePageChange"
          />
        </template>
      </template>
    </el-card>
  </div>
</template>

<style scoped>
.merchant-reviews-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.reviews-topbar {
  max-width: 1000px;
  margin: 0 auto 12px;
}

.reviews-card {
  max-width: 1000px;
  margin: 0 auto;
}

.shop-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.shop-name {
  margin: 0;
  font-size: 22px;
  word-break: break-all;
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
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
  font-size: 24px;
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

.reviews-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
