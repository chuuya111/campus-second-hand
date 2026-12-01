<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Picture } from '@element-plus/icons-vue'
import { cancelOrder, confirmReceipt, fetchOrderDetail, payOrder } from '../api/order'
import { resolveFileUrl } from '../utils/fileUrl'
import { applyReturn, fetchMyReturns } from '../api/return'
import { createBuyerReview, fetchOrderReviews } from '../api/review'
import { getPointsAccount } from '../api/points'
import { getWallet } from '../api/wallet'
import {
  formatAmount,
  formatDateTime,
  orderStatusTagType,
  orderStatusText,
} from '../utils/order'

const route = useRoute()
const router = useRouter()

const order = ref(null)
const loading = ref(false)
const loadError = ref(false)
const errorMessage = ref('')
const paying = ref(false)
const canceling = ref(false)
const confirmingIds = ref(new Set())

const pointsAccount = ref(null)
const pointsLoading = ref(false)
const pointsUsed = ref(0)
const walletBalance = ref(null)

const returnsByItem = ref({})
const returnDialogVisible = ref(false)
const returnSubmitting = ref(false)
const returnFormRef = ref(null)
const returnForm = reactive({
  orderItemId: null,
  productName: '',
  reason: '',
})

const reviewsByItem = ref({})
const reviewDialogVisible = ref(false)
const reviewSubmitting = ref(false)
const reviewForm = reactive({
  orderItemId: null,
  productName: '',
  rating: 5,
  content: '',
})

const returnRules = {
  reason: [
    { required: true, message: '请填写退货原因', trigger: 'blur' },
    { max: 1000, message: '退货原因不能超过1000字', trigger: 'blur' },
  ],
}

// 请求序号用于避免旧响应覆盖新订单详情
let detailRequestSeq = 0

const RETURN_STATUS_TEXT = {
  PENDING: '退货待审核',
  APPROVED: '退货已退款',
  REJECTED: '退货已拒绝',
}

function returnRecord(item) {
  return returnsByItem.value[item?.orderItemId] || null
}

function returnStatusText(status) {
  return RETURN_STATUS_TEXT[status] || status || '-'
}

function returnStatusTagType(status) {
  return {
    PENDING: 'warning',
    APPROVED: 'success',
    REJECTED: 'danger',
  }[status] || 'info'
}

function isWithinReturnWindow(merchantOrder) {
  if (!merchantOrder?.completedAt) {
    return false
  }

  const deadline = new Date(merchantOrder.completedAt).getTime()
    + 24 * 60 * 60 * 1000

  return Number.isFinite(deadline) && Date.now() <= deadline
}

function canApplyReturn(item, merchantOrder) {
  return merchantOrder?.status === 'COMPLETED'
    && !!item?.orderItemId
    && !returnRecord(item)
    && isWithinReturnWindow(merchantOrder)
}

async function loadReturns() {
  try {
    const data = await fetchMyReturns({ page: 1, size: 50 })
    const map = {}

    for (const record of data?.list || []) {
      map[record.orderItemId] = record
    }

    returnsByItem.value = map
  } catch {
    returnsByItem.value = {}
  }
}

function reviewRecord(item) {
  return reviewsByItem.value[item?.orderItemId] || null
}

async function loadOrderReviews() {
  const id = route.params.id

  if (!id) {
    reviewsByItem.value = {}
    return
  }

  try {
    const data = await fetchOrderReviews(id, { page: 1, size: 50 })
    const map = {}

    for (const record of data?.list || []) {
      if (record.reviewType === 'BUYER_TO_SELLER') {
        map[record.orderItemId] = record
      }
    }

    reviewsByItem.value = map
  } catch {
    reviewsByItem.value = {}
  }
}

// 已完成收货、未申请退货（或退货被拒）、且未评价过的商品可评价
function canReview(item, merchantOrder) {
  if (!item?.orderItemId || merchantOrder?.status !== 'COMPLETED') {
    return false
  }

  if (reviewRecord(item)) {
    return false
  }

  const record = returnRecord(item)

  return !record || record.status === 'REJECTED'
}

function openReviewDialog(item) {
  reviewForm.orderItemId = item.orderItemId
  reviewForm.productName = item.productName || '该商品'
  reviewForm.rating = 5
  reviewForm.content = ''
  reviewDialogVisible.value = true
}

