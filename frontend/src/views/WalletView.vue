<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getWallet, getWalletRecords } from '../api/wallet'
import { formatAmount, formatDateTime } from '../utils/order'

const router = useRouter()

// 与后端实际写入 wallet_record.record_type 的类型一致
const RECORD_TYPE_LABELS = {
  ADMIN_RECHARGE: '管理员充值',
  PAY: '商品消费',
  MERCHANT_INCOME: '商家结算收入',
  RETURN_REFUND: '退货退款',
  RETURN_CLAWBACK: '退货冲正扣回',
}

const PAGE_SIZE_OPTIONS = [10, 20, 50]

const balance = ref(null)
const balanceLoading = ref(false)
const balanceError = ref('')
const lastRefreshedAt = ref('')

const records = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const recordsLoading = ref(false)
const recordsError = ref('')

let balanceSeq = 0
let recordsSeq = 0
let autoRefreshAt = 0

const balanceText = computed(() => formatAmount(balance.value))
const currentPage = computed(() => Number(page.value) || 1)
const totalRecords = computed(() => Number(total.value) || 0)

function recordTypeText(type) {
  return RECORD_TYPE_LABELS[type] || '其他资金变动'
}

function isKnownType(type) {
  return Object.prototype.hasOwnProperty.call(RECORD_TYPE_LABELS, type)
}

function amountNumber(record) {
  const value = Number(record?.amount)

  return Number.isFinite(value) ? value : 0
}

function isIncome(record) {
  return amountNumber(record) >= 0
}

function directionText(record) {
  return isIncome(record) ? '收入' : '支出'
}

function amountText(record) {
  const value = amountNumber(record)

  if (value > 0) {
    return `+${formatAmount(value)}`
  }

  return formatAmount(value)
}

async function loadBalance(options = {}) {
  const { silent = false } = options
  const seq = ++balanceSeq

  if (!silent) {
    balanceLoading.value = true
  }

  balanceError.value = ''

  try {
    const data = await getWallet()

    if (seq !== balanceSeq) {
      return
    }

    balance.value = data?.balance ?? 0
    lastRefreshedAt.value = new Date().toLocaleString('zh-CN', { hour12: false })
  } catch (error) {
    if (seq !== balanceSeq) {
      return
    }

    balanceError.value = error.message || '钱包余额加载失败，请稍后重试'
  } finally {
    if (seq === balanceSeq && !silent) {
      balanceLoading.value = false
    }
  }
}

async function loadRecords() {
  const seq = ++recordsSeq

  recordsLoading.value = true
  recordsError.value = ''

  try {
    const data = await getWalletRecords({
      page: page.value,
      size: size.value,
    })

    if (seq !== recordsSeq) {
      return
    }

    records.value = Array.isArray(data?.list) ? data.list : []
    total.value = Number(data?.total) || 0
  } catch (error) {
    if (seq !== recordsSeq) {
      return
    }

    records.value = []
    total.value = 0
    recordsError.value = error.message || '钱包流水加载失败，请稍后重试'
  } finally {
    if (seq === recordsSeq) {
      recordsLoading.value = false
    }
  }
}

function handleManualRefresh() {
  loadBalance()
  loadRecords()
}

function handleRetryBalance() {
  loadBalance()
}

function handleRetryRecords() {
  loadRecords()
}

function handlePageChange(nextPage) {
  page.value = nextPage
  loadRecords()
}

function handleSizeChange(nextSize) {
  size.value = nextSize
  page.value = 1
  loadRecords()
}

function scrollToRecords() {
  const target = document.getElementById('wallet-records')

  if (target) {
    target.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }
}

// 页面重新获得焦点或由后台切回前台时，以后端最新结果刷新，避免展示过期余额
function handleWindowActive() {
  if (document.visibilityState === 'hidden') {
    return
  }

  const now = Date.now()

  if (now - autoRefreshAt < 10000) {
    return
  }

  autoRefreshAt = now
  loadBalance({ silent: true })
  loadRecords()
}

onMounted(() => {
  loadBalance()
  loadRecords()

  window.addEventListener('focus', handleWindowActive)
  document.addEventListener('visibilitychange', handleWindowActive)
})

onBeforeUnmount(() => {
  window.removeEventListener('focus', handleWindowActive)
  document.removeEventListener('visibilitychange', handleWindowActive)
})
</script>

