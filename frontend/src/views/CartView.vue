<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Picture } from '@element-plus/icons-vue'
import { useCartStore } from '../stores/cart'
import { createOrder } from '../api/order'
import { resolveFileUrl } from '../utils/fileUrl'

const router = useRouter()
const cartStore = useCartStore()

const loadError = ref(false)
const errorMessage = ref('')
const updatingIds = ref(new Set())
const removingIds = ref(new Set())
const selectingIds = ref(new Set())
const selectingAll = ref(false)
const submitting = ref(false)

const items = computed(() => cartStore.currentItems)
const summary = computed(() => cartStore.currentSummary)

const unselectedItems = computed(
  () => items.value.filter((item) => item.selected !== 1)
)
const unselectedItemCount = computed(() => unselectedItems.value.length)
const unselectedQuantity = computed(
  () => unselectedItems.value.reduce((sum, item) => sum + (Number(item.quantity) || 0), 0)
)
// 只有勾选且当前可购买的商品才会进入本次订单
const selectedSelectableItems = computed(
  () => items.value.filter((item) => item.selected === 1 && item.available)
)
const selectedSelectableIds = computed(
  () => selectedSelectableItems.value.map((item) => item.id)
)
const selectedSelectableQuantity = computed(
  () => selectedSelectableItems.value.reduce(
    (sum, item) => sum + (Number(item.quantity) || 0),
    0
  )
)
const selectedUnavailableCount = computed(
  () => items.value.filter((item) => item.selected === 1 && !item.available).length
)
// 全选只针对当前可购买的商品，避免把不可购买商品带入结算
const selectableItems = computed(() => items.value.filter((item) => item.available))
const allSelectableSelected = computed(
  () => selectableItems.value.length > 0
    && selectableItems.value.every((item) => item.selected === 1)
)
const selectAllIndeterminate = computed(
  () => selectedSelectableItems.value.length > 0 && !allSelectableSelected.value
)
// 本次结算金额只使用后端 selectedAmount，前端不自行汇总
const settleAmount = computed(() => Number(summary.value.selectedAmount ?? 0).toFixed(2))
const canSettle = computed(() => selectedSelectableIds.value.length > 0)

function itemName(item) {
  return item.product?.name || '商品信息已失效'
}

function maxQuantity(item) {
  const stock = Number(item.product?.stock)

  if (Number.isFinite(stock) && stock > 0) {
    return stock
  }

  return Number(item.quantity) || 1
}

async function loadCart() {
  loadError.value = false
  errorMessage.value = ''

  try {
    await cartStore.fetchCart()
  } catch (error) {
    loadError.value = true
    errorMessage.value = error.message || '购物车加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(errorMessage.value)
    }
  }
}

async function handleQuantityChange(item, value) {
  const quantity = Number(value)

  if (!Number.isInteger(quantity) || quantity < 1) {
    return
  }

  if (quantity === Number(item.quantity) || updatingIds.value.has(item.id)) {
    return
  }

  updatingIds.value.add(item.id)

  try {
    await cartStore.updateQuantity(item.id, quantity)
    ElMessage.success('数量已更新')
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '数量修改失败')
    }
  } finally {
    updatingIds.value.delete(item.id)
    await loadCart()
  }
}

async function handleRemove(item) {
  if (removingIds.value.has(item.id)) {
    return
  }

  try {
    await ElMessageBox.confirm(
      `确定将“${itemName(item)}”移出购物车吗？`,
      '提示',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' }
    )
  } catch {
    return
  }

  removingIds.value.add(item.id)

  try {
    const body = await cartStore.removeItem(item.id)
    ElMessage.success(body?.message || '删除成功')
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '删除失败')
    }
  } finally {
    removingIds.value.delete(item.id)
    await loadCart()
  }
}

async function handleItemSelect(item, checked) {
  if (selectingIds.value.has(item.id)) {
    return
  }

  selectingIds.value.add(item.id)

  try {
    await cartStore.setSelected(item.id, checked ? 1 : 0)
    await loadCart()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '勾选状态修改失败')
    }
  } finally {
    selectingIds.value.delete(item.id)
  }
}

