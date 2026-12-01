<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { cancelOrder, fetchOrders, removeOrder } from '../api/order'
import {
  formatAmount,
  formatDateTime,
  orderStatusTagType,
  orderStatusText,
} from '../utils/order'

const router = useRouter()

const PAGE_SIZE = 10

const STATUS_OPTIONS = [
  { label: '全部', value: '' },
  { label: '待支付', value: 'PENDING' },
  { label: '已支付', value: 'PAID' },
  { label: '已完成', value: 'COMPLETED' },
  { label: '已取消', value: 'CANCELLED' },
  { label: '已移除', value: 'REMOVED' },
]

const orders = ref([])
const total = ref(0)
const page = ref(1)
const status = ref('')
const loading = ref(false)
const loadError = ref(false)
const errorMessage = ref('')
// 正在取消的订单 id，用于按订单防重复提交
const cancelingIds = ref(new Set())
// 正在移除的订单 id
const removingIds = ref(new Set())

// “已移除”是买家侧的独立筛选，不属于订单状态
const isRemovedFilter = computed(() => status.value === 'REMOVED')

const totalPages = computed(() => Math.ceil(total.value / PAGE_SIZE))
const emptyDescription = computed(() => {
  if (isRemovedFilter.value) {
    return '暂无已移除订单'
  }

  return status.value ? '该状态下暂无订单' : '还没有订单，去首页逛逛吧'
})

let requestSeq = 0

async function loadOrders() {
  const seq = ++requestSeq
  loading.value = true
  loadError.value = false
  errorMessage.value = ''

  try {
    const data = await fetchOrders({
      status: isRemovedFilter.value ? undefined : (status.value || undefined),
      page: page.value,
      size: PAGE_SIZE,
      removed: isRemovedFilter.value,
    })

    if (seq !== requestSeq) {
      return
    }

    orders.value = Array.isArray(data?.list) ? data.list : []
    total.value = Number(data?.total) || 0
  } catch (error) {
    if (seq !== requestSeq) {
      return
    }

    orders.value = []
    total.value = 0
    loadError.value = true
    errorMessage.value = error.message || '订单加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(errorMessage.value)
    }
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

function handleStatusChange(value) {
  status.value = value
  page.value = 1
  loadOrders()
}

function handlePageChange(targetPage) {
  page.value = targetPage
  loadOrders()
}

function goDetail(orderId) {
  if (orderId === null || orderId === undefined) {
    return
  }

  router.push({ name: 'orderDetail', params: { id: orderId } })
}

async function handleCancel(order) {
  const orderId = order?.orderId

  // 仅待支付订单可取消，且列表加载中或该订单已在取消时不重复提交
  if (order?.status !== 'PENDING' || orderId === null || orderId === undefined) {
    return
  }

  if (loading.value || cancelingIds.value.has(orderId)) {
    return
  }

  try {
    await ElMessageBox.confirm(
      `确定取消订单 ${order.orderNo || orderId} 吗？取消后库存将恢复，订单不可继续支付。`,
      '取消订单',
      { type: 'warning', confirmButtonText: '确定取消', cancelButtonText: '再想想' }
    )
  } catch {
    return
  }

  cancelingIds.value.add(orderId)

  try {
    const body = await cancelOrder(orderId)
    ElMessage.success(body?.message || '订单已取消')
    await loadOrders()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '取消订单失败')
    }
  } finally {
    cancelingIds.value.delete(orderId)
  }
}

