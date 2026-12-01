<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getPointsAccount, getPointsRecords } from '../api/points'
import { formatDateTime } from '../utils/order'

const router = useRouter()

const PAGE_SIZE = 10

const loading = ref(false)
const recordsLoading = ref(false)
const account = ref(null)
const recordData = ref(null)
const page = ref(1)

const records = computed(
  () => (Array.isArray(recordData.value?.list) ? recordData.value.list : [])
)

const total = computed(() => Number(recordData.value?.total ?? 0))

const balance = computed(() => Number(account.value?.balance ?? 0))

const availablePoints = computed(
  () => Number(account.value?.availablePoints ?? 0)
)

const negative = computed(
  () => account.value?.negative === true || balance.value < 0
)

const RECORD_TYPE_LABELS = {
  ORDER_POINTS_GRANT: '确认收货发放积分',
  ORDER_POINTS_DEDUCT: '订单积分抵扣',
  RETURN_POINTS_REFUND: '退款返还积分',
  RETURN_POINTS_CLAWBACK: '退款扣回积分',
}

function recordTypeLabel(type) {
  return RECORD_TYPE_LABELS[type] || type || '积分变动'
}

function pointsClass(points) {
  return Number(points) >= 0 ? 'points-positive' : 'points-negative'
}

function formatPoints(points) {
  const value = Number(points) || 0

  return value > 0 ? `+${value}` : String(value)
}

async function loadAccount() {
  loading.value = true

  try {
    account.value = await getPointsAccount()
  } catch {
    account.value = null
  } finally {
    loading.value = false
  }
}

async function loadRecords() {
  recordsLoading.value = true

  try {
    recordData.value = await getPointsRecords({
      page: page.value,
      size: PAGE_SIZE,
    })
  } catch {
    recordData.value = null
  } finally {
    recordsLoading.value = false
  }
}

function handlePageChange(nextPage) {
  page.value = nextPage
  loadRecords()
}

onMounted(() => {
  loadAccount()
  loadRecords()
})
</script>

<template>
  <div class="points-page">
    <el-card class="points-card" shadow="never" v-loading="loading">
      <div class="points-header">
        <div>
          <h1>我的积分</h1>
          <p>积分可在订单支付时抵扣，100 积分抵扣 1 元，须为 100 的整数倍</p>
        </div>
        <el-button link type="primary" @click="router.push({ name: 'profile' })">
          返回个人中心
        </el-button>
      </div>

      <div class="points-summary">
        <div class="summary-item primary">
          <span class="summary-label">当前积分余额</span>
          <span class="summary-value">{{ balance }}</span>
          <span class="summary-tip">有符号余额，可为负</span>
        </div>
        <div class="summary-item">
          <span class="summary-label">可用积分</span>
          <span class="summary-value">{{ availablePoints }}</span>
          <span class="summary-tip">max(余额, 0)</span>
        </div>
        <div class="summary-item">
          <span class="summary-label">状态</span>
          <span class="summary-value" :class="{ 'negative-text': negative }">
            {{ negative ? '欠积分' : '正常' }}
          </span>
          <span class="summary-tip">
            {{ negative ? '后续获得积分会优先抵消负数' : '支付订单时可用于抵扣现金' }}
          </span>
        </div>
      </div>

      <el-alert
        v-if="negative"
        class="points-alert"
        type="warning"
        :closable="false"
        show-icon
        title="当前积分余额为负，可用积分为 0"
        description="负余额不影响账户使用，后续获得的积分将优先抵消欠积分。"
      />
    </el-card>

    <el-card class="points-card" shadow="never">
      <div class="points-header">
        <div>
          <h1>积分流水</h1>
          <p>按时间倒序展示，每页 {{ PAGE_SIZE }} 条</p>
        </div>
        <el-tag type="info">共 {{ total }} 条</el-tag>
      </div>

      <el-empty
        v-if="!recordsLoading && records.length === 0"
        description="暂无积分流水"
      />

      <div v-else class="record-list" v-loading="recordsLoading">
        <div v-for="record in records" :key="record.id" class="record-item">
          <div class="record-main">
            <div class="record-title">
              <span>{{ recordTypeLabel(record.recordType) }}</span>
              <span class="record-points" :class="pointsClass(record.points)">
                {{ formatPoints(record.points) }}
              </span>
            </div>
            <p class="record-desc">{{ record.description || '无说明' }}</p>
            <div class="record-meta">
              <span>余额 {{ record.balanceBefore ?? '-' }} → {{ record.balanceAfter ?? '-' }}</span>
              <span>{{ formatDateTime(record.createdAt) }}</span>
            </div>
          </div>
        </div>
      </div>

      <el-pagination
        v-if="total > PAGE_SIZE"
        class="points-pagination"
        background
        layout="total, prev, pager, next"
        :total="total"
        :page-size="PAGE_SIZE"
        :current-page="page"
        :disabled="recordsLoading"
        @current-change="handlePageChange"
      />
    </el-card>
  </div>
</template>

<style scoped>
.points-page {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  min-height: 100%;
  padding: 32px 16px;
  box-sizing: border-box;
}

.points-card {
  width: 100%;
  max-width: 720px;
  box-sizing: border-box;
}

.points-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}

.points-header h1 {
  margin: 0 0 8px;
  font-size: 22px;
}

.points-header p {
  margin: 0;
  color: #606266;
  font-size: 13px;
}

.points-summary {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 12px;
}

.summary-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px;
  background: #f5f7fa;
  border-radius: 8px;
  min-width: 0;
}

.summary-item.primary {
  background: #ecf5ff;
}

.summary-label {
  color: #909399;
  font-size: 13px;
}

.summary-value {
  color: #303133;
  font-size: 24px;
  font-weight: 700;
  word-break: break-all;
}

.negative-text {
  color: #e6a23c;
  font-size: 20px;
}

.summary-tip {
  color: #c0c4cc;
  font-size: 12px;
}

.points-alert {
  margin-top: 16px;
}

.record-list {
  display: flex;
  flex-direction: column;
}

.record-item {
  padding: 14px 0;
  border-bottom: 1px solid #f0f2f5;
}

.record-item:last-child {
  border-bottom: none;
}

.record-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-weight: 600;
  color: #303133;
}

.record-points {
  font-size: 18px;
  white-space: nowrap;
}

.points-positive {
  color: #67c23a;
}

.points-negative {
  color: #f56c6c;
}

.record-desc {
  margin: 6px 0;
  color: #606266;
  font-size: 13px;
  line-height: 1.6;
  word-break: break-word;
}

.record-meta {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 8px;
  color: #909399;
  font-size: 12px;
}

.points-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}

@media (max-width: 480px) {
  .points-page {
    padding: 16px 12px;
  }

  .points-header {
    flex-direction: column;
    gap: 8px;
  }

  .summary-value {
    font-size: 20px;
  }

  .points-pagination {
    justify-content: center;
  }
}
</style>
