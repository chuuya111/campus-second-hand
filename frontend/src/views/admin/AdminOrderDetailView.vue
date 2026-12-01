<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getAdminOrderDetail } from '../../api/adminOrder'
import {
  formatAmount,
  formatDateTime,
  orderStatusTagType,
  orderStatusText,
} from '../../utils/order'

const route = useRoute()
const router = useRouter()

const REFUND_STATUS_TEXT = {
  NONE: '无退款',
  PENDING: '退款待审核',
  APPROVED: '退款已通过',
  REJECTED: '退款已拒绝',
}

const SETTLEMENT_STATUS_TEXT = {
  SETTLED: '已结算',
  UNSETTLED: '未结算',
}

const detail = ref(null)
const loading = ref(false)
const loadError = ref('')

function feeRateText(rate) {
  const value = Number(rate)

  if (!Number.isFinite(value)) {
    return '-'
  }

  return `${(value * 100).toFixed(2)}%`
}

function refundText(status) {
  return REFUND_STATUS_TEXT[status] || (status || '无退款')
}

function refundTagType(status) {
  if (status === 'PENDING') {
    return 'warning'
  }

  if (status === 'APPROVED') {
    return 'danger'
  }

  if (status === 'REJECTED') {
    return 'info'
  }

  return 'success'
}

function settlementText(status) {
  return SETTLEMENT_STATUS_TEXT[status] || (status || '未结算')
}

function settlementTagType(status) {
  return status === 'SETTLED' ? 'success' : 'info'
}

function amountOrDash(value) {
  return value === null || value === undefined ? '-' : formatAmount(value)
}

