<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchAdminReviews } from '../../api/review'
import { formatDateTime } from '../../utils/order'

const router = useRouter()

const PAGE_SIZE = 10

const filters = reactive({
  reviewType: '',
  merchantId: '',
  userId: '',
  valid: '',
})

const list = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const error = ref(false)
const errorMessage = ref('')

const reviewTypeOptions = [
  { label: '全部类型', value: '' },
  { label: '买家评价商家', value: 'BUYER_TO_SELLER' },
  { label: '商家评价买家', value: 'MERCHANT_TO_BUYER' },
]

const validOptions = [
  { label: '全部评价', value: '' },
  { label: '有效评价', value: 'true' },
  { label: '无效评价（已退款）', value: 'false' },
]

function reviewTypeText(value) {
  return value === 'MERCHANT_TO_BUYER' ? '商家评价买家' : '买家评价商家'
}

function toId(value) {
  const text = String(value ?? '').trim()

  if (!text) {
    return undefined
  }

  return /^\d+$/.test(text) ? Number(text) : text
}

async function loadReviews() {
  loading.value = true
  error.value = false
  errorMessage.value = ''

  const params = {
    page: page.value,
    size: PAGE_SIZE,
  }

  if (filters.reviewType) {
    params.reviewType = filters.reviewType
  }

  const merchantId = toId(filters.merchantId)

  if (merchantId !== undefined) {
    params.merchantId = merchantId
  }

  const userId = toId(filters.userId)

  if (userId !== undefined) {
    params.userId = userId
  }

  if (filters.valid !== '') {
    params.valid = filters.valid === 'true'
  }

  try {
    const data = await fetchAdminReviews(params)

    list.value = Array.isArray(data?.list) ? data.list : []
    total.value = Number(data?.total ?? 0)
  } catch (err) {
    list.value = []
    total.value = 0
    error.value = true
    errorMessage.value = err?.message || '评价记录加载失败，请稍后重试'

    if (!err?.isMessageShown) {
      ElMessage.error(errorMessage.value)
    }
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  page.value = 1
  loadReviews()
}

function handleReset() {
  filters.reviewType = ''
  filters.merchantId = ''
  filters.userId = ''
  filters.valid = ''
  page.value = 1
  loadReviews()
}

function handlePageChange(nextPage) {
  page.value = nextPage
  loadReviews()
}

onMounted(loadReviews)
</script>

<template>
  <div class="admin-review-page">
    <div class="admin-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" @click="router.push({ name: 'adminUsers' })">
        用户管理
      </el-button>
      <el-button link type="primary" @click="router.push({ name: 'adminMerchants' })">
        商家审核
      </el-button>
      <el-button link type="primary" @click="router.push({ name: 'adminProducts' })">
        商品审核
      </el-button>
      <el-button link type="primary" :loading="loading" @click="loadReviews">刷新</el-button>
    </div>

    <el-card class="admin-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">评价管理</span>
          <span class="admin-count">共 {{ total }} 条评价记录</span>
        </div>
      </template>

      <el-form :inline="true" class="filter-form">
        <el-form-item label="评价类型">
          <el-select v-model="filters.reviewType" placeholder="全部类型" clearable style="width: 180px">
            <el-option
              v-for="option in reviewTypeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="商家ID">
          <el-input v-model="filters.merchantId" placeholder="商家ID" clearable style="width: 130px" />
        </el-form-item>

        <el-form-item label="用户ID">
          <el-input v-model="filters.userId" placeholder="评价人/被评价人" clearable style="width: 150px" />
        </el-form-item>

        <el-form-item label="有效性">
          <el-select v-model="filters.valid" placeholder="全部评价" style="width: 170px">
            <el-option
              v-for="option in validOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <el-alert
        v-if="error"
        type="error"
        :title="errorMessage"
        :closable="false"
        show-icon
        class="error-alert"
      />

      <el-empty v-if="!loading && !error && list.length === 0" description="没有符合条件的评价记录" />

      <template v-else>
        <el-table v-loading="loading" :data="list" border>
          <el-table-column prop="id" label="评价ID" width="90" />

          <el-table-column label="类型" width="130">
            <template #default="{ row }">{{ reviewTypeText(row.reviewType) }}</template>
          </el-table-column>

          <el-table-column label="商品" min-width="160">
            <template #default="{ row }">{{ row.productName || '-' }}</template>
          </el-table-column>

          <el-table-column label="商家" min-width="140">
            <template #default="{ row }">
              {{ row.shopName || '-' }}
              <span class="muted-text">(ID {{ row.merchantId ?? '-' }})</span>
            </template>
          </el-table-column>

          <el-table-column label="评价人 → 被评价人" min-width="180">
            <template #default="{ row }">
              {{ row.reviewerName || '-' }} → {{ row.revieweeName || '-' }}
            </template>
          </el-table-column>

          <el-table-column label="星级" width="150">
            <template #default="{ row }">
              <el-rate :model-value="row.rating" disabled size="small" />
            </template>
          </el-table-column>

          <el-table-column label="评价内容" min-width="200">
            <template #default="{ row }">
              <span class="review-content">{{ row.content || '-' }}</span>
            </template>
          </el-table-column>

          <el-table-column label="有效性" width="110">
            <template #default="{ row }">
              <el-tag v-if="row.valid" type="success" size="small">有效</el-tag>
              <el-tag v-else type="info" size="small">已退款</el-tag>
            </template>
          </el-table-column>

          <el-table-column label="评价时间" width="180">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>

        <el-pagination
          class="admin-pagination"
          background
          layout="total, prev, pager, next"
          :total="total"
          :page-size="PAGE_SIZE"
          :current-page="page"
          :disabled="loading"
          @current-change="handlePageChange"
        />
      </template>
    </el-card>
  </div>
</template>

<style scoped>
.admin-review-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.admin-topbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  max-width: 1250px;
  margin: 0 auto 12px;
}

.admin-card {
  max-width: 1250px;
  margin: 0 auto;
}

.admin-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.admin-title {
  font-size: 16px;
  font-weight: 600;
}

.admin-count {
  color: #909399;
  font-size: 13px;
}

.filter-form {
  margin-bottom: 4px;
}

.error-alert {
  margin-bottom: 12px;
}

.review-content {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

.muted-text {
  color: #c0c4cc;
  font-size: 12px;
}

.admin-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
