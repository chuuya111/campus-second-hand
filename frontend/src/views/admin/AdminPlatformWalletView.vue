<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  getPlatformFeeRecords,
  getPlatformFlows,
  getPlatformWallet,
} from '../../api/adminPlatform'
import { formatAmount, formatDateTime } from '../../utils/order'

const router = useRouter()

const FLOW_TYPE_LABELS = {
  ORDER_PAYMENT: '买家支付入账',
  MERCHANT_SETTLEMENT: '商家结算出账',
  PLATFORM_ADJUSTMENT: '平台调整',
}

const PAGE_SIZE = 10

const summary = ref(null)
const summaryLoading = ref(false)
const summaryError = ref('')

const feeRecords = ref([])
const feeTotal = ref(0)
const feePage = ref(1)
const feeLoading = ref(false)
const feeError = ref('')

const flows = ref([])
const flowTotal = ref(0)
const flowPage = ref(1)
const flowLoading = ref(false)
const flowError = ref('')

const balanceText = computed(() => formatAmount(summary.value?.balance))
const totalFeeText = computed(() => formatAmount(summary.value?.totalFeeIncome))
const monthFeeText = computed(() => formatAmount(summary.value?.monthFeeIncome))
const todayFeeText = computed(() => formatAmount(summary.value?.todayFeeIncome))

const feeTotalPages = computed(
  () => Math.max(1, Math.ceil((Number(feeTotal.value) || 0) / PAGE_SIZE))
)
const flowTotalPages = computed(
  () => Math.max(1, Math.ceil((Number(flowTotal.value) || 0) / PAGE_SIZE))
)

function flowTypeText(type) {
  return FLOW_TYPE_LABELS[type] || type || '其他流水'
}

function feeRateText(rate) {
  const value = Number(rate)

  if (!Number.isFinite(value)) {
    return '-'
  }

  return `${(value * 100).toFixed(2)}%`
}

function amountWithSign(amount) {
  const value = Number(amount)

  if (!Number.isFinite(value)) {
    return '0.00'
  }

  return value > 0 ? `+${formatAmount(value)}` : formatAmount(value)
}

function isIncome(amount) {
  return Number(amount) >= 0
}

async function loadSummary() {
  summaryLoading.value = true
  summaryError.value = ''

  try {
    summary.value = await getPlatformWallet()
  } catch (error) {
    summary.value = null
    summaryError.value = error?.message || '平台钱包加载失败'
  } finally {
    summaryLoading.value = false
  }
}

async function loadFeeRecords() {
  feeLoading.value = true
  feeError.value = ''

  try {
    const data = await getPlatformFeeRecords({
      page: feePage.value,
      size: PAGE_SIZE,
    })

    feeRecords.value = Array.isArray(data?.list) ? data.list : []
    feeTotal.value = Number(data?.total) || 0
  } catch (error) {
    feeRecords.value = []
    feeTotal.value = 0
    feeError.value = error?.message || '手续费明细加载失败'
  } finally {
    feeLoading.value = false
  }
}

async function loadFlows() {
  flowLoading.value = true
  flowError.value = ''

  try {
    const data = await getPlatformFlows({
      page: flowPage.value,
      size: PAGE_SIZE,
    })

    flows.value = Array.isArray(data?.list) ? data.list : []
    flowTotal.value = Number(data?.total) || 0
  } catch (error) {
    flows.value = []
    flowTotal.value = 0
    flowError.value = error?.message || '平台资金流水加载失败'
  } finally {
    flowLoading.value = false
  }
}

function refreshAll() {
  loadSummary()
  loadFeeRecords()
  loadFlows()
}

function handleFeePageChange(nextPage) {
  feePage.value = nextPage
  loadFeeRecords()
}

function handleFlowPageChange(nextPage) {
  flowPage.value = nextPage
  loadFlows()
}

onMounted(refreshAll)
</script>