async function submitReview() {
  if (reviewSubmitting.value) {
    return
  }

  if (!reviewForm.rating || reviewForm.rating < 1) {
    ElMessage.warning('请选择 1 到 5 星评分')
    return
  }

  reviewSubmitting.value = true

  try {
    const body = await createBuyerReview({
      orderItemId: reviewForm.orderItemId,
      rating: reviewForm.rating,
      content: reviewForm.content.trim() || null,
    })

    ElMessage.success(body?.message || '评价成功')
    reviewDialogVisible.value = false
    await Promise.all([loadDetail(), loadOrderReviews()])
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '评价失败，请稍后重试')
    }
  } finally {
    reviewSubmitting.value = false
  }
}

function openReturnDialog(item) {
  returnForm.orderItemId = item.orderItemId
  returnForm.productName = item.productName || '该商品'
  returnForm.reason = ''
  returnDialogVisible.value = true
}

async function submitReturn() {
  if (returnSubmitting.value || !returnFormRef.value) {
    return
  }

  const valid = await returnFormRef.value.validate().catch(() => false)

  if (!valid) {
    return
  }

  returnSubmitting.value = true

  try {
    const body = await applyReturn({
      orderItemId: returnForm.orderItemId,
      reason: returnForm.reason.trim(),
    })

    ElMessage.success(body?.message || '退货申请已提交')
    returnDialogVisible.value = false
    await Promise.all([loadDetail(), loadReturns()])
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '退货申请失败')
    }
  } finally {
    returnSubmitting.value = false
  }
}

const merchantOrders = computed(() => (
  Array.isArray(order.value?.merchantOrders) ? order.value.merchantOrders : []
))

const canPay = computed(() => order.value?.status === 'PENDING')

const availablePoints = computed(
  () => Math.max(0, Math.floor(Number(pointsAccount.value?.availablePoints ?? 0)))
)

// 100 积分抵扣 1 元，即 1 积分 = 1 分钱
const totalAmountCents = computed(
  () => Math.round(Number(order.value?.totalAmount ?? 0) * 100)
)

// 抵扣后至少保留 0.01 元现金，且不超过可用积分
const maxUsablePoints = computed(() => {
  const maxDiscountCents = totalAmountCents.value - 1

  if (maxDiscountCents <= 0) {
    return 0
  }

  const cappedByOrder = Math.floor(maxDiscountCents / 100) * 100
  const cappedByBalance = Math.floor(availablePoints.value / 100) * 100

  return Math.max(0, Math.min(cappedByOrder, cappedByBalance))
})

const pointsDiscountAmount = computed(() => (Number(pointsUsed.value) || 0) / 100)

const cashPayAmount = computed(() => {
  const cash = Number(order.value?.totalAmount ?? 0) - pointsDiscountAmount.value

  return cash > 0 ? cash : 0
})

const pointsAccountFailed = computed(
  () => !pointsLoading.value && pointsAccount.value === null
)

const walletInsufficient = computed(
  () => walletBalance.value !== null
    && Number(walletBalance.value) < cashPayAmount.value
)
// 只有本人待支付主订单可以取消，其余状态一律不展示取消入口
const canCancel = computed(() => order.value?.status === 'PENDING')
const canConfirmAny = computed(
  () => merchantOrders.value.some((item) => item.status === 'PAID')
)

function canConfirm(merchantOrder) {
  return merchantOrder?.status === 'PAID'
}

function itemName(item) {
  return item?.productName || '商品信息已失效'
}

async function loadPointsAccount() {
  pointsLoading.value = true

  try {
    pointsAccount.value = await getPointsAccount()
  } catch {
    pointsAccount.value = null
  } finally {
    pointsLoading.value = false
  }
}

async function loadWallet() {
  try {
    walletBalance.value = (await getWallet())?.balance ?? null
  } catch {
    walletBalance.value = null
  }
}

// 前端仅做输入提示与预校验，最终抵扣金额与扣款以服务端结果为准
function validatePointsUsage() {
  const used = Number(pointsUsed.value) || 0

  if (!Number.isInteger(used) || used < 0) {
    return '积分数量必须为非负整数'
  }

  if (used % 100 !== 0) {
    return '使用积分必须为100的整数倍'
  }

  if (used > availablePoints.value) {
    return '积分余额不足，无法使用该积分数量'
  }

  if (used > totalAmountCents.value) {
    return '积分抵扣金额不能超过订单金额'
  }

  if (totalAmountCents.value - used < 1) {
    return '使用积分后现金支付金额至少为0.01元'
  }

  return ''
}

