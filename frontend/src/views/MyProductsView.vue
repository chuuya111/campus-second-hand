<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteProduct,
  getMyProducts,
  putProductOnSale,
  takeProductOffSale,
} from '../api/product'
import { formatDateTime } from '../utils/order'
import { productStatusTagType, productStatusText } from '../utils/product'

const router = useRouter()

const products = ref([])
const loading = ref(false)
const loadError = ref(false)
const loadErrorMessage = ref('')
const merchantNotApproved = ref(false)
const acting = reactive({ id: null, type: '' })

const isEmpty = computed(
  () => !loading.value && !loadError.value && products.value.length === 0
)

function canEdit(product) {
  return product.status !== 'ON_SALE'
}

function canDelete(product) {
  return product.status !== 'ON_SALE'
}

function canPutOnSale(product) {
  return product.status === 'APPROVED' || product.status === 'OFF_SALE'
}

function canTakeOffSale(product) {
  return product.status === 'ON_SALE'
}

function isActing(product, type) {
  return acting.id === product.id && acting.type === type
}

function isBusy() {
  return acting.id !== null
}

async function loadProducts() {
  loading.value = true
  loadError.value = false
  loadErrorMessage.value = ''
  merchantNotApproved.value = false

  try {
    products.value = await getMyProducts()
  } catch (error) {
    products.value = []
    loadError.value = true
    loadErrorMessage.value = error.message || '商品加载失败，请稍后重试'

    if (error.response?.status === 403) {
      merchantNotApproved.value = true
    }

    if (!error.isMessageShown) {
      ElMessage.error(loadErrorMessage.value)
    }
  } finally {
    loading.value = false
  }
}

async function confirmAction(product, type) {
  const name = product.name || '该商品'

  const config = {
    onSale: {
      title: '上架商品',
      message: `确定上架“${name}”吗？上架后买家可见并可下单。`,
      confirmButtonText: '上架',
    },
    offSale: {
      title: '下架商品',
      message: `确定下架“${name}”吗？下架后买家将无法购买。`,
      confirmButtonText: '下架',
    },
    delete: {
      title: '删除商品',
      message: `确定删除“${name}”吗？删除后不可恢复。`,
      confirmButtonText: '删除',
    },
  }[type]

  try {
    await ElMessageBox.confirm(config.message, config.title, {
      type: 'warning',
      confirmButtonText: config.confirmButtonText,
      cancelButtonText: '取消',
    })

    return true
  } catch {
    return false
  }
}

async function handleAction(product, type) {
  if (isBusy()) {
    return
  }

  const confirmed = await confirmAction(product, type)

  if (!confirmed) {
    return
  }

  acting.id = product.id
  acting.type = type

  try {
    let body

    if (type === 'onSale') {
      body = await putProductOnSale(product.id)
    } else if (type === 'offSale') {
      body = await takeProductOffSale(product.id)
    } else {
      body = await deleteProduct(product.id)
    }

    ElMessage.success(body?.message || '操作成功')
    await loadProducts()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '操作失败，请稍后重试')
    }
  } finally {
    acting.id = null
    acting.type = ''
  }
}

function goCreate() {
  router.push({ name: 'merchantProductCreate' })
}

function goEdit(product) {
  router.push({
    name: 'merchantProductEdit',
    params: { id: product.id },
  })
}

onMounted(loadProducts)
</script>

<template>
  <div class="my-products-page">
    <div class="products-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" :loading="loading" @click="loadProducts">
        刷新
      </el-button>
      <el-button
        v-if="!merchantNotApproved"
        type="primary"
        size="small"
        @click="goCreate"
      >
        发布商品
      </el-button>
    </div>

    <el-card class="products-card" shadow="never">
      <template #header>
        <div class="products-header">
          <span class="products-title">我的商品</span>
          <span class="products-count">共 {{ products.length }} 件</span>
        </div>
      </template>

      <el-result
        v-if="merchantNotApproved"
        icon="warning"
        title="需要先完成商家入驻审核"
        :sub-title="loadErrorMessage || '只有审核通过的商家才能管理商品'"
      >
        <template #extra>
          <el-button
            type="primary"
            @click="router.push({ name: 'merchantApply' })"
          >
            前往商家入驻
          </el-button>
          <el-button @click="router.push({ name: 'home' })">返回首页</el-button>
        </template>
      </el-result>

      <el-result
        v-else-if="loadError"
        icon="error"
        title="商品加载失败"
        :sub-title="loadErrorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="loadProducts">重试</el-button>
        </template>
      </el-result>

      <el-empty
        v-else-if="isEmpty"
        description="还没有发布商品"
      >
        <el-button type="primary" @click="goCreate">去发布商品</el-button>
      </el-empty>

      <el-table
        v-else
        v-loading="loading"
        :data="products"
        border
        class="products-table"
      >
        <el-table-column prop="name" label="商品名称" min-width="180">
          <template #default="{ row }">
            <span class="product-name">{{ row.name || '-' }}</span>
          </template>
        </el-table-column>

        <el-table-column label="价格" width="110">
          <template #default="{ row }">
            ¥{{ Number(row.price ?? 0).toFixed(2) }}
          </template>
        </el-table-column>

        <el-table-column prop="stock" label="库存" width="80" />
        <el-table-column prop="sales" label="销量" width="80" />
        <el-table-column prop="conditionLevel" label="成色" width="100" />

        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="productStatusTagType(row.status)" size="small">
              {{ productStatusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column label="创建时间" width="180">
          <template #default="{ row }">
            {{ formatDateTime(row.createdAt) }}
          </template>
        </el-table-column>

        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="canPutOnSale(row)"
              type="success"
              link
              :loading="isActing(row, 'onSale')"
              :disabled="isBusy()"
              @click="handleAction(row, 'onSale')"
            >
              上架
            </el-button>

            <el-button
              v-if="canTakeOffSale(row)"
              type="warning"
              link
              :loading="isActing(row, 'offSale')"
              :disabled="isBusy()"
              @click="handleAction(row, 'offSale')"
            >
              下架
            </el-button>

            <el-button
              v-if="canEdit(row)"
              type="primary"
              link
              :disabled="isBusy()"
              @click="goEdit(row)"
            >
              编辑
            </el-button>

            <el-button
              v-if="canDelete(row)"
              type="danger"
              link
              :loading="isActing(row, 'delete')"
              :disabled="isBusy()"
              @click="handleAction(row, 'delete')"
            >
              删除
            </el-button>

            <span v-if="row.status === 'ON_SALE'" class="action-tip">
              出售中商品需先下架
            </span>
          </template>
        </el-table-column>
      </el-table>

      <p v-if="!merchantNotApproved && !loadError" class="products-tip">
        商品发布或编辑后需管理员重新审核，审核通过后还需手动上架才会对买家展示。
      </p>
    </el-card>
  </div>
</template>

<style scoped>
.my-products-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.products-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1150px;
  margin: 0 auto 12px;
}

.products-card {
  max-width: 1150px;
  margin: 0 auto;
}

.products-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.products-title {
  font-size: 17px;
  font-weight: 700;
}

.products-count {
  color: #909399;
  font-size: 13px;
}

.products-table {
  width: 100%;
}

.product-name {
  word-break: break-all;
}

.action-tip {
  color: #909399;
  font-size: 12px;
}

.products-tip {
  margin: 12px 0 0;
  color: #909399;
  font-size: 12px;
}
</style>