async function handleSelectAll(checked) {
  if (selectingAll.value) {
    return
  }

  if (checked && selectableItems.value.length === 0) {
    ElMessage.warning('购物车中没有可勾选的商品')
    return
  }

  selectingAll.value = true

  try {
    if (checked) {
      await cartStore.setSelectedBatch(
        selectableItems.value.map((item) => item.id),
        1
      )
    } else {
      // 不传 itemIds：后端取消当前用户全部购物车记录的勾选
      await cartStore.setSelectedBatch([], 0)
    }

    await loadCart()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '勾选状态修改失败')
    }

    await loadCart()
  } finally {
    selectingAll.value = false
  }
}

async function handleCheckout() {
  if (submitting.value) {
    return
  }

  if (items.value.length === 0) {
    ElMessage.warning('购物车中没有可结算的商品')
    return
  }

  if (!canSettle.value) {
    ElMessage.warning(
      selectedUnavailableCount.value > 0
        ? '已选商品当前均不可购买，无法提交订单'
        : '购物车中没有已选中的商品，无法提交订单'
    )
    return
  }

  const unselectedTip = unselectedItemCount.value > 0
    ? `另有 ${unselectedItemCount.value} 种商品（共 ${unselectedQuantity.value} 件）未选中，不会参与本次结算。`
    : ''
  const unavailableTip = selectedUnavailableCount.value > 0
    ? `已选商品中有 ${selectedUnavailableCount.value} 种当前不可购买，不会参与本次结算。`
    : ''

  try {
    await ElMessageBox.confirm(
      `本次将结算已勾选且可购买的 ${selectedSelectableQuantity.value} 件商品`
        + `（共 ${selectedSelectableIds.value.length} 种），服务端结算金额 ¥${settleAmount.value}。`
        + `${unselectedTip}${unavailableTip}`
        + '最终订单金额以服务端下单结算结果为准，确定提交吗？',
      '提交订单',
      { type: 'warning', confirmButtonText: '提交订单', cancelButtonText: '取消' }
    )
  } catch {
    return
  }

  submitting.value = true

  try {
    // 只提交已勾选且可购买的购物车记录，后端会再次校验归属、勾选状态与购买条件
    const body = await createOrder(selectedSelectableIds.value)
    const created = body?.data || {}
    ElMessage.success(body?.message || '订单创建成功')

    await loadCart()

    if (created.orderId !== undefined && created.orderId !== null) {
      router.push({ name: 'orderDetail', params: { id: created.orderId } })
    } else {
      router.push({ name: 'orderList' })
    }
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '订单创建失败')
    }

    await loadCart()
  } finally {
    submitting.value = false
  }
}

onMounted(loadCart)
</script>

