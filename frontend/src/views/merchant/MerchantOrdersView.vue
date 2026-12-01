<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchMerchantOrders } from '../../api/order'
import { fetchMyMerchant } from '../../api/merchant'
import { auditReturn, fetchMerchantReturns } from '../../api/return'
import {
  formatAmount,
  formatDateTime,
  orderStatusTagType,
  orderStatusText,
} from '../../utils/order'

const router = useRouter()

const merchantInfo = ref(null)

function formatFeeRate(rate) {
  const number = Number(rate)

  if (!Number.isFinite(number)) {
    return '-'
  }

  // 0.0010 -> 0.1%，0.0075 -> 0.75%，0.0100 -> 1%
  return `${(number * 100).toFixed(4).replace(/0+$/, '').replace(/\.$/, '')}%`
}

async function loadMerchantInfo() {
  try {
    merchantInfo.value = await fetchMyMerchant()
  } catch {
    // 工作台等级信息只读展示，加载失败不阻塞订单管理
    merchantInfo.value = null
  }
}

const PAGE_SIZE = 10
const RETURN_PAGE_SIZE = 10

const RETURN_STATUS_OPTIONS = [
  { value: 'PENDING', label: '待审核' },
  { value: 'APPROVED', label: '已通过' },
  { value: 'REJECTED', label: '已拒绝' },
]

const RETURNS = {
  PENDING: '待审核',
  APPROVED: '已通过并退款',
  REJECTED: '已拒绝',
}

const STATUS_OPTIONS = [
  { value: 'PENDING', label: '待支付' },
  { value: 'PAID', label: '已支付' },
  { value: 'COMPLETED', label: '已完成' },
  { value: 'CANCELLED', label: '已取消' },
]

const orders = ref([])
const total = ref(0)
const page = ref(1)
const status = ref('')
const loading = ref(false)
const loadError = ref(false)
const loadErrorMessage = ref('')
const merchantError = ref(false)

const returns = ref([])
const returnTotal = ref(0)
const returnPage = ref(1)
const returnStatus = ref('PENDING')
const returnLoading = ref(false)
const returnError = ref(false)
const returnErrorMessage = ref('')

const returnDialogVisible = ref(false)
const returnSubmitting = ref(false)
const auditTarget = ref(null)
const auditForm = reactive({
  decision: 'APPROVED',
  remark: '',
})

// 请求序号，避免较早的响应覆盖较新的列表数据
let requestSeq = 0
let returnRequestSeq = 0

const isEmpty = computed(
  () => !loading.value && !loadError.value && !merchantError.value && orders.value.length === 0
)

function itemsSummary(order) {
  const items = order?.items || []

  if (items.length === 0) {
    return '-'
  }

  const firstName = items[0]?.productName || '商品'
  const count = items.reduce((sum, item) => sum + (item.quantity || 0), 0)

  if (items.length === 1) {
    return `${firstName} ×${count}`
  }

  return `${firstName} 等 ${items.length} 种，共 ${count} 件`
}

async function loadOrders() {
  const seq = ++requestSeq

  loading.value = true
  loadError.value = false
  loadErrorMessage.value = ''
  merchantError.value = false

  try {
    const data = await fetchMerchantOrders({
      status: status.value || undefined,
      page: page.value,
      size: PAGE_SIZE,
    })

    if (seq !== requestSeq) {
      return
    }

    orders.value = Array.isArray(data?.list) ? data.list : []
    total.value = Number(data?.total ?? 0)
  } catch (error) {
    if (seq !== requestSeq) {
      return
    }

    const message = error?.message || '订单加载失败，请稍后重试'

    orders.value = []
    total.value = 0
    loadError.value = true
    loadErrorMessage.value = message
    merchantError.value = /不是商家|未通过审核/.test(message)

    if (!error?.isMessageShown) {
      ElMessage.error(message)
    }
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

function handleStatusChange() {
  page.value = 1
  loadOrders()
}

function handlePageChange(nextPage) {
  page.value = nextPage
  loadOrders()
}

function goDetail(row) {
  router.push({
    name: 'merchantOrderDetail',
    params: { id: row.merchantOrderId },
  })
}

function returnStatusText(status) {
  return RETURNS[status] || status || '-'
}

function returnStatusTagType(status) {
  return {
    PENDING: 'warning',
    APPROVED: 'success',
    REJECTED: 'danger',
  }[status] || 'info'
}

async function loadReturns() {
  const seq = ++returnRequestSeq

  returnLoading.value = true
  returnError.value = false
  returnErrorMessage.value = ''

  try {
    const data = await fetchMerchantReturns({
      status: returnStatus.value || undefined,
      page: returnPage.value,
      size: RETURN_PAGE_SIZE,
    })

    if (seq !== returnRequestSeq) {
      return
    }

    returns.value = Array.isArray(data?.list) ? data.list : []
    returnTotal.value = Number(data?.total ?? 0)
  } catch (error) {
    if (seq !== returnRequestSeq) {
      return
    }

    returns.value = []
    returnTotal.value = 0
    returnError.value = true
    returnErrorMessage.value = error?.message || '退货申请加载失败，请稍后重试'

    if (!error?.isMessageShown) {
      ElMessage.error(returnErrorMessage.value)
    }
  } finally {
    if (seq === returnRequestSeq) {
      returnLoading.value = false
    }
  }
}

function handleReturnStatusChange() {
  returnPage.value = 1
  loadReturns()
}

function handleReturnPageChange(nextPage) {
  returnPage.value = nextPage
  loadReturns()
}

function openAuditDialog(row, decision) {
  auditTarget.value = row
  auditForm.decision = decision
  auditForm.remark = ''
  returnDialogVisible.value = true
}

async function submitAudit() {
  if (returnSubmitting.value || !auditTarget.value) {
    return
  }

  const remark = auditForm.remark.trim()

  if (auditForm.decision === 'REJECTED' && !remark) {
    ElMessage.warning('拒绝退货时必须填写原因')
    return
  }

  returnSubmitting.value = true

  try {
    const body = await auditReturn(auditTarget.value.id, {
      decision: auditForm.decision,
      remark: remark || null,
    })

    ElMessage.success(body?.message || '退货申请已审核')
    returnDialogVisible.value = false
    await Promise.all([loadReturns(), loadOrders()])
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '审核失败，请稍后重试')
    }
  } finally {
    returnSubmitting.value = false
  }
}