async function loadDetail() {
  loading.value = true
  loadError.value = ''

  try {
    detail.value = await getAdminOrderDetail(route.params.id)
  } catch (error) {
    detail.value = null
    loadError.value = error?.message || '订单详情加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

onMounted(loadDetail)
</script>

<template>
  <div class="admin-order-detail-page">
    <div class="admin-topbar">
      <el-button link @click="router.push({ name: 'adminOrders' })">返回订单列表</el-button>
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" :loading="loading" @click="loadDetail">刷新</el-button>
    </div>

    <el-card class="admin-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">平台订单详情</span>
          <el-tag v-if="detail" size="small" :type="orderStatusTagType(detail.status)">
            {{ orderStatusText(detail.status) }}
          </el-tag>
        </div>
      </template>

      <el-alert
        v-if="loadError"
        type="error"
        :title="loadError"
        :closable="false"
        show-icon
      >
        <template #default>
          <el-button size="small" type="primary" @click="loadDetail">重试</el-button>
        </template>
      </el-alert>

      <div v-else v-loading="loading">
        <template v-if="detail">
          <el-descriptions :column="2" border class="detail-block">
            <el-descriptions-item label="主订单号">
              {{ detail.orderNo || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="订单状态">
              {{ orderStatusText(detail.status) }}
            </el-descriptions-item>
            <el-descriptions-item label="买家">
              {{ detail.buyerName || '-' }}（ID：{{ detail.buyerId ?? '-' }}）
            </el-descriptions-item>
            <el-descriptions-item label="订单金额">
              ¥ {{ formatAmount(detail.totalAmount) }}
            </el-descriptions-item>
            <el-descriptions-item label="下单时间">
              {{ formatDateTime(detail.createdAt) }}
            </el-descriptions-item>
            <el-descriptions-item label="支付时间">
              {{ formatDateTime(detail.paidAt) }}
            </el-descriptions-item>
            <el-descriptions-item label="收货完成时间">
              {{ formatDateTime(detail.completedAt) }}
            </el-descriptions-item>
            <el-descriptions-item label="买家侧移除标记">
              {{ detail.buyerRemoved === 1 ? '已移除（仅买家列表隐藏）' : '未移除' }}
            </el-descriptions-item>
          </el-descriptions>

          <el-empty
            v-if="!detail.subOrders || detail.subOrders.length === 0"
            description="该订单暂无商家子订单"
          />

          <el-collapse v-else class="sub-order-block">
            <el-collapse-item
              v-for="(subOrder, index) in detail.subOrders"
              :key="subOrder.merchantOrderId"
              :name="String(subOrder.merchantOrderId)"
            >
              <template #title>
                <div class="sub-order-title">
                  <span class="sub-order-no">
                    子订单 {{ index + 1 }}：{{ subOrder.subOrderNo || '-' }}
                  </span>
                  <el-tag size="small" :type="orderStatusTagType(subOrder.status)">
                    {{ orderStatusText(subOrder.status) }}
                  </el-tag>
                  <el-tag size="small" :type="settlementTagType(subOrder.settlementStatus)">
                    {{ settlementText(subOrder.settlementStatus) }}
                  </el-tag>
                </div>
              </template>

              <el-descriptions :column="2" border class="detail-block">
                <el-descriptions-item label="商家">
                  {{ subOrder.shopName || '-' }}（ID：{{ subOrder.merchantId ?? '-' }}）
                </el-descriptions-item>
                <el-descriptions-item label="商家等级">
                  {{ subOrder.merchantLevel ?? '-' }} 级
                </el-descriptions-item>
                <el-descriptions-item label="子订单金额">
                  ¥ {{ formatAmount(subOrder.totalAmount) }}
                </el-descriptions-item>
                <el-descriptions-item label="收货完成时间">
                  {{ formatDateTime(subOrder.completedAt) }}
                </el-descriptions-item>
                <el-descriptions-item label="平台手续费合计">
                  {{ amountOrDash(subOrder.totalFeeAmount) === '-' ? '-' : `¥ ${amountOrDash(subOrder.totalFeeAmount)}` }}
                </el-descriptions-item>
                <el-descriptions-item label="商家实际结算合计">
                  {{ amountOrDash(subOrder.totalSellerAmount) === '-' ? '-' : `¥ ${amountOrDash(subOrder.totalSellerAmount)}` }}
                </el-descriptions-item>
              </el-descriptions>

              <el-table :data="subOrder.items" border size="small">
                <el-table-column prop="productName" label="商品名称" min-width="200">
                  <template #default="{ row }">{{ row.productName || '-' }}</template>
                </el-table-column>
                <el-table-column label="单价（元）" width="110" align="right">
                  <template #default="{ row }">{{ formatAmount(row.price) }}</template>
                </el-table-column>
                <el-table-column prop="quantity" label="数量" width="80" align="center" />
                <el-table-column label="金额（元）" width="120" align="right">
                  <template #default="{ row }">{{ formatAmount(row.amount) }}</template>
                </el-table-column>
                <el-table-column label="费率快照" width="100" align="right">
                  <template #default="{ row }">{{ feeRateText(row.feeRate) }}</template>
                </el-table-column>
                <el-table-column label="手续费（元）" width="120" align="right">
                  <template #default="{ row }">{{ amountOrDash(row.feeAmount) }}</template>
                </el-table-column>
                <el-table-column label="商家结算（元）" width="130" align="right">
                  <template #default="{ row }">{{ amountOrDash(row.sellerAmount) }}</template>
                </el-table-column>
                <el-table-column label="结算状态" width="110">
                  <template #default="{ row }">
                    <el-tag size="small" :type="settlementTagType(row.settlementStatus)">
                      {{ settlementText(row.settlementStatus) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column label="退款状态" width="120">
                  <template #default="{ row }">
                    <el-tag size="small" :type="refundTagType(row.refundStatus)">
                      {{ refundText(row.refundStatus) }}
                    </el-tag>
                  </template>
                </el-table-column>
              </el-table>
            </el-collapse-item>
          </el-collapse>

          <p class="admin-tip">
            费率、手续费与商家结算金额均取自下单结算时的 settlement_record 快照，
            不使用商家当前等级费率倒推；本页只读，不改变任何交易状态。
          </p>
        </template>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.admin-order-detail-page {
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
  margin: 0 auto 12px;
}

.admin-card {
  max-width: 1200px;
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

.detail-block {
  margin-bottom: 16px;
}

.sub-order-block {
  margin-top: 8px;
}

.sub-order-title {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.sub-order-no {
  font-weight: 600;
  color: #303133;
}

.admin-tip {
  margin: 12px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}
</style>