<template>
  <div class="wallet-page">
    <header class="wallet-topbar">
      <el-button link type="primary" @click="router.push({ name: 'home' })">
        返回首页
      </el-button>
      <el-button link type="primary" @click="router.push({ name: 'profile' })">
        个人中心
      </el-button>
    </header>

    <el-card class="wallet-card" shadow="never">
      <div class="wallet-header">
        <div>
          <h1>我的钱包</h1>
          <p>余额由后端实时查询，仅展示本人账户</p>
        </div>
        <el-tag type="info" effect="plain">
          最近刷新：{{ lastRefreshedAt || '尚未刷新' }}
        </el-tag>
      </div>

      <div class="balance-panel" v-loading="balanceLoading">
        <template v-if="balanceError">
          <div class="balance-error">
            <p>{{ balanceError }}</p>
            <el-button type="primary" size="small" @click="handleRetryBalance">
              重新加载
            </el-button>
          </div>
        </template>
        <template v-else>
          <div class="balance-label">当前余额（元）</div>
          <div class="balance-value">¥ {{ balanceText }}</div>
          <div class="balance-tip">
            金额保留两位小数，刷新前请勿以历史页面数据为准
          </div>
        </template>
      </div>

      <div class="balance-actions">
        <el-button type="primary" :loading="balanceLoading" @click="handleManualRefresh">
          刷新余额
        </el-button>
        <el-button @click="scrollToRecords">查看钱包流水</el-button>
      </div>
    </el-card>

    <el-card id="wallet-records" class="wallet-card" shadow="never">
      <div class="wallet-header">
        <div>
          <h2>钱包流水</h2>
          <p>默认按发生时间倒序，收入与支出分别标识</p>
        </div>
        <el-button link type="primary" :loading="recordsLoading" @click="handleRetryRecords">
          刷新流水
        </el-button>
      </div>

      <el-alert
        v-if="recordsError"
        class="records-alert"
        type="error"
        :title="recordsError"
        :closable="false"
        show-icon
      >
        <template #default>
          <el-button type="primary" size="small" @click="handleRetryRecords">
            重试
          </el-button>
        </template>
      </el-alert>

      <el-empty
        v-else-if="!recordsLoading && records.length === 0"
        description="暂无钱包流水"
      />

      <div v-else class="record-list" v-loading="recordsLoading">
        <div v-for="record in records" :key="record.id" class="record-item">
          <div class="record-main">
            <div class="record-type">
              <el-tag size="small" :type="isIncome(record) ? 'success' : 'danger'">
                {{ directionText(record) }}
              </el-tag>
              <span class="record-type-text">{{ recordTypeText(record.recordType) }}</span>
              <span v-if="!isKnownType(record.recordType)" class="record-raw-type">
                原始类型：{{ record.recordType || '-' }}
              </span>
            </div>
            <div
              class="record-amount"
              :class="isIncome(record) ? 'record-amount--income' : 'record-amount--expense'"
            >
              {{ amountText(record) }} 元
            </div>
          </div>

          <div class="record-meta">
            <span>时间：{{ formatDateTime(record.createdAt) }}</span>
            <span>业务说明：{{ record.description || '无' }}</span>
            <span v-if="record.orderId">关联订单号：{{ record.orderId }}</span>
            <span v-if="record.businessNo">业务单号：{{ record.businessNo }}</span>
          </div>
        </div>
      </div>

      <div v-if="!recordsError && records.length > 0" class="records-pagination">
        <span class="records-total">
          共 {{ totalRecords }} 条，第 {{ currentPage }} / {{ Math.max(1, Math.ceil(totalRecords / size)) }} 页
        </span>
        <el-pagination
          background
          layout="sizes, prev, pager, next"
          :total="totalRecords"
          :page-sizes="PAGE_SIZE_OPTIONS"
          :page-size="size"
          :current-page="currentPage"
          :disabled="recordsLoading"
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.wallet-page {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  min-height: 100%;
  padding: 24px 16px 40px;
}

.wallet-topbar {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  width: 100%;
  max-width: 860px;
}

.wallet-card {
  width: 100%;
  max-width: 860px;
}

.wallet-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}

.wallet-header h1,
.wallet-header h2 {
  margin: 0 0 8px;
  font-size: 22px;
}

.wallet-header p {
  margin: 0;
  color: #606266;
  font-size: 13px;
}

.balance-panel {
  padding: 20px;
  background: linear-gradient(135deg, #f5f7fa, #eef3ff);
  border-radius: 10px;
}

.balance-label {
  color: #909399;
  font-size: 13px;
}

.balance-value {
  margin: 8px 0;
  color: #303133;
  font-size: 34px;
  font-weight: 700;
  word-break: break-all;
}

.balance-tip {
  color: #909399;
  font-size: 12px;
}

.balance-error {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
  color: #f56c6c;
}

.balance-error p {
  margin: 0;
}

.balance-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
}

.records-alert {
  margin-bottom: 12px;
}

.record-list {
  display: flex;
  flex-direction: column;
}

.record-item {
  padding: 14px 0;
  border-bottom: 1px solid #f0f2f5;
}

.record-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.record-type {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.record-type-text {
  font-weight: 600;
  color: #303133;
}

.record-raw-type {
  color: #c0c4cc;
  font-size: 12px;
}

.record-amount {
  font-size: 18px;
  font-weight: 700;
  white-space: nowrap;
}

.record-amount--income {
  color: #67c23a;
}

.record-amount--expense {
  color: #f56c6c;
}

.record-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: 8px;
  color: #909399;
  font-size: 12px;
  word-break: break-word;
}

.records-pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 16px;
}

.records-total {
  color: #606266;
  font-size: 13px;
}

@media (max-width: 600px) {
  .wallet-page {
    padding: 16px 12px 32px;
  }

  .wallet-header {
    flex-direction: column;
    gap: 8px;
  }

  .balance-value {
    font-size: 26px;
  }

  .record-main {
    flex-direction: column;
    align-items: flex-start;
    gap: 6px;
  }

  .records-pagination {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