onMounted(() => {
  loadOrders()
  loadReturns()
  loadMerchantInfo()
})
</script>

<template>
  <div class="merchant-orders-page">
    <div class="orders-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" @click="router.push({ name: 'merchantReviewsManage' })">
        买家评价
      </el-button>
      <el-button link type="primary" :loading="loading" @click="loadOrders">刷新</el-button>
    </div>

    <div v-if="merchantInfo" class="merchant-level-bar">
      <el-tag type="success" effect="plain">
        {{ merchantInfo.level }}级商家
      </el-tag>
      <span class="merchant-fee">
        当前手续费率 {{ formatFeeRate(merchantInfo.feeRate) }}
      </span>
      <span class="merchant-fee-tip">等级与费率由平台管理员设置，商家不可修改</span>
    </div>

    <el-card class="orders-card" shadow="never">
      <template #header>
        <div class="orders-header">
          <span class="orders-title">订单管理</span>
          <span class="orders-count">共 {{ total }} 笔</span>
        </div>
      </template>

      <el-result
        v-if="merchantError"
        icon="warning"
        title="需要有效的商家身份"
        :sub-title="loadErrorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="router.push({ name: 'merchantApply' })">
            前往商家入驻
          </el-button>
          <el-button @click="router.push({ name: 'home' })">返回首页</el-button>
        </template>
      </el-result>

      <el-result
        v-else-if="loadError"
        icon="error"
        title="订单加载失败"
        :sub-title="loadErrorMessage"
      >
        <template #extra>
          <el-button type="primary" :loading="loading" @click="loadOrders">重试</el-button>
        </template>
      </el-result>

      <template v-else>
        <div class="orders-filters">
          <span class="filter-label">订单状态</span>
          <el-select
            v-model="status"
            placeholder="全部状态"
            clearable
            style="width: 160px"
            :disabled="loading"
            @change="handleStatusChange"
          >
            <el-option
              v-for="option in STATUS_OPTIONS"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </div>

        <el-empty v-if="isEmpty" description="暂无商家订单" />

        <template v-else>
          <el-table v-loading="loading" :data="orders" border class="orders-table">
            <el-table-column label="子订单号" min-width="190">
              <template #default="{ row }">
                {{ row.subOrderNo || '-' }}
              </template>
            </el-table-column>

            <el-table-column label="主订单号" min-width="190">
              <template #default="{ row }">
                {{ row.orderNo || '-' }}
              </template>
            </el-table-column>

            <el-table-column label="商品摘要" min-width="220">
              <template #default="{ row }">
                <span class="items-summary">{{ itemsSummary(row) }}</span>
              </template>
            </el-table-column>

            <el-table-column label="订单金额" width="120">
              <template #default="{ row }">
                ¥{{ formatAmount(row.totalAmount) }}
              </template>
            </el-table-column>

            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag :type="orderStatusTagType(row.status)" size="small">
                  {{ orderStatusText(row.status) }}
                </el-tag>
              </template>
            </el-table-column>

            <el-table-column label="创建时间" width="180">
              <template #default="{ row }">
                {{ formatDateTime(row.createdAt) }}
              </template>
            </el-table-column>

            <el-table-column label="操作" width="110" fixed="right">
              <template #default="{ row }">
                <el-button type="primary" link @click="goDetail(row)">查看详情</el-button>
              </template>
            </el-table-column>
          </el-table>

          <el-pagination
            class="orders-pagination"
            background
            layout="total, prev, pager, next"
            :total="total"
            :page-size="PAGE_SIZE"
            :current-page="page"
            :disabled="loading"
            @current-change="handlePageChange"
          />
        </template>
      </template>

      <p v-if="!merchantError && !loadError" class="orders-tip">
        仅展示当前商家自己的子订单，数据由后端根据登录身份校验。
      </p>
    </el-card>

    <el-card class="orders-card returns-card" shadow="never">
      <template #header>
        <div class="orders-header">
          <span class="orders-title">退货审核</span>
          <span class="orders-count">共 {{ returnTotal }} 条</span>
        </div>
      </template>

      <el-result
        v-if="returnError"
        icon="error"
        title="退货申请加载失败"
        :sub-title="returnErrorMessage"
      >
        <template #extra>
          <el-button type="primary" :loading="returnLoading" @click="loadReturns">
            重试
          </el-button>
        </template>
      </el-result>

      <template v-else>
        <div class="orders-filters">
          <span class="filter-label">退货状态</span>
          <el-select
            v-model="returnStatus"
            placeholder="全部状态"
            clearable
            style="width: 160px"
            :disabled="returnLoading"
            @change="handleReturnStatusChange"
          >
            <el-option
              v-for="option in RETURN_STATUS_OPTIONS"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </div>

        <el-empty
          v-if="!returnLoading && returns.length === 0"
          description="暂无退货申请"
        />

        <template v-else>
          <el-table v-loading="returnLoading" :data="returns" border class="orders-table">
            <el-table-column prop="id" label="申请ID" width="90" />
            <el-table-column prop="subOrderNo" label="子订单号" min-width="180" />
            <el-table-column label="商品" min-width="150">
              <template #default="{ row }">
                <span class="items-summary">{{ row.productName || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="退款金额" width="110">
              <template #default="{ row }">
                ¥{{ formatAmount(row.amount) }}
              </template>
            </el-table-column>
            <el-table-column label="状态" width="130">
              <template #default="{ row }">
                <el-tag :type="returnStatusTagType(row.status)" size="small">
                  {{ returnStatusText(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="退货原因" min-width="180">
              <template #default="{ row }">
                <span class="items-summary">{{ row.reason || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="申请时间" width="180">
              <template #default="{ row }">
                {{ formatDateTime(row.createdAt) }}
              </template>
            </el-table-column>
            <el-table-column label="操作" width="140" fixed="right">
              <template #default="{ row }">
                <template v-if="row.status === 'PENDING'">
                  <el-button
                    type="success"
                    link
                    :disabled="returnSubmitting"
                    @click="openAuditDialog(row, 'APPROVED')"
                  >
                    通过
                  </el-button>
                  <el-button
                    type="danger"
                    link
                    :disabled="returnSubmitting"
                    @click="openAuditDialog(row, 'REJECTED')"
                  >
                    拒绝
                  </el-button>
                </template>
                <span v-else>{{ row.merchantRemark || '-' }}</span>
              </template>
            </el-table-column>
          </el-table>

          <el-pagination
            class="orders-pagination"
            background
            layout="total, prev, pager, next"
            :total="returnTotal"
            :page-size="RETURN_PAGE_SIZE"
            :current-page="returnPage"
            :disabled="returnLoading"
            @current-change="handleReturnPageChange"
          />
        </template>
      </template>

      <p class="orders-tip">
        仅展示当前商家店铺的退货申请；审核通过后将按结算快照完成退款与商家货款冲正。
      </p>
    </el-card>

    <el-dialog v-model="returnDialogVisible" title="审核退货申请" width="500px">
      <p v-if="auditTarget" class="audit-summary">
        子订单 {{ auditTarget.subOrderNo || '-' }} · {{ auditTarget.productName || '-' }}
        · 退款 ¥{{ formatAmount(auditTarget.amount) }}
      </p>
      <el-form label-width="80px">
        <el-form-item label="审核结果">
          <el-radio-group v-model="auditForm.decision">
            <el-radio value="APPROVED">通过并退款</el-radio>
            <el-radio value="REJECTED">拒绝</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="审核备注">
          <el-input
            v-model="auditForm.remark"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            :placeholder="auditForm.decision === 'REJECTED' ? '拒绝时必须填写原因' : '选填'"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="returnDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="returnSubmitting" @click="submitAudit">
          提交审核
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.merchant-orders-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.orders-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1150px;
  margin: 0 auto 12px;
}

.orders-card {
  max-width: 1150px;
  margin: 0 auto;
}

.merchant-level-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  max-width: 1150px;
  margin: 0 auto 12px;
  padding: 10px 14px;
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  background: #fafafa;
}

.merchant-fee {
  color: #303133;
  font-size: 13px;
  font-weight: 600;
}

.merchant-fee-tip {
  color: #909399;
  font-size: 12px;
}

.orders-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.orders-title {
  font-size: 17px;
  font-weight: 700;
}

.orders-count {
  color: #909399;
  font-size: 13px;
}

.orders-filters {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.filter-label {
  color: #606266;
  font-size: 13px;
}

.orders-table {
  width: 100%;
}

.items-summary {
  word-break: break-all;
}

.orders-pagination {
  margin-top: 14px;
  justify-content: flex-end;
}

.orders-tip {
  margin: 12px 0 0;
  color: #909399;
  font-size: 12px;
}

.returns-card {
  margin-top: 16px;
}

.audit-summary {
  margin: 0 0 14px;
  color: #606266;
  font-size: 13px;
  word-break: break-all;
}
</style>
