<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  createMerchantReview,
  fetchMerchantReviewTasks,
  fetchReceivedReviews,
} from '../../api/review'
import { formatDateTime } from '../../utils/order'

const router = useRouter()

const PAGE_SIZE = 10

const tasks = ref([])
const taskTotal = ref(0)
const taskPage = ref(1)
const taskLoading = ref(false)
const taskError = ref(false)
const taskErrorMessage = ref('')
const merchantError = ref(false)

const received = ref([])
const receivedTotal = ref(0)
const receivedPage = ref(1)
const receivedLoading = ref(false)
const receivedError = ref(false)
const receivedErrorMessage = ref('')
const receivedSummary = ref(null)

const reviewVisible = ref(false)
const reviewSubmitting = ref(false)
const reviewTarget = ref(null)
const reviewForm = reactive({
  rating: 5,
  content: '',
})

const satisfactionRate = computed(() => {
  const value = Number(receivedSummary.value?.satisfactionRate)

  return Number.isFinite(value) ? value.toFixed(2) : '0.00'
})

const hasValidReviews = computed(
  () => Number(receivedSummary.value?.validReviewCount ?? 0) > 0
)

const averageRating = computed(() => {
  const value = Number(receivedSummary.value?.averageRating)

  return Number.isFinite(value) ? value.toFixed(2) : '0.00'
})

async function loadTasks() {
  taskLoading.value = true
  taskError.value = false
  taskErrorMessage.value = ''

  try {
    const data = await fetchMerchantReviewTasks({
      page: taskPage.value,
      size: PAGE_SIZE,
    })

    tasks.value = Array.isArray(data?.list) ? data.list : []
    taskTotal.value = Number(data?.total ?? 0)
  } catch (error) {
    const message = error?.message || '待评价买家加载失败，请稍后重试'

    tasks.value = []
    taskTotal.value = 0
    taskError.value = true
    taskErrorMessage.value = message
    merchantError.value = /不是商家|未通过审核/.test(message)

    if (!error?.isMessageShown) {
      ElMessage.error(message)
    }
  } finally {
    taskLoading.value = false
  }
}

async function loadReceived() {
  receivedLoading.value = true
  receivedError.value = false
  receivedErrorMessage.value = ''

  try {
    const data = await fetchReceivedReviews({
      reviewType: 'BUYER_TO_SELLER',
      page: receivedPage.value,
      size: PAGE_SIZE,
    })

    received.value = Array.isArray(data?.list) ? data.list : []
    receivedTotal.value = Number(data?.total ?? 0)
    receivedSummary.value = data?.summary || null
  } catch (error) {
    received.value = []
    receivedTotal.value = 0
    receivedSummary.value = null
    receivedError.value = true
    receivedErrorMessage.value = error?.message || '商家收到的评价加载失败'

    if (!error?.isMessageShown) {
      ElMessage.error(receivedErrorMessage.value)
    }
  } finally {
    receivedLoading.value = false
  }
}

function handleTaskPageChange(nextPage) {
  taskPage.value = nextPage
  loadTasks()
}

function handleReceivedPageChange(nextPage) {
  receivedPage.value = nextPage
  loadReceived()
}

function openReviewDialog(task) {
  reviewTarget.value = task
  reviewForm.rating = 5
  reviewForm.content = ''
  reviewVisible.value = true
}

async function submitReview() {
  if (reviewSubmitting.value || !reviewTarget.value) {
    return
  }

  if (!reviewForm.rating || reviewForm.rating < 1) {
    ElMessage.warning('请选择 1 到 5 星评分')
    return
  }

  reviewSubmitting.value = true

  try {
    const body = await createMerchantReview({
      orderItemId: reviewTarget.value.orderItemId,
      rating: reviewForm.rating,
      content: reviewForm.content.trim() || null,
    })

    ElMessage.success(body?.message || '评价买家成功')
    reviewVisible.value = false
    await Promise.all([loadTasks(), loadReceived()])
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '评价买家失败，请稍后重试')
    }
  } finally {
    reviewSubmitting.value = false
  }
}

onMounted(() => {
  loadTasks()
  loadReceived()
})
</script>

