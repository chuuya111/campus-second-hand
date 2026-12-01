<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import { getProducts } from '../api/product'
import { getCategories } from '../api/category'
import ProductCard from '../components/ProductCard.vue'

const router = useRouter()
const authStore = useAuthStore()

const PAGE_SIZE = 12

const title = ref('校园二手交易平台')
const keywordInput = ref('')
const activeKeyword = ref('')
const activeCategoryId = ref(null)
// 空字符串表示默认排序，后端按创建时间倒序
const activeSort = ref('')

const sortOptions = [
  { label: '默认排序', value: '' },
  { label: '价格从低到高', value: 'price_asc' },
  { label: '价格从高到低', value: 'price_desc' },
  { label: '销量从高到低', value: 'sales_desc' },
  { label: '好评率从高到低', value: 'rating_desc' },
]
const page = ref(1)
const total = ref(0)
const products = ref([])
const loading = ref(false)
const loadError = ref(false)
const categories = ref([])
const categoriesLoading = ref(false)
const categoriesError = ref(false)

const roleLabels = {
  USER: '普通用户',
  ADMIN: '管理员',
}

const currentRoleText = computed(
  () => roleLabels[authStore.userInfo?.role] || authStore.userInfo?.role || ''
)

const emptyDescription = computed(
  () => (activeKeyword.value ? '没有找到相关商品' : '暂无在售商品')
)

let requestSeq = 0