async function handleRemove(order) {
  const orderId = order?.orderId

  // 仅已取消且从未支付的订单可移除；后端会再次校验归属、状态与资金流水
  if (
    order?.status !== 'CANCELLED'
    || order?.paidAt
    || isRemovedFilter.value
    || orderId === null
    || orderId === undefined
  ) {
    return
  }

  if (loading.value || removingIds.value.has(orderId)) {
    return
  }

  try {
    await ElMessageBox.confirm(
      `确定移除订单 ${order.orderNo || orderId} 吗？移除后该订单不再显示在普通订单列表中，商家与平台的订单记录不受影响。`,
      '移除订单',
      { type: 'warning', confirmButtonText: '确定移除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }

  removingIds.value.add(orderId)

  try {
    const body = await removeOrder(orderId)
    ElMessage.success(body?.message || '订单已移除')
    await loadOrders()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '移除订单失败')
    }
  } finally {
    removingIds.value.delete(orderId)
  }
}

onMounted(loadOrders)
</script>

<template>
  <div class="order-page">
    <div class="order-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" @click="router.push({ name: 'cart' })">购物车</el-button>
      <el-button link type="primary" @click="router.push({ name: 'returns' })">我的退货</el-button>
      <el-button link type="primary" :loading="loading" @click="loadOrders">刷新</el-button>
    </div>

    <el-card class="order-card" shadow="never">
      <template #header>
        <div class="order-header">
          <span class="order-title">我的订单</span>
          <span class="order-count">共 {{ total }} 个订单</span>
        </div>
      </template>

      <div class="status-filter">
        <el-radio-group
          :model-value="status"
          size="small"
          @change="handleStatusChange"
        >
          <el-radio-button
            v-for="option in STATUS_OPTIONS"
            :key="option.value"
            :value="option.value"
          >
            {{ option.label }}
          </el-radio-button>
        </el-radio-group>
      </div>

      <el-result
        v-if="loadError"
        icon="error"
        title="订单加载失败"
        :sub-title="errorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="loadOrders">重试</el-button>
        </template>
      </el-result>

      <el-empty
        v-else-if="orders.length === 0 && !loading"
        :description="emptyDescription"
      >
        <el-button type="primary" @click="router.push({ name: 'home' })">
          去首页看看
        </el-button>
      </el-empty>

      <div v-else class="order-list" v-loading="loading">
        <div
          v-for="order in orders"
          :key="order.orderId"
          class="order-item"
          @click="goDetail(order.orderId)"
        >
          <div class="order-item-head">
            <div class="order-no-group">
              <span class="order-no">订单号：{{ order.orderNo || '-' }}</span>
              <span class="order-time">{{ formatDateTime(order.createdAt) }}</span>
            </div>
            <el-tag v-if="isRemovedFilter" size="small" type="info">
              已移除
            </el-tag>
            <el-tag v-else size="small" :type="orderStatusTagType(order.status)">
              {{ orderStatusText(order.status) }}
            </el-tag>
          </div>

          <div class="order-item-body">
            <div class="order-meta">
              <span class="meta-label">商品</span>
              <span class="meta-value">
                共 {{ Number(order.merchantOrderCount) || 0 }} 个子订单
              </span>
            </div>
            <div class="order-meta">
              <span class="meta-label">支付时间</span>
              <span class="meta-value">{{ formatDateTime(order.paidAt) }}</span>
            </div>
            <div class="order-amount">
              <span class="amount-label">订单金额</span>
              <span class="amount-value">¥{{ formatAmount(order.totalAmount) }}</span>
            </div>
          </div>

          <div class="order-item-footer">
            <el-button
              v-if="!isRemovedFilter && order.status === 'PENDING'"
              size="small"
              :loading="cancelingIds.has(order.orderId)"
              :disabled="cancelingIds.has(order.orderId)"
              @click.stop="handleCancel(order)"
            >
              取消订单
            </el-button>
            <el-button
              v-if="!isRemovedFilter && order.status === 'CANCELLED' && !order.paidAt"
              size="small"
              type="danger"
              plain
              :loading="removingIds.has(order.orderId)"
              :disabled="removingIds.has(order.orderId)"
              @click.stop="handleRemove(order)"
            >
              移除订单
            </el-button>
            <el-button link type="primary" @click.stop="goDetail(order.orderId)">
              查看详情
            </el-button>
          </div>
        </div>
      </div>

      <div v-if="total > PAGE_SIZE" class="order-pagination">
        <el-pagination
          layout="prev, pager, next, total"
          :total="total"
          :page-size="PAGE_SIZE"
          :current-page="page"
          :page-count="totalPages"
          background
          @current-change="handlePageChange"
        />
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.order-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.order-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1000px;
  margin: 0 auto 12px;
}

.order-card {
  max-width: 1000px;
  margin: 0 auto;
}

.order-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.order-title {
  font-size: 17px;
  font-weight: 700;
}

.order-count {
  color: #909399;
  font-size: 13px;
}

.status-filter {
  margin-bottom: 16px;
}

.order-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 120px;
}

.order-item {
  padding: 14px;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  cursor: pointer;
  transition: box-shadow 0.2s;
}

.order-item:hover {
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.08);
}

.order-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.order-no-group {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.order-no {
  font-weight: 600;
  word-break: break-all;
}

.order-time {
  color: #909399;
  font-size: 12px;
}

.order-item-body {
  display: flex;
  align-items: center;
  gap: 24px;
  flex-wrap: wrap;
  margin-top: 12px;
}

.order-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.meta-label {
  color: #909399;
  font-size: 12px;
}

.meta-value {
  font-size: 14px;
}

.order-amount {
  margin-left: auto;
  text-align: right;
}

.amount-label {
  display: block;
  color: #909399;
  font-size: 12px;
}

.amount-value {
  color: #f56c6c;
  font-size: 20px;
  font-weight: 700;
}

.order-item-footer {
  margin-top: 8px;
  text-align: right;
}

.order-pagination {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 640px) {
  .order-amount {
    margin-left: 0;
    text-align: left;
  }
}
</style>