async function loadDetail() {
  const seq = ++detailRequestSeq
  const id = route.params.id

  if (!id) {
    order.value = null
    loadError.value = true
    errorMessage.value = '订单不存在'
    loading.value = false
    return
  }

  loading.value = true
  loadError.value = false
  errorMessage.value = ''

  try {
    const data = await fetchOrderDetail(id)

    if (seq !== detailRequestSeq) {
      return
    }

    if (!data || data.orderId === undefined || data.orderId === null) {
      throw new Error('订单不存在或已被删除')
    }

    order.value = data
    pointsUsed.value = 0

    if (data.status === 'PENDING') {
      await Promise.all([loadPointsAccount(), loadWallet()])
    }

    await loadOrderReviews()
  } catch (error) {
    if (seq !== detailRequestSeq) {
      return
    }

    order.value = null
    loadError.value = true
    errorMessage.value = error.message || '订单详情加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(errorMessage.value)
    }
  } finally {
    if (seq === detailRequestSeq) {
      loading.value = false
    }
  }
}

async function handleCancel() {
  if (!canCancel.value || canceling.value) {
    return
  }

  const orderId = order.value?.orderId

  if (orderId === undefined || orderId === null) {
    return
  }

  try {
    await ElMessageBox.confirm(
      `确定取消订单 ${order.value.orderNo || orderId} 吗？取消后库存将恢复，订单不可继续支付。`,
      '取消订单',
      { type: 'warning', confirmButtonText: '确定取消', cancelButtonText: '再想想' }
    )
  } catch {
    return
  }

  canceling.value = true

  try {
    const body = await cancelOrder(orderId)
    ElMessage.success(body?.message || '订单已取消')
    await loadDetail()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '取消订单失败')
    }
  } finally {
    canceling.value = false
  }
}

async function handlePay() {
  if (!canPay.value || paying.value) {
    return
  }

  const invalidReason = validatePointsUsage()

  if (invalidReason) {
    ElMessage.warning(invalidReason)
    return
  }

  const used = Number(pointsUsed.value) || 0
  const discount = formatAmount(pointsDiscountAmount.value)
  const cash = formatAmount(cashPayAmount.value)
  const confirmMessage = used > 0
    ? `将使用 ${used} 积分抵扣 ¥${discount}，剩余 ¥${cash} 从钱包余额支付；抵扣金额与扣款结果均由服务端计算校验，确定支付吗？`
    : `将使用钱包余额支付 ¥${cash}，支付金额与扣款结果均由服务端校验，确定支付吗？`

  try {
    await ElMessageBox.confirm(
      confirmMessage,
      '确认支付',
      { type: 'warning', confirmButtonText: '确认支付', cancelButtonText: '取消' }
    )
  } catch {
    return
  }

  paying.value = true

  try {
    const body = await payOrder(order.value.orderId, used)
    ElMessage.success(body?.message || '订单支付成功')
    pointsUsed.value = 0
    // 支付成功后刷新订单、钱包与积分信息
    await Promise.all([loadDetail(), loadPointsAccount(), loadWallet()])
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '支付失败')
    }

    // 支付失败可能由订单状态、余额或积分变化导致，重新拉取以展示服务端最新状态
    await loadDetail()
  } finally {
    paying.value = false
  }
}

async function handleConfirmReceipt(merchantOrder) {
  const merchantOrderId = merchantOrder?.merchantOrderId

  if (!canConfirm(merchantOrder) || merchantOrderId === undefined || confirmingIds.value.has(merchantOrderId)) {
    return
  }

  try {
    await ElMessageBox.confirm(
      `确认已收到“${merchantOrder.shopName || '商家'}”的商品（子订单 ${merchantOrder.subOrderNo || '-'}）吗？确认后不可撤销。`,
      '确认收货',
      { type: 'warning', confirmButtonText: '确认收货', cancelButtonText: '取消' }
    )
  } catch {
    return
  }

  confirmingIds.value.add(merchantOrderId)

  try {
    const body = await confirmReceipt(merchantOrderId)
    ElMessage.success(body?.message || '确认收货成功')
    await loadDetail()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '确认收货失败')
    }

    await loadDetail()
  } finally {
    confirmingIds.value.delete(merchantOrderId)
  }
}