<template>
  <div class="platform-page">
    <div class="admin-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" @click="refreshAll">刷新</el-button>
      <span class="admin-tip-inline">
        本页为平台运营账户视图，余额与流水不进入管理员个人钱包
      </span>
    </div>

    <el-alert
      v-if="summaryError"
      type="error"
      :title="summaryError"
      :closable="false"
      show-icon
    >
      <template #default>
        <el-button size="small" type="primary" @click="loadSummary">重试</el-button>
      </template>
    </el-alert>

    <div v-else class="summary-grid" v-loading="summaryLoading">
      <el-card class="summary-card" shadow="never">
        <div class="summary-label">平台账户余额（元）</div>
        <div class="summary-value">¥ {{ balanceText }}</div>
        <div class="summary-hint">{{ summary?.accountName || '平台账户' }}</div>
      </el-card>

      <el-card class="summary-card" shadow="never">
        <div class="summary-label">累计手续费收入（元）</div>
        <div class="summary-value">¥ {{ totalFeeText }}</div>
        <div class="summary-hint">来自已结算订单快照</div>
      </el-card>

      <el-card class="summary-card" shadow="never">
        <div class="summary-label">本月手续费收入（元）</div>
        <div class="summary-value">¥ {{ monthFeeText }}</div>
        <div class="summary-hint">按结算时间统计</div>
      </el-card>

      <el-card class="summary-card" shadow="never">
        <div class="summary-label">今日手续费收入（元）</div>
        <div class="summary-value">¥ {{ todayFeeText }}</div>
        <div class="summary-hint">
          更新于 {{ formatDateTime(summary?.updatedAt) }}
        </div>
      </el-card>
    </div>

    <el-card class="admin-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">平台手续费明细</span>
          <span class="admin-count">共 {{ feeTotal }} 笔</span>
        </div>
      </template>

      <el-alert
        v-if="feeError"
        type="error"
        :title="feeError"
        :closable="false"
        show-icon
      >
        <template #default>
          <el-button size="small" type="primary" @click="loadFeeRecords">重试</el-button>
        </template>
      </el-alert>

      <el-empty
        v-else-if="!feeLoading && feeRecords.length === 0"
        description="暂无手续费记录"
      />

      <template v-else>
        <el-table v-loading="feeLoading" :data="feeRecords" border>
          <el-table-column prop="orderNo" label="主订单号" min-width="170">
            <template #default="{ row }">{{ row.orderNo || '-' }}</template>
          </el-table-column>
          <el-table-column prop="subOrderNo" label="子订单号" min-width="170">
            <template #default="{ row }">{{ row.subOrderNo || '-' }}</template>
          </el-table-column>
          <el-table-column prop="shopName" label="商家" min-width="140">
            <template #default="{ row }">{{ row.shopName || '-' }}</template>
          </el-table-column>
          <el-table-column label="结算金额（元）" width="130" align="right">
            <template #default="{ row }">{{ formatAmount(row.totalAmount) }}</template>
          </el-table-column>
          <el-table-column label="费率快照" width="100" align="right">
            <template #default="{ row }">{{ feeRateText(row.feeRate) }}</template>
          </el-table-column>
          <el-table-column label="手续费（元）" width="120" align="right">
            <template #default="{ row }">
              <span class="fee-amount">{{ formatAmount(row.feeAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="商家结算（元）" width="130" align="right">
            <template #default="{ row }">{{ formatAmount(row.sellerAmount) }}</template>
          </el-table-column>
          <el-table-column label="结算时间" width="180">
            <template #default="{ row }">{{ formatDateTime(row.settledAt) }}</template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <span>
            共 {{ feeTotal }} 条，第 {{ feePage }} / {{ feeTotalPages }} 页
          </span>
          <el-pagination
            background
            layout="prev, pager, next"
            :total="feeTotal"
            :page-size="PAGE_SIZE"
            :current-page="feePage"
            :disabled="feeLoading"
            @current-change="handleFeePageChange"
          />
        </div>
      </template>
    </el-card>

    <el-card class="admin-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">平台资金流水</span>
          <span class="admin-count">共 {{ flowTotal }} 条</span>
        </div>
      </template>

      <el-alert
        v-if="flowError"
        type="error"
        :title="flowError"
        :closable="false"
        show-icon
      >
        <template #default>
          <el-button size="small" type="primary" @click="loadFlows">重试</el-button>
        </template>
      </el-alert>

      <el-empty
        v-else-if="!flowLoading && flows.length === 0"
        description="暂无平台资金流水"
      />

      <template v-else>
        <el-table v-loading="flowLoading" :data="flows" border>
          <el-table-column prop="id" label="流水 ID" width="100" />
          <el-table-column label="类型" width="150">
            <template #default="{ row }">
              <el-tag size="small" :type="isIncome(row.amount) ? 'success' : 'warning'">
                {{ flowTypeText(row.recordType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="orderNo" label="关联订单号" min-width="170">
            <template #default="{ row }">{{ row.orderNo || '-' }}</template>
          </el-table-column>
          <el-table-column label="金额（元）" width="130" align="right">
            <template #default="{ row }">
              <span :class="isIncome(row.amount) ? 'flow-income' : 'flow-expense'">
                {{ amountWithSign(row.amount) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="变动前余额" width="130" align="right">
            <template #default="{ row }">{{ formatAmount(row.balanceBefore) }}</template>
          </el-table-column>
          <el-table-column label="变动后余额" width="130" align="right">
            <template #default="{ row }">{{ formatAmount(row.balanceAfter) }}</template>
          </el-table-column>
          <el-table-column prop="description" label="说明" min-width="220">
            <template #default="{ row }">{{ row.description || '-' }}</template>
          </el-table-column>
          <el-table-column label="时间" width="180">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <span>
            共 {{ flowTotal }} 条，第 {{ flowPage }} / {{ flowTotalPages }} 页
          </span>
          <el-pagination
            background
            layout="prev, pager, next"
            :total="flowTotal"
            :page-size="PAGE_SIZE"
            :current-page="flowPage"
            :disabled="flowLoading"
            @current-change="handleFlowPageChange"
          />
        </div>
      </template>

      <p class="admin-tip">
        手续费收入来自 settlement_record 结算快照，不单独写入平台流水；平台余额、手续费与流水的核对方式见页面说明。
      </p>
    </el-card>
  </div>
</template>

<style scoped>
.platform-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.admin-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  max-width: 1200px;
  width: 100%;
  margin: 0 auto;
}

.admin-tip-inline {
  color: #909399;
  font-size: 12px;
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 12px;
  max-width: 1200px;
  width: 100%;
  margin: 0 auto;
}

.summary-card {
  border-radius: 12px;
}

.summary-label {
  color: #606266;
  font-size: 13px;
}

.summary-value {
  margin-top: 8px;
  color: #303133;
  font-size: 24px;
  font-weight: 700;
}

.summary-hint {
  margin-top: 6px;
  color: #909399;
  font-size: 12px;
}

.admin-card {
  max-width: 1200px;
  width: 100%;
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

.fee-amount {
  color: #e6a23c;
  font-weight: 600;
}

.flow-income {
  color: #67c23a;
  font-weight: 600;
}

.flow-expense {
  color: #f56c6c;
  font-weight: 600;
}

.pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
  color: #909399;
  font-size: 12px;
}

.admin-tip {
  margin: 12px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}
</style>