<template>
  <div class="cart-page">
    <div class="cart-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" :loading="cartStore.loading" @click="loadCart">
        刷新
      </el-button>
    </div>

    <el-card class="cart-card" shadow="never">
      <template #header>
        <div class="cart-header">
          <div class="cart-header-left">
            <el-checkbox
              :model-value="allSelectableSelected"
              :indeterminate="selectAllIndeterminate"
              :disabled="selectingAll || selectableItems.length === 0"
              @change="handleSelectAll"
            >
              全选
            </el-checkbox>
            <span class="cart-title">我的购物车</span>
          </div>
          <span class="cart-count">共 {{ summary.totalQuantity }} 件</span>
        </div>
      </template>

      <el-result
        v-if="loadError"
        icon="error"
        title="购物车加载失败"
        :sub-title="errorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="loadCart">重试</el-button>
        </template>
      </el-result>

      <el-empty
        v-else-if="items.length === 0 && !cartStore.loading"
        description="购物车还是空的"
      >
        <el-button type="primary" @click="router.push({ name: 'home' })">
          去逛逛
        </el-button>
      </el-empty>

      <div v-else class="cart-list" v-loading="cartStore.loading">
        <div
          v-for="item in items"
          :key="item.id"
          class="cart-item"
          :class="{
            'cart-item--available': item.available,
            'cart-item--unavailable': !item.available,
            'cart-item--selected': item.selected === 1,
            'cart-item--unselected': item.selected !== 1,
          }"
        >
          <div class="cart-select">
            <el-checkbox
              :model-value="item.selected === 1"
              :disabled="selectingIds.has(item.id) || (!item.available && item.selected !== 1)"
              @change="(checked) => handleItemSelect(item, checked)"
            />
          </div>

          <div class="cart-cover">
            <el-image
              v-if="item.product?.imageUrl"
              :src="resolveFileUrl(item.product.imageUrl)"
              fit="cover"
              class="cart-image"
            >
              <template #error>
                <div class="cart-image-placeholder">
                  <el-icon><Picture /></el-icon>
                </div>
              </template>
            </el-image>
            <div v-else class="cart-image-placeholder">
              <el-icon><Picture /></el-icon>
            </div>
          </div>

          <div class="cart-info">
            <div class="cart-name">{{ itemName(item) }}</div>
            <div class="cart-tags">
              <el-tag v-if="item.selected === 1" size="small" type="primary">已选</el-tag>
              <el-tag v-else size="small" type="warning">未选</el-tag>
              <el-tag v-if="item.product?.conditionLevel" size="small" type="info">
                {{ item.product.conditionLevel }}
              </el-tag>
              <el-tag v-if="item.available" size="small" type="success">可购买</el-tag>
              <el-tag v-else size="small" type="danger">
                {{ item.unavailableReason || '商品不可购买' }}
              </el-tag>
            </div>
            <div class="cart-price">单价：¥{{ Number(item.product?.price ?? 0).toFixed(2) }}</div>
          </div>

          <div class="cart-quantity">
            <el-input-number
              :model-value="item.quantity"
              :min="1"
              :max="maxQuantity(item)"
              :disabled="!item.available || updatingIds.has(item.id)"
              size="small"
              controls-position="right"
              @change="(value) => handleQuantityChange(item, value)"
            />
          </div>

          <div class="cart-subtotal">
            <span class="subtotal-label">小计</span>
            <span class="subtotal-value">¥{{ Number(item.subtotal ?? 0).toFixed(2) }}</span>
            <span v-if="item.selected !== 1" class="subtotal-note">不参与结算</span>
          </div>

          <div class="cart-actions">
            <el-button
              type="danger"
              link
              :loading="removingIds.has(item.id)"
              @click="handleRemove(item)"
            >
              删除
            </el-button>
          </div>
        </div>
      </div>

      <div v-if="items.length > 0" class="cart-summary">
        <div class="summary-main">
          <div class="summary-text">
            <div class="summary-amount">
              本次结算金额（服务端返回）：
              <span class="amount-value">¥{{ settleAmount }}</span>
            </div>
            <p class="summary-tip">
              已勾选且可购买 {{ selectedSelectableQuantity }} 件商品（共 {{ selectedSelectableIds.length }} 种），
              最终订单金额以后端下单结算为准
            </p>
            <p v-if="unselectedItemCount > 0" class="summary-warning">
              另有 {{ unselectedItemCount }} 种商品（共 {{ unselectedQuantity }} 件）未选中，不会参与本次结算
            </p>
            <p v-if="selectedUnavailableCount > 0" class="summary-warning">
              已勾选的商品中有 {{ selectedUnavailableCount }} 种当前不可购买，不会参与本次结算
            </p>
            <p v-if="!canSettle" class="summary-danger">
              {{ selectedUnavailableCount > 0 ? '已选商品当前均不可购买，无法提交订单' : '没有已勾选且可购买的商品，无法提交订单' }}
            </p>
          </div>
          <el-button
            type="danger"
            size="large"
            :loading="submitting"
            :disabled="!canSettle"
            @click="handleCheckout"
          >
            去结算
          </el-button>
        </div>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.cart-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.cart-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1000px;
  margin: 0 auto 12px;
}