watch(() => route.params.id, loadDetail)
onMounted(() => {
  loadDetail()
  loadReturns()
  loadOrderReviews()
})
</script>

<template>
  <div class="order-detail-page">
    <div class="detail-topbar">
      <el-button link @click="router.push({ name: 'orderList' })">返回订单列表</el-button>
      <el-button link type="primary" @click="router.push({ name: 'returns' })">我的退货</el-button>
      <el-button link type="primary" :loading="loading" @click="loadDetail">刷新</el-button>
    </div>

    <el-card class="detail-card" shadow="never" v-loading="loading">
      <el-result
        v-if="loadError"
        icon="error"
        title="订单详情加载失败"
        :sub-title="errorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="loadDetail">重试</el-button>
          <el-button @click="router.push({ name: 'orderList' })">返回订单列表</el-button>
        </template>
      </el-result>

      <template v-else-if="order">
        <div class="detail-header">
          <div>
            <div class="detail-order-no">订单号：{{ order.orderNo || '-' }}</div>
            <div class="detail-time">下单时间：{{ formatDateTime(order.createdAt) }}</div>
          </div>
          <el-tag :type="orderStatusTagType(order.status)" size="large">
            {{ orderStatusText(order.status) }}
          </el-tag>
        </div>

        <el-descriptions class="detail-desc" :column="2" border>
          <el-descriptions-item label="订单金额">
            <span class="detail-amount">¥{{ formatAmount(order.totalAmount) }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="子订单数">
            {{ merchantOrders.length }} 个
          </el-descriptions-item>
          <el-descriptions-item label="支付时间">
            {{ formatDateTime(order.paidAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="完成时间">
            {{ formatDateTime(order.completedAt) }}
          </el-descriptions-item>
        </el-descriptions>

        <div v-if="canCancel" class="order-actions">
          <el-button :loading="canceling" :disabled="canceling" @click="handleCancel">
            取消订单
          </el-button>
          <span class="order-actions-tip">取消后订单将关闭，库存由服务端恢复</span>
        </div>

        <div v-if="canPay" class="pay-area">
          <div class="pay-info">
            <span class="pay-label">订单金额（服务端返回）</span>
            <span class="pay-amount">¥{{ formatAmount(order.totalAmount) }}</span>
            <span class="pay-tip">最终抵扣与扣款均由服务端计算校验</span>
          </div>

          <div class="points-box">
            <div class="points-row">
              <span class="points-label">使用积分</span>
              <el-input-number
                v-model="pointsUsed"
                class="points-input"
                :min="0"
                :max="maxUsablePoints"
                :step="100"
                step-strictly
                :disabled="paying || pointsLoading || maxUsablePoints <= 0"
                controls-position="right"
              />
              <span class="points-unit">积分</span>
            </div>

            <div class="points-meta">
              <span>可用积分：{{ availablePoints }}</span>
              <span>本单最多可用：{{ maxUsablePoints }}</span>
              <span>
                钱包余额：{{ walletBalance === null ? '-' : `¥${formatAmount(walletBalance)}` }}
              </span>
            </div>

            <div class="points-meta">
              <span>
                预计抵扣：<strong class="points-amount">¥{{ formatAmount(pointsDiscountAmount) }}</strong>
              </span>
              <span>
                现金应付：<strong class="points-amount">¥{{ formatAmount(cashPayAmount) }}</strong>
              </span>
            </div>

            <p v-if="walletInsufficient" class="pay-tip pay-tip-warning">
              钱包余额不足，支付将失败，请先充值
            </p>
            <p v-if="pointsAccountFailed" class="pay-tip">
              积分信息加载失败，本次仅支持余额支付
            </p>
            <p v-else class="pay-tip">
              100 积分抵扣 1 元，须为 100 的整数倍，抵扣后现金支付至少 0.01 元
            </p>
          </div>

          <el-button type="danger" :loading="paying" @click="handlePay">
            余额支付
          </el-button>
        </div>

        <div v-else-if="canConfirmAny" class="pay-info-tip">
          请对已支付的子订单确认收货
        </div>

        <el-divider content-position="left">订单商品</el-divider>

        <div class="merchant-list">
          <div
            v-for="merchantOrder in merchantOrders"
            :key="merchantOrder.merchantOrderId"
            class="merchant-block"
          >
            <div class="merchant-head">
              <div class="merchant-info">
                <span class="merchant-shop">{{ merchantOrder.shopName || '未知商家' }}</span>
                <span class="merchant-sub-no">子订单号：{{ merchantOrder.subOrderNo || '-' }}</span>
              </div>
              <div class="merchant-head-right">
                <el-tag size="small" :type="orderStatusTagType(merchantOrder.status)">
                  {{ orderStatusText(merchantOrder.status) }}
                </el-tag>
                <el-button
                  v-if="canConfirm(merchantOrder)"
                  type="primary"
                  size="small"
                  :loading="confirmingIds.has(merchantOrder.merchantOrderId)"
                  @click="handleConfirmReceipt(merchantOrder)"
                >
                  确认收货
                </el-button>
              </div>
            </div>

            <div class="item-list">
              <div
                v-for="item in merchantOrder.items || []"
                :key="item.orderItemId || `${merchantOrder.merchantOrderId}-${item.productId}`"
                class="item-row"
              >
                <div class="item-cover">
                  <el-image
                    v-if="item.imageUrl"
                    :src="resolveFileUrl(item.imageUrl)"
                    fit="cover"
                    class="item-image"
                  >
                    <template #error>
                      <div class="item-image-placeholder">
                        <el-icon><Picture /></el-icon>
                      </div>
                    </template>
                  </el-image>
                  <div v-else class="item-image-placeholder">
                    <el-icon><Picture /></el-icon>
                  </div>
                </div>

                <div class="item-info">
                  <div class="item-name">{{ itemName(item) }}</div>
                  <div class="item-price">
                    ¥{{ formatAmount(item.price) }} × {{ Number(item.quantity) || 0 }}
                  </div>
                </div>

                <div class="item-amount">¥{{ formatAmount(item.amount) }}</div>

                <div class="item-return">
                  <el-tag
                    v-if="returnRecord(item)"
                    size="small"
                    :type="returnStatusTagType(returnRecord(item).status)"
                  >
                    {{ returnStatusText(returnRecord(item).status) }}
                  </el-tag>
                  <el-button
                    v-else-if="canApplyReturn(item, merchantOrder)"
                    type="warning"
                    size="small"
                    @click="openReturnDialog(item)"
                  >
                    申请退货
                  </el-button>
                  <span
                    v-else-if="merchantOrder.status === 'COMPLETED'"
                    class="item-return-tip"
                  >
                    {{ isWithinReturnWindow(merchantOrder) ? '—' : '已超过24小时' }}
                  </span>
                </div>

                <div class="item-review">
                  <template v-if="reviewRecord(item)">
                    <el-tag type="success" size="small">已评价</el-tag>
                    <el-rate
                      class="item-review-rate"
                      :model-value="reviewRecord(item).rating"
                      disabled
                      size="small"
                    />
                  </template>
                  <el-button
                    v-else-if="canReview(item, merchantOrder)"
                    type="primary"
                    size="small"
                    @click="openReviewDialog(item)"
                  >
                    评价
                  </el-button>
                  <span
                    v-else-if="merchantOrder.status === 'COMPLETED'"
                    class="item-return-tip"
                  >
                    暂不可评价
                  </span>
                </div>
              </div>
            </div>

            <div class="merchant-footer">
              子订单金额：
              <span class="merchant-amount">¥{{ formatAmount(merchantOrder.totalAmount) }}</span>
            </div>
          </div>
        </div>
      </template>
    </el-card>

    <el-dialog v-model="returnDialogVisible" title="申请退货" width="480px">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        class="return-tip"
        title="需在确认收货后24小时内申请；每个订单商品仅可申请一次，提交后由商家审核。"
      />
      <p class="return-product">商品：{{ returnForm.productName }}</p>
      <el-form
        ref="returnFormRef"
        :model="returnForm"
        :rules="returnRules"
        label-width="80px"
      >
        <el-form-item label="退货原因" prop="reason">
          <el-input
            v-model="returnForm.reason"
            type="textarea"
            :rows="4"
            maxlength="1000"
            show-word-limit
            placeholder="请说明退货原因"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="returnDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="returnSubmitting" @click="submitReturn">
          提交申请
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reviewDialogVisible" title="评价商品与商家" width="480px">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="return-tip"
        title="评价关联本次真实交易；同一订单商品仅可评价一次，提交后不可修改。"
      />
      <p class="return-product">商品：{{ reviewForm.productName }}</p>

      <el-form label-width="80px">
        <el-form-item label="评分" required>
          <el-rate
            v-model="reviewForm.rating"
            :max="5"
            show-score
            score-template="{value} 星"
          />
        </el-form-item>

        <el-form-item label="评价内容">
          <el-input
            v-model="reviewForm.content"
            type="textarea"
            :rows="4"
            maxlength="1000"
            show-word-limit
            placeholder="请描述商品与商家服务（选填）"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="reviewDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="reviewSubmitting" @click="submitReview">
          提交评价
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.order-detail-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.detail-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1000px;
  margin: 0 auto 12px;
}

.detail-card {
  max-width: 1000px;
  margin: 0 auto;
}

.detail-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.detail-order-no {
  font-size: 17px;
  font-weight: 700;
  word-break: break-all;
}

.detail-time {
  margin-top: 6px;
  color: #909399;
  font-size: 13px;
}

.detail-desc {
  margin-bottom: 16px;
}

.detail-amount {
  color: #f56c6c;
  font-size: 18px;
  font-weight: 700;
}

.pay-area {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding: 14px 16px;
  margin-bottom: 8px;
  background: #fef0f0;
  border-radius: 8px;
}

.points-box {
  flex: 1 1 320px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 240px;
}

.points-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.points-label {
  color: #606266;
  font-size: 13px;
}

.points-input {
  width: 150px;
}

.points-unit {
  color: #909399;
  font-size: 12px;
}

.points-meta {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  color: #909399;
  font-size: 12px;
}

.points-amount {
  color: #f56c6c;
  font-size: 14px;
}

.pay-tip-warning {
  color: #e6a23c;
}

.order-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.order-actions-tip {
  color: #909399;
  font-size: 12px;
}

.pay-info {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.pay-label {
  color: #909399;
  font-size: 12px;
}

.pay-amount {
  color: #f56c6c;
  font-size: 22px;
  font-weight: 700;
}

.pay-tip {
  color: #909399;
  font-size: 12px;
}

.pay-info-tip {
  margin-bottom: 8px;
  color: #e6a23c;
  font-size: 13px;
}

.merchant-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.merchant-block {
  padding: 14px;
  border: 1px solid #ebeef5;
  border-radius: 8px;
}

.merchant-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding-bottom: 10px;
  border-bottom: 1px dashed #ebeef5;
}

.merchant-info {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.merchant-shop {
  font-weight: 600;
}

.merchant-sub-no {
  color: #909399;
  font-size: 12px;
}

.merchant-head-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.item-list {
  display: flex;
  flex-direction: column;
}

.item-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  border-bottom: 1px solid #f5f7fa;
}

.item-cover {
  flex: 0 0 64px;
  width: 64px;
  height: 64px;
  border-radius: 6px;
  overflow: hidden;
  background: #f5f7fa;
}

.item-image {
  width: 100%;
  height: 100%;
}

.item-image-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  color: #c0c4cc;
  font-size: 20px;
}

.item-info {
  flex: 1;
  min-width: 140px;
}

.item-name {
  font-weight: 600;
  word-break: break-all;
}

.item-price {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
}

.item-amount {
  font-weight: 600;
}

.item-return {
  flex: 0 0 110px;
  display: flex;
  justify-content: flex-end;
}

.item-return-tip {
  color: #c0c4cc;
  font-size: 12px;
}

.item-review {
  flex: 0 0 130px;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
  flex-wrap: wrap;
}

.item-review-rate {
  height: 18px;
}

.return-tip {
  margin-bottom: 12px;
}

.return-product {
  margin: 0 0 12px;
  color: #606266;
  font-size: 13px;
  word-break: break-all;
}

.merchant-footer {
  margin-top: 10px;
  text-align: right;
  font-size: 13px;
}

.merchant-amount {
  color: #f56c6c;
  font-weight: 700;
}
</style>
