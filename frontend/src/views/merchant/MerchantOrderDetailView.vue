<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchMerchantOrderDetail } from '../../api/order'
import { resolveFileUrl } from '../../utils/fileUrl'
import {
  formatAmount,
  formatDateTime,
  orderStatusTagType,
  orderStatusText,
} from '../../utils/order'

const route = useRoute()
const router = useRouter()

const order = ref(null)
const loading = ref(false)
const loadError = ref(false)
const loadErrorMessage = ref('')
const merchantError = ref(false)

// 请求序号，避免较早的请求覆盖较新的详情数据
let requestSeq = 0

const items = computed(() => order.value?.items || [])

async function loadDetail() {
  const id = route.params.id

  if (!id) {
    loadError.value = true
    loadErrorMessage.value = '缺少商家订单 ID'
    return
  }

  const seq = ++requestSeq

  loading.value = true
  loadError.value = false
  loadErrorMessage.value = ''
  merchantError.value = false

  try {
    const data = await fetchMerchantOrderDetail(id)

    if (seq !== requestSeq) {
      return
    }

    order.value = data || null
  } catch (error) {
    if (seq !== requestSeq) {
      return
    }

    const message = error?.message || '订单详情加载失败，请稍后重试'

    order.value = null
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

watch(() => route.params.id, loadDetail, { immediate: true })
</script>

<template>
  <div class="merchant-order-detail-page">
    <div class="detail-topbar">
      <el-button link @click="router.push({ name: 'merchantOrders' })">返回订单管理</el-button>
      <el-button link type="primary" :loading="loading" @click="loadDetail">刷新</el-button>
    </div>

    <el-card v-loading="loading" class="detail-card" shadow="never">
      <template #header>
        <div class="detail-header">
          <span class="detail-title">订单详情</span>
          <el-tag v-if="order" :type="orderStatusTagType(order.status)" size="small">
            {{ orderStatusText(order.status) }}
          </el-tag>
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
          <el-button @click="router.push({ name: 'merchantOrders' })">返回订单管理</el-button>
        </template>
      </el-result>

      <el-result
        v-else-if="loadError"
        icon="error"
        title="订单详情加载失败"
        :sub-title="loadErrorMessage"
      >
        <template #extra>
          <el-button type="primary" :loading="loading" @click="loadDetail">重试</el-button>
          <el-button @click="router.push({ name: 'merchantOrders' })">返回订单管理</el-button>
        </template>
      </el-result>

      <template v-else-if="order">
        <el-descriptions :column="2" border class="detail-descriptions">
          <el-descriptions-item label="子订单号">
            {{ order.subOrderNo || '-' }}
          </el-descriptions-item>
          <el-descriptions-item label="主订单号">
            {{ order.orderNo || '-' }}
          </el-descriptions-item>
          <el-descriptions-item label="店铺名称">
            {{ order.shopName || '-' }}
          </el-descriptions-item>
          <el-descriptions-item label="订单金额">
            ¥{{ formatAmount(order.totalAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="订单状态">
            {{ orderStatusText(order.status) }}
          </el-descriptions-item>
          <el-descriptions-item label="创建时间">
            {{ formatDateTime(order.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="完成时间">
            {{ formatDateTime(order.completedAt) }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="items-title">商品明细</div>

        <el-table :data="items" border class="items-table">
          <el-table-column label="图片" width="90">
            <template #default="{ row }">
              <el-image
                v-if="row.imageUrl"
                :src="resolveFileUrl(row.imageUrl)"
                :preview-src-list="[row.imageUrl]"
                fit="cover"
                class="item-image"
              >
                <template #error>
                  <span class="image-fallback">加载失败</span>
                </template>
              </el-image>
              <span v-else class="image-fallback">暂无图片</span>
            </template>
          </el-table-column>

          <el-table-column label="商品名称" min-width="220">
            <template #default="{ row }">
              {{ row.productName || '-' }}
            </template>
          </el-table-column>

          <el-table-column label="成交单价" width="120">
            <template #default="{ row }">
              ¥{{ formatAmount(row.price) }}
            </template>
          </el-table-column>

          <el-table-column label="数量" width="90">
            <template #default="{ row }">
              {{ row.quantity ?? '-' }}
            </template>
          </el-table-column>

          <el-table-column label="小计" width="120">
            <template #default="{ row }">
              ¥{{ formatAmount(row.amount) }}
            </template>
          </el-table-column>
        </el-table>
      </template>

      <el-empty v-else-if="!loading" description="暂无订单信息" />
    </el-card>
  </div>
</template>

<style scoped>
.merchant-order-detail-page {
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
  align-items: center;
  justify-content: space-between;
}

.detail-title {
  font-size: 17px;
  font-weight: 700;
}

.detail-descriptions {
  margin-bottom: 18px;
}

.items-title {
  margin-bottom: 10px;
  font-size: 15px;
  font-weight: 600;
}

.items-table {
  width: 100%;
}

.item-image {
  width: 56px;
  height: 56px;
  border-radius: 4px;
}

.image-fallback {
  color: #909399;
  font-size: 12px;
}
</style>