async function fetchProducts() {
  const seq = ++requestSeq
  loading.value = true
  loadError.value = false

  const params = {
    page: page.value,
    size: PAGE_SIZE,
  }

  if (activeCategoryId.value !== null) {
    params.categoryId = activeCategoryId.value
  }

  if (activeKeyword.value) {
    params.keyword = activeKeyword.value
  }

  if (activeSort.value) {
    params.sort = activeSort.value
  }

  try {
    const data = await getProducts(params)

    if (seq !== requestSeq) {
      return
    }

    products.value = Array.isArray(data?.records) ? data.records : []
    total.value = Number(data?.total) || 0
  } catch (error) {
    if (seq !== requestSeq) {
      return
    }

    products.value = []
    total.value = 0
    loadError.value = true

    if (!error.isMessageShown) {
      ElMessage.error(error.message || '商品加载失败，请稍后重试')
    }
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

async function fetchCategories() {
  categoriesLoading.value = true
  categoriesError.value = false

  try {
    const data = await getCategories()

    categories.value = Array.isArray(data) ? data : []
  } catch (error) {
    categories.value = []
    categoriesError.value = true

    if (!error.isMessageShown) {
      ElMessage.error(error.message || '分类加载失败')
    }
  } finally {
    categoriesLoading.value = false
  }
}

function handleSearch() {
  const keyword = keywordInput.value.trim()

  if (keyword === activeKeyword.value && page.value === 1) {
    return
  }

  activeKeyword.value = keyword
  page.value = 1
  fetchProducts()
}

function handleCategoryChange(categoryId) {
  if (activeCategoryId.value === categoryId) {
    return
  }

  activeCategoryId.value = categoryId
  page.value = 1
  fetchProducts()
}

function handleSortChange(sort) {
  activeSort.value = sort
  page.value = 1
  fetchProducts()
}

function handlePageChange(targetPage) {
  page.value = targetPage
  fetchProducts()
}

function goDetail(id) {
  if (id === null || id === undefined) {
    return
  }

  router.push({ name: 'productDetail', params: { id } })
}

function goShop(merchantId) {
  if (merchantId === null || merchantId === undefined) {
    return
  }

  router.push({ name: 'shop', params: { id: merchantId } })
}

async function handleLogout() {
  authStore.logout()
  ElMessage.success('已退出登录')

  try {
    await router.replace({ name: 'login' })
  } catch {
    // 状态已清理，跳转失败不影响退出结果
  }
}

onMounted(() => {
  fetchCategories()
  fetchProducts()
})
</script>

<template>
  <div class="home">
    <header class="home-topbar">
      <div class="home-brand">
        <span class="brand-mark">校</span>
        <span class="brand-text">
          <strong>{{ title }}</strong>
          <small>校园闲置 · 放心交易</small>
        </span>
      </div>

      <div class="home-user">
        <template v-if="authStore.isLoggedIn">
          <el-tag v-if="currentRoleText" size="small" type="success">
            {{ currentRoleText }}
          </el-tag>
          <span class="home-username">{{ authStore.userInfo?.username || '-' }}</span>
          <el-button link type="primary" @click="router.push({ name: 'profile' })">
            个人资料
          </el-button>
          <el-button
            link
            type="primary"
            @click="router.push({ name: authStore.isAdmin ? 'adminPlatformWallet' : 'wallet' })"
          >
            我的钱包
          </el-button>
          <el-button link type="primary" @click="router.push({ name: 'cart' })">
            购物车
          </el-button>
          <el-button link type="primary" @click="router.push({ name: 'orderList' })">
            我的订单
          </el-button>
          <el-button
            v-if="!authStore.isAdmin"
            link
            type="primary"
            @click="router.push({ name: 'merchantApply' })"
          >
            商家入驻
          </el-button>
          <el-button
            v-if="!authStore.isAdmin"
            link
            type="primary"
            @click="router.push({ name: 'myProducts' })"
          >
            我的商品
          </el-button>
          <el-button
            v-if="!authStore.isAdmin"
            link
            type="primary"
            @click="router.push({ name: 'merchantOrders' })"
          >
            订单管理
          </el-button>
          <el-button
            v-if="authStore.isAdmin"
            link
            type="primary"
            @click="router.push({ name: 'adminUsers' })"
          >
            用户管理
          </el-button>
          <el-button
            v-if="authStore.isAdmin"
            link
            type="primary"
            @click="router.push({ name: 'adminMerchants' })"
          >
            商家审核
          </el-button>
          <el-button
            v-if="authStore.isAdmin"
            link
            type="primary"
            @click="router.push({ name: 'adminProducts' })"
          >
            商品审核
          </el-button>
          <el-button
            v-if="authStore.isAdmin"
            link
            type="primary"
            @click="router.push({ name: 'adminCategories' })"
          >
            分类管理
          </el-button>
          <el-button
            v-if="authStore.isAdmin"
            link
            type="primary"
            @click="router.push({ name: 'adminOrders' })"
          >
            平台订单
          </el-button>
          <el-button link type="danger" @click="handleLogout">退出登录</el-button>
        </template>
        <template v-else>
          <span class="home-guest">游客浏览</span>
          <el-button link type="primary" @click="router.push({ name: 'cart' })">
            购物车
          </el-button>
          <el-button link type="primary" @click="router.push({ name: 'login' })">
            登录
          </el-button>
          <el-button link @click="router.push({ name: 'register' })">注册</el-button>
        </template>
      </div>
    </header>

    <section class="home-hero">
      <div class="hero-copy">
        <span class="hero-badge">校园闲置流转</span>
        <h1 class="hero-title">
          发现身边的
          <em>闲置好物</em>
        </h1>
        <p class="hero-subtitle">教材、数码、生活用品，让闲置在校园里继续发光</p>

        <div class="home-search">
          <el-input
            v-model="keywordInput"
            placeholder="搜索商品名称，例如：教材、耳机、台灯"
            clearable
            size="large"
            @keyup.enter="handleSearch"
            @clear="handleSearch"
          >
            <template #append>
              <el-button type="primary" :loading="loading" @click="handleSearch">
                搜索
              </el-button>
            </template>
          </el-input>
        </div>

        <div class="hero-metrics">
          <span><strong>{{ total }}</strong> 件在售好物</span>
          <span><strong>{{ categories.length }}</strong> 个分类</span>
          <span>同校交易 · 当面自提</span>
        </div>
      </div>

      <div class="hero-art" aria-hidden="true">
        <div class="art-circle art-circle--blue">
          <el-icon><Goods /></el-icon>
        </div>
        <div class="art-circle art-circle--cyan">
          <el-icon><Shop /></el-icon>
        </div>
        <div class="art-card">闲置不闲 · 好物流转</div>
      </div>
    </section>

    <section class="home-categories">
      <div class="section-head">
        <div>
          <h2>逛逛分类</h2>
          <span class="section-sub">快速找到你需要的闲置</span>
        </div>
      </div>

      <div class="category-chips" v-loading="categoriesLoading">
        <button
          type="button"
          class="category-chip"
          :class="{ active: activeCategoryId === null }"
          @click="handleCategoryChange(null)"
        >
          全部
        </button>
        <button
          v-for="category in categories"
          :key="category.id"
          type="button"
          class="category-chip"
          :class="{ active: activeCategoryId === category.id }"
          @click="handleCategoryChange(category.id)"
        >
          {{ category.name }}
        </button>
        <span v-if="categoriesError" class="category-error">分类加载失败</span>
        <span v-else-if="!categoriesLoading && categories.length === 0" class="category-empty">
          暂无可用分类
        </span>
      </div>
    </section>

    <section class="home-products">
      <div class="section-head">
        <div>
          <h2>在售好物</h2>
          <span class="section-sub">共 {{ total }} 件 · 支持搜索与分类筛选</span>
        </div>
        <el-select
          v-model="activeSort"
          class="sort-select"
          size="default"
          placeholder="默认排序"
          @change="handleSortChange"
        >
          <el-option
            v-for="option in sortOptions"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </div>

      <div class="product-area" v-loading="loading">
        <el-result
          v-if="loadError"
          icon="error"
          title="商品加载失败"
          sub-title="请检查网络后重试"
        >
          <template #extra>
            <el-button type="primary" @click="fetchProducts">重新加载</el-button>
          </template>
        </el-result>

        <el-empty
          v-else-if="products.length === 0 && !loading"
          :description="emptyDescription"
        >
          <el-button type="primary" plain @click="handleCategoryChange(null)">
            查看全部商品
          </el-button>
        </el-empty>

        <div v-else class="product-grid">
          <ProductCard
            v-for="item in products"
            :key="item.product?.id"
            :product="item.product || {}"
            :image-url="item.imageUrls?.[0] || ''"
            @view="goDetail(item.product?.id)"
            @shop="goShop(item.product?.merchantId)"
          />
        </div>
      </div>

      <div v-if="total > 0" class="home-pagination">
        <el-pagination
          layout="prev, pager, next, total"
          :total="total"
          :page-size="PAGE_SIZE"
          :current-page="page"
          background
          @current-change="handlePageChange"
        />
      </div>
    </section>
  </div>
</template>

<style scoped>
.home {
  min-height: 100%;
}

.home-topbar {
  justify-content: space-between;
}

.home-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  background: linear-gradient(135deg, #4f92f7 0%, #14b8a6 100%);
  color: #fff;
  font-size: 18px;
  font-weight: 700;
  box-shadow: 0 6px 14px rgba(59, 130, 246, 0.28);
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.brand-text strong {
  font-size: 17px;
  color: #1f2d3d;
  letter-spacing: 0.3px;
}

.brand-text small {
  font-size: 12px;
  color: #8a97a6;
}

.home-user {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: #52606d;
}

.home-username {
  font-weight: 600;
  color: #1f2d3d;
}

.home-guest {
  font-size: 13px;
  color: #8a97a6;
}

/* ----- 欢迎区 ----- */
.home-hero {
  position: relative;
  display: grid;
  grid-template-columns: 1.2fr 0.8fr;
  gap: 26px;
  padding: 38px 40px;
  margin-bottom: 20px;
  border-radius: 26px;
  overflow: hidden;
  background:
    radial-gradient(circle at 88% 18%, rgba(255, 255, 255, 0.22), transparent 42%),
    linear-gradient(135deg, #3b82f6 0%, #4aa9e8 48%, #14b8a6 100%);
  box-shadow: 0 18px 40px rgba(37, 99, 235, 0.20);
  color: #fff;
}

.home-hero::after {
  content: '';
  position: absolute;
  right: -80px;
  bottom: -120px;
  width: 320px;
  height: 320px;
  border-radius: 50%;
  border: 42px solid rgba(255, 255, 255, 0.10);
}

.hero-copy {
  position: relative;
  z-index: 1;
}

.hero-badge {
  display: inline-block;
  padding: 4px 12px;
  margin-bottom: 14px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.18);
  border: 1px solid rgba(255, 255, 255, 0.3);
  font-size: 12px;
  letter-spacing: 1px;
}

.hero-title {
  margin: 0 0 12px;
  font-size: 36px;
  line-height: 1.25;
  color: #fff;
  letter-spacing: 1px;
}

.hero-title em {
  display: block;
  font-style: normal;
  font-size: 40px;
  font-weight: 800;
  color: #fff6d8;
  text-shadow: 0 4px 14px rgba(0, 0, 0, 0.12);
}

.hero-subtitle {
  margin: 0 0 22px;
  font-size: 15px;
  color: rgba(255, 255, 255, 0.9);
}

.home-search {
  max-width: 560px;
}

.home-search :deep(.el-input__wrapper) {
  background: #fff !important;
  border-radius: 12px 0 0 12px !important;
  box-shadow: none !important;
}

.home-search :deep(.el-input-group__append) {
  background: #fff;
  border-radius: 0 12px 12px 0;
  box-shadow: none;
  padding: 0 6px;
}

.hero-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 22px;
  margin-top: 20px;
  font-size: 13px;
  color: rgba(255, 255, 255, 0.88);
}

.hero-metrics strong {
  font-size: 20px;
  color: #fff;
  margin-right: 4px;
}

.hero-art {
  position: relative;
  min-height: 190px;
}

.art-circle {
  position: absolute;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  color: #fff;
  backdrop-filter: blur(4px);
}

.art-circle--blue {
  top: 4%;
  right: 12%;
  width: 128px;
  height: 128px;
  background: rgba(255, 255, 255, 0.18);
  border: 1px solid rgba(255, 255, 255, 0.34);
  font-size: 58px;
}

.art-circle--cyan {
  bottom: 0;
  right: 46%;
  width: 86px;
  height: 86px;
  background: rgba(255, 255, 255, 0.14);
  border: 1px solid rgba(255, 255, 255, 0.26);
  font-size: 38px;
}

.art-card {
  position: absolute;
  right: 0;
  bottom: 12%;
  padding: 10px 16px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.94);
  color: #2563eb;
  font-size: 13px;
  font-weight: 600;
  letter-spacing: 0.5px;
  box-shadow: 0 10px 24px rgba(15, 60, 140, 0.18);
}

/* ----- 分类 ----- */
.home-categories,
.home-products {
  padding: 22px 24px;
  margin-bottom: 20px;
  background: #fff;
  border: 1px solid #e6eef8;
  border-radius: 20px;
  box-shadow: var(--shadow-card);
}

.section-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.section-head h2 {
  margin: 0 0 4px;
  font-size: 19px;
}

.section-sub {
  font-size: 13px;
  color: #8a97a6;
}

.category-chips {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  min-height: 32px;
}

.category-chip {
  padding: 7px 16px;
  border: 1px solid #dbe6f3;
  border-radius: 999px;
  background: #f8fbff;
  color: #52606d;
  font-size: 13px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.category-chip:hover {
  border-color: #9cc0fb;
  color: #2563eb;
  background: #eef5ff;
}

.category-chip.active {
  border-color: transparent;
  background: linear-gradient(135deg, #4f92f7 0%, #3b82f6 100%);
  color: #fff;
  box-shadow: 0 6px 14px rgba(59, 130, 246, 0.24);
}

.category-error {
  color: #ef4444;
  font-size: 13px;
}

.category-empty {
  color: #8a97a6;
  font-size: 13px;
}

.sort-select {
  width: 150px;
}

.product-area {
  min-height: 240px;
}

.home-pagination {
  display: flex;
  justify-content: center;
  margin-top: 26px;
}

@media (max-width: 900px) {
  .home-hero {
    grid-template-columns: 1fr;
    padding: 26px 22px;
  }

  .hero-title {
    font-size: 28px;
  }

  .hero-title em {
    display: inline;
    font-size: 30px;
  }

  .hero-art {
    display: none;
  }
}

@media (max-width: 640px) {
  .home-categories,
  .home-products {
    padding: 16px 14px;
    border-radius: 16px;
  }

  .section-head {
    align-items: center;
  }

  .sort-select {
    width: 120px;
  }

  .hero-metrics {
    gap: 12px;
    font-size: 12px;
  }

  .hero-metrics strong {
    font-size: 17px;
  }
}
</style>