.cart-card {
  max-width: 1000px;
  margin: 0 auto;
}

.cart-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.cart-header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.cart-title {
  font-size: 17px;
  font-weight: 700;
}

.cart-count {
  color: #909399;
  font-size: 13px;
}

.cart-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 120px;
}

.cart-item {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px;
  background: #fff;
  border: 1px solid #e6eef8;
  border-radius: 14px;
  transition: border-color 0.18s ease, box-shadow 0.18s ease, background-color 0.18s ease;
}

.cart-item:hover {
  border-color: #c7dcfd;
  box-shadow: 0 6px 18px rgba(30, 64, 175, 0.06);
}

.cart-item--selected {
  background: linear-gradient(120deg, #f7fbff 0%, #f3fbf8 100%);
  border-color: rgba(59, 130, 246, 0.45);
  box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.08);
}

.cart-item--unavailable {
  background: #fbfcfe;
}

.cart-item--unselected {
  opacity: 0.68;
  background: #fbfcfe;
}

.cart-item--unselected .cart-name {
  color: #8a97a6;
}

.cart-select {
  flex: 0 0 24px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.cart-cover {
  flex: 0 0 92px;
  width: 92px;
  height: 92px;
  border-radius: 12px;
  overflow: hidden;
  background: linear-gradient(135deg, #eef5ff 0%, #ecfdf8 100%);
}

.cart-image {
  width: 100%;
  height: 100%;
}

.cart-image-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  color: #c0c4cc;
  font-size: 24px;
}

.cart-info {
  flex: 1;
  min-width: 160px;
}

.cart-name {
  font-weight: 600;
  margin-bottom: 6px;
  word-break: break-all;
}

.cart-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 6px;
}

.cart-price {
  color: var(--brand-orange);
  font-size: 13px;
  font-weight: 600;
}

.cart-quantity {
  flex: 0 0 130px;
}

.cart-subtotal {
  flex: 0 0 120px;
  text-align: right;
}

.subtotal-label {
  display: block;
  color: #909399;
  font-size: 12px;
}

.subtotal-value {
  color: #f56c6c;
  font-weight: 700;
}

.subtotal-note {
  display: block;
  margin-top: 4px;
  color: #e6a23c;
  font-size: 12px;
}

.cart-actions {
  flex: 0 0 56px;
  text-align: right;
}

.cart-summary {
  margin-top: 20px;
  padding: 18px;
  border: 1px solid #e6eef8;
  border-radius: 16px;
  background: linear-gradient(120deg, #f6faff 0%, #f2fbf8 100%);
}

.summary-main {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 16px;
  flex-wrap: wrap;
}

.summary-text {
  text-align: right;
}

.summary-amount {
  font-size: 15px;
}

.amount-value {
  color: var(--brand-orange);
  font-size: 24px;
  font-weight: 800;
}

.summary-tip {
  margin: 6px 0 0;
  color: #909399;
  font-size: 12px;
}

.summary-warning {
  margin: 6px 0 0;
  color: #e6a23c;
  font-size: 12px;
}

.summary-danger {
  margin: 6px 0 0;
  color: #f56c6c;
  font-size: 12px;
}

@media (max-width: 720px) {
  .cart-item {
    flex-wrap: wrap;
    gap: 10px;
  }

  .cart-cover {
    flex: 0 0 72px;
    width: 72px;
    height: 72px;
  }

  .cart-info {
    flex: 1 1 calc(100% - 130px);
    min-width: 0;
  }

  .cart-quantity {
    flex: 0 0 120px;
  }

  .cart-subtotal {
    flex: 1 1 auto;
    text-align: left;
  }

  .cart-actions {
    flex: 0 0 auto;
    margin-left: auto;
  }

  .summary-main {
    justify-content: space-between;
  }

  .summary-text {
    text-align: left;
  }
}
</style>
