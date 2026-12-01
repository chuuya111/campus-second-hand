<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchMyReturns } from '../api/return'
import { formatAmount, formatDateTime } from '../utils/order'

const router = useRouter()

const PAGE_SIZE = 10

const records = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loadError = ref(false)
const errorMessage = ref('')

const STATUS_TEXT = {
  PENDING: '待商家审核',
  APPROVED: '已通过并退款',
  REJECTED: '已拒绝',
}

function statusText(status) {
  return STATUS_TEXT[status] || status || '-'
}

function statusTagType(status) {
  return {
    PENDING: 'warning',
    APPROVED: 'success',
    REJECTED: 'danger',
  }[status] || 'info'
}

async function loadReturns() {
  loading.value = true
  loadError.value = false
  errorMessage.value = ''

  try {
    const data = await fetchMyReturns({
      page: page.value,
      size: PAGE_SIZE,
    })

    records.value = Array.isArray(data?.list) ? data.list : []
    total.value = Number(data?.total ?? 0)
  } catch (error) {
    records.value = []
    total.value = 0
    loadError.value = true
    errorMessage.value = error?.message || '退货记录加载失败，请稍后重试'

    if (!error?.isMessageShown) {
      ElMessage.error(errorMessage.value)
    }
  } finally {
    loading.value = false
  }
}

function handlePageChange(nextPage) {
  page.value = nextPage
  loadReturns()
}

onMounted(loadReturns)
</script>

<template>
  <div class="returns-page">
    <div class="returns-topbar">
      <el-button link @click="router.push({ name: 'orderList' })">返回订单列表</el-button>
      <el-button link type="primary" :loading="loading" @click="loadReturns">刷新</el-button>
    </div>

    <el-card class="returns-card" shadow="never">
      <template #header>
        <div class="returns-header">
          <span class="returns-title">我的退货</span>
          <span class="returns-count">共 {{ total }} 条</span>
        </div>
      </template>

      <el-result
        v-if="loadError"
        icon="error"
        title="退货记录加载失败"
        :sub-title="errorMessage"
      >
        <template #extra>
          <el-button type="primary" :loading="loading" @click="loadReturns">重试</el-button>
        </template>
      </el-result>

      <el-empty
        v-else-if="!loading && records.length === 0"
        description="暂无退货记录"
      />

      <template v-else>
        <el-table v-loading="loading" :data="records" border class="returns-table">
          <el-table-column prop="orderNo" label="主订单号" min-width="180" />
          <el-table-column prop="subOrderNo" label="子订单号" min-width="180" />
          <el-table-column prop="shopName" label="店铺" min-width="130">
            <template #default="{ row }">
              {{ row.shopName || '-' }}
            </template>
          </el-table-column>
          <el-table-column label="商品" min-width="160">
            <template #default="{ row }">
              <span class="cell-wrap">{{ row.productName || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="退款金额" width="110">
            <template #default="{ row }">
              ¥{{ formatAmount(row.amount) }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="130">
            <template #default="{ row }">
              <el-tag :type="statusTagType(row.status)" size="small">
                {{ statusText(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="退货原因" min-width="180">
            <template #default="{ row }">
              <span class="cell-wrap">{{ row.reason || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="商家备注" min-width="160">
            <template #default="{ row }">
              <span class="cell-wrap">{{ row.merchantRemark || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="申请时间" width="180">
            <template #default="{ row }">
              {{ formatDateTime(row.createdAt) }}
            </template>
          </el-table-column>
          <el-table-column label="审核时间" width="180">
            <template #default="{ row }">
              {{ formatDateTime(row.auditTime) }}
            </template>
          </el-table-column>
        </el-table>

        <el-pagination
          class="returns-pagination"
          background
          layout="total, prev, pager, next"
          :total="total"
          :page-size="PAGE_SIZE"
          :current-page="page"
          :disabled="loading"
          @current-change="handlePageChange"
        />
      </template>

      <p class="returns-tip">
        仅展示当前账号自己的退货申请；退款结果以商家审核和服务端资金流水为准。
      </p>
    </el-card>
  </div>
</template>

<style scoped>
.returns-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.returns-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1250px;
  margin: 0 auto 12px;
}

.returns-card {
  max-width: 1250px;
  margin: 0 auto;
}

.returns-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.returns-title {
  font-size: 17px;
  font-weight: 700;
}

.returns-count {
  color: #909399;
  font-size: 13px;
}

.returns-table {
  width: 100%;
}

.cell-wrap {
  word-break: break-all;
}

.returns-pagination {
  margin-top: 14px;
  justify-content: flex-end;
}

.returns-tip {
  margin: 12px 0 0;
  color: #909399;
  font-size: 12px;
}
</style>