<template>
  <div class="merchant-reviews-page">
    <div class="reviews-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" @click="router.push({ name: 'merchantOrders' })">
        订单管理
      </el-button>
      <el-button
        link
        type="primary"
        :loading="taskLoading"
        @click="loadTasks(); loadReceived()"
      >
        刷新
      </el-button>
    </div>

    <el-card class="reviews-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span class="card-title">待评价买家</span>
          <span class="card-count">共 {{ taskTotal }} 条</span>
        </div>
      </template>

      <el-result
        v-if="merchantError"
        icon="warning"
        title="需要有效的商家身份"
        :sub-title="taskErrorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="router.push({ name: 'merchantApply' })">
            前往商家入驻
          </el-button>
        </template>
      </el-result>

      <el-result
        v-else-if="taskError"
        icon="error"
        title="待评价买家加载失败"
        :sub-title="taskErrorMessage"
      >
        <template #extra>
          <el-button type="primary" :loading="taskLoading" @click="loadTasks">重试</el-button>
        </template>
      </el-result>

      <template v-else>
        <el-empty v-if="!taskLoading && tasks.length === 0" description="暂无可评价的买家交易" />

        <template v-else>
          <el-table v-loading="taskLoading" :data="tasks" border>
            <el-table-column label="子订单号" min-width="180">
              <template #default="{ row }">{{ row.subOrderNo || '-' }}</template>
            </el-table-column>

            <el-table-column label="商品" min-width="180">
              <template #default="{ row }">{{ row.productName || '-' }}</template>
            </el-table-column>

            <el-table-column label="买家" width="140">
              <template #default="{ row }">{{ row.buyerName || '-' }}</template>
            </el-table-column>

            <el-table-column label="完成时间" width="180">
              <template #default="{ row }">{{ formatDateTime(row.completedAt) }}</template>
            </el-table-column>

            <el-table-column label="评价状态" width="150">
              <template #default="{ row }">
                <template v-if="row.reviewed">
                  <el-tag type="success" size="small">已评价</el-tag>
                  <el-rate
                    class="inline-rate"
                    :model-value="row.rating"
                    disabled
                    size="small"
                  />
                </template>
                <el-tag v-else type="warning" size="small">待评价</el-tag>
              </template>
            </el-table-column>

            <el-table-column label="操作" width="110" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="!row.reviewed"
                  type="primary"
                  link
                  @click="openReviewDialog(row)"
                >
                  评价买家
                </el-button>
                <span v-else class="muted-text">已完成</span>
              </template>
            </el-table-column>
          </el-table>

          <el-pagination
            class="reviews-pagination"
            background
            layout="total, prev, pager, next"
            :total="taskTotal"
            :page-size="PAGE_SIZE"
            :current-page="taskPage"
            :disabled="taskLoading"
            @current-change="handleTaskPageChange"
          />
        </template>
      </template>

      <p v-if="!merchantError && !taskError" class="reviews-tip">
        仅可评价已完成收货、未申请退货且未评价过的买家交易。
      </p>
    </el-card>

    <el-card class="reviews-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span class="card-title">买家对我的评价</span>
          <span class="card-count">共 {{ receivedTotal }} 条</span>
        </div>
      </template>

      <div class="summary-grid">
        <div class="summary-item">
          <span class="summary-label">商家满意度</span>
          <span class="summary-value">
            {{ hasValidReviews ? `${satisfactionRate}%` : '暂无评价数据' }}
          </span>
          <span class="summary-tip">有效评价平均星级 ÷ 5</span>
        </div>
        <div class="summary-item">
          <span class="summary-label">星级均值</span>
          <span class="summary-value">
            {{ hasValidReviews ? averageRating : '暂无评价数据' }}
          </span>
          <span class="summary-tip">不代表满意度</span>
        </div>
        <div class="summary-item">
          <span class="summary-label">有效评价</span>
          <span class="summary-value">{{ receivedSummary?.validReviewCount ?? 0 }}</span>
          <span class="summary-tip">共 {{ receivedSummary?.reviewCount ?? 0 }} 条</span>
        </div>
      </div>

      <el-result
        v-if="receivedError"
        icon="error"
        title="评价加载失败"
        :sub-title="receivedErrorMessage"
      >
        <template #extra>
          <el-button type="primary" :loading="receivedLoading" @click="loadReceived">
            重试
          </el-button>
        </template>
      </el-result>

      <template v-else>
        <el-empty
          v-if="!receivedLoading && received.length === 0"
          description="还没有收到买家评价"
        />

        <template v-else>
          <div class="review-list" v-loading="receivedLoading">
            <div v-for="review in received" :key="review.id" class="review-item">
              <div class="review-head">
                <span class="review-user">{{ review.reviewerName || '匿名买家' }}</span>
                <el-rate :model-value="review.rating" disabled size="small" />
                <el-tag v-if="review.valid === false" type="info" size="small">退款交易</el-tag>
                <span class="review-time">{{ formatDateTime(review.createdAt) }}</span>
              </div>
              <div class="review-product">商品：{{ review.productName || '-' }}</div>
              <p class="review-content">{{ review.content || '买家未填写评价内容' }}</p>
            </div>
          </div>

          <el-pagination
            class="reviews-pagination"
            background
            layout="total, prev, pager, next"
            :total="receivedTotal"
            :page-size="PAGE_SIZE"
            :current-page="receivedPage"
            :disabled="receivedLoading"
            @current-change="handleReceivedPageChange"
          />
        </template>
      </template>
    </el-card>

    <el-dialog v-model="reviewVisible" title="评价买家" width="480px">
      <p class="dialog-product">
        商品：{{ reviewTarget?.productName || '-' }} / 买家：{{ reviewTarget?.buyerName || '-' }}
      </p>

      <el-form label-width="70px">
        <el-form-item label="评分" required>
          <el-rate v-model="reviewForm.rating" :max="5" show-score score-template="{value} 星" />
        </el-form-item>

        <el-form-item label="评价内容">
          <el-input
            v-model="reviewForm.content"
            type="textarea"
            :rows="4"
            maxlength="1000"
            show-word-limit
            placeholder="请描述该买家的交易表现（选填）"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="reviewVisible = false">取消</el-button>
        <el-button type="primary" :loading="reviewSubmitting" @click="submitReview">
          提交评价
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.merchant-reviews-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.reviews-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1000px;
  width: 100%;
  margin: 0 auto;
}

.reviews-card {
  max-width: 1000px;
  width: 100%;
  margin: 0 auto;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.card-title {
  font-size: 16px;
  font-weight: 600;
}

.card-count {
  color: #909399;
  font-size: 13px;
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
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
  font-size: 24px;
  font-weight: 700;
}

.summary-tip {
  color: #c0c4cc;
  font-size: 12px;
}

.inline-rate {
  margin-left: 6px;
  vertical-align: middle;
}

.muted-text {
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

.reviews-tip {
  margin: 12px 0 0;
  color: #909399;
  font-size: 12px;
}

.dialog-product {
  margin: 0 0 12px;
  color: #606266;
  font-size: 13px;
  word-break: break-all;
}
</style>
