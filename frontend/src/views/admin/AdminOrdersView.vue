<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getAdminOrders } from '../../api/adminOrder'
import {
  ORDER_STATUS_TEXT,
  formatAmount,
  formatDateTime,
  orderStatusTagType,
  orderStatusText,
} from '../../utils/order'

const router = useRouter()

const PAGE_SIZE = 10

const statusOptions = Object.keys(ORDER_STATUS_TEXT).map((value) => ({
  value,
  label: ORDER_STATUS_TEXT[value],
}))

const keywordInput = ref('')
const activeKeyword = ref('')
const activeStatus = ref('')

const orders = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loadError = ref('')

const totalPages = computed(
  () => Math.max(1, Math.ceil((Number(total.value) || 0) / PAGE_SIZE))
)
const isEmpty = computed(
  () => !loading.value && !loadError.value && orders.value.length === 0
)

async function loadOrders() {
  loading.value = true
  loadError.value = ''

  const params = {
    page: page.value,
    size: PAGE_SIZE,
  }

  if (activeKeyword.value) {
    params.keyword = activeKeyword.value
  }

  if (activeStatus.value) {
    params.status = activeStatus.value
  }

  try {
    const data = await getAdminOrders(params)

    orders.value = Array.isArray(data?.list) ? data.list : []
    total.value = Number(data?.total) || 0
  } catch (error) {
    orders.value = []
    total.value = 0
    loadError.value = error?.message || '订单列表加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  activeKeyword.value = keywordInput.value.trim()
  page.value = 1
  loadOrders()
}

function handleReset() {
  keywordInput.value = ''
  activeKeyword.value = ''
  activeStatus.value = ''
  page.value = 1
  loadOrders()
}

function handlePageChange(nextPage) {
  page.value = nextPage
  loadOrders()
}

function goDetail(row) {
  router.push({ name: 'adminOrderDetail', params: { id: row.orderId } })
}

onMounted(loadOrders)
</script>

<template>
  <div class="admin-order-page">
    <div class="admin-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" :loading="loading" @click="loadOrders">
        刷新
      </el-button>
      <span class="admin-tip-inline">
        全平台订单视图，包含所有买家与商家的历史交易记录
      </span>
    </div>

    <el-card class="admin-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">平台订单管理</span>
          <span class="admin-count">共 {{ total }} 笔订单</span>
        </div>
      </template>

      <div class="filter-bar">
        <el-input
          v-model="keywordInput"
          class="filter-input"
          clearable
          placeholder="订单号 / 买家用户名"
          @keyup.enter="handleSearch"
          @clear="handleSearch"
        />
        <el-select
          v-model="activeStatus"
          class="filter-select"
          clearable
          placeholder="全部状态"
          @change="handleSearch"
        >
          <el-option
            v-for="item in statusOptions"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <el-button type="primary" :loading="loading" @click="handleSearch">
          查询
        </el-button>
        <el-button :disabled="loading" @click="handleReset">重置</el-button>
      </div>

      <el-alert
        v-if="loadError"
        type="error"
        :title="loadError"
        :closable="false"
        show-icon
      >
        <template #default>
          <el-button size="small" type="primary" @click="loadOrders">重试</el-button>
        </template>
      </el-alert>

      <el-empty v-else-if="isEmpty" description="暂无符合条件的订单" />

      <template v-else>
        <el-table v-loading="loading" :data="orders" border>
          <el-table-column prop="orderNo" label="主订单号" min-width="180">
            <template #default="{ row }">{{ row.orderNo || '-' }}</template>
          </el-table-column>
          <el-table-column prop="buyerName" label="买家" width="130">
            <template #default="{ row }">{{ row.buyerName || '-' }}</template>
          </el-table-column>
          <el-table-column prop="merchantNames" label="商家" min-width="180">
            <template #default="{ row }">{{ row.merchantNames || '-' }}</template>
          </el-table-column>
          <el-table-column label="子订单" width="90" align="center">
            <template #default="{ row }">{{ row.subOrderCount ?? 0 }}</template>
          </el-table-column>
          <el-table-column label="订单金额（元）" width="130" align="right">
            <template #default="{ row }">{{ formatAmount(row.totalAmount) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="orderStatusTagType(row.status)">
                {{ orderStatusText(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="下单时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="支付时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.paidAt) }}</template>
          </el-table-column>
          <el-table-column label="完成时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.completedAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="110" fixed="right">
            <template #default="{ row }">
              <el-button type="primary" link @click="goDetail(row)">
                查看详情
              </el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <span>共 {{ total }} 条，第 {{ page }} / {{ totalPages }} 页</span>
          <el-pagination
            background
            layout="prev, pager, next"
            :total="total"
            :page-size="PAGE_SIZE"
            :current-page="page"
            :disabled="loading"
            @current-change="handlePageChange"
          />
        </div>
      </template>

      <p class="admin-tip">
        订单列表仅用于查询与展示，不改变支付、退款与结算规则；手续费以结算快照为准。
      </p>
    </el-card>
  </div>
</template>

<style scoped>
.admin-order-page {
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

.admin-tip-inline {
  color: #909399;
  font-size: 12px;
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

.admin-count {
  color: #909399;
  font-size: 13px;
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.filter-input {
  width: 240px;
}

.filter-select {
  width: 150px;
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
