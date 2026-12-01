<script setup>
import { computed } from 'vue'
import { Picture } from '@element-plus/icons-vue'
import { resolveFileUrl } from '../utils/fileUrl'
import {
  formatProductPrice,
  hasOriginalPriceDiscount,
} from '../utils/product'

const props = defineProps({
  product: {
    type: Object,
    required: true,
  },
  imageUrl: {
    type: String,
    default: '',
  },
  // 店铺主页内的商品卡片不重复展示“进店”入口
  showShop: {
    type: Boolean,
    default: true,
  },
})

const emit = defineEmits(['view', 'shop'])

function goShop() {
  if (props.product?.merchantId === null || props.product?.merchantId === undefined) {
    return
  }

  emit('shop', props.product.merchantId)
}

// 统一处理 /uploads/... 相对地址，避免向 5173 开发服务器请求图片
const resolvedImage = computed(() => resolveFileUrl(props.imageUrl))

const priceText = computed(() => formatProductPrice(props.product?.price))

const originalPriceText = computed(
  () => formatProductPrice(props.product?.originalPrice)
)

const showDiscount = computed(() => hasOriginalPriceDiscount(props.product))

const conditionText = computed(() => props.product?.conditionLevel || '未标注')
</script>

<template>
  <el-card class="product-card" shadow="hover" @click="emit('view')">
    <div class="product-cover">
      <el-image
        v-if="resolvedImage"
        :src="resolvedImage"
        fit="cover"
        class="product-image"
        lazy
      >
        <template #error>
          <div class="product-image-placeholder">
            <el-icon><Picture /></el-icon>
            <span>图片加载失败</span>
          </div>
        </template>
      </el-image>
      <div v-else class="product-image-placeholder">
        <el-icon><Picture /></el-icon>
        <span>暂无图片</span>
      </div>

      <span v-if="product.negotiable === 1" class="cover-badge">可议价</span>
    </div>

    <div class="product-body">
      <h3 class="product-name">{{ product.name }}</h3>

      <div class="product-price">
        <span class="price-symbol">¥</span>
        <span class="price-value">{{ priceText }}</span>
        <span v-if="showDiscount" class="price-original">¥{{ originalPriceText }}</span>
      </div>

      <div class="product-meta">
        <el-tag size="small" type="info" effect="plain">{{ conditionText }}</el-tag>
        <el-tag v-if="product.negotiable === 1" size="small" type="warning" effect="plain">
          可议价
        </el-tag>
      </div>

      <div class="product-stats">
        <span>库存 {{ product.stock ?? '-' }}</span>
        <span>销量 {{ product.sales ?? '-' }}</span>
        <el-button
          v-if="showShop"
          class="shop-entry"
          link
          type="primary"
          size="small"
          @click.stop="goShop"
        >
          进店
        </el-button>
      </div>
    </div>
  </el-card>
</template>

<style scoped>
.product-card {
  cursor: pointer;
  border-radius: 16px !important;
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}

.product-card:hover {
  transform: translateY(-4px);
  box-shadow: var(--shadow-hover) !important;
}

.product-card :deep(.el-card__body) {
  padding: 10px !important;
}

.product-cover {
  position: relative;
  width: 100%;
  aspect-ratio: 1 / 1;
  overflow: hidden;
  border-radius: 12px;
  background: linear-gradient(135deg, #eef5ff 0%, #ecfdf8 100%);
}

.product-image {
  width: 100%;
  height: 100%;
  display: block;
  transition: transform 0.3s ease;
}

.product-card:hover .product-image {
  transform: scale(1.04);
}

.product-image-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
  height: 100%;
  background:
    radial-gradient(circle at 30% 20%, rgba(59, 130, 246, 0.16), transparent 55%),
    radial-gradient(circle at 75% 80%, rgba(20, 184, 166, 0.18), transparent 55%),
    #f5faff;
  color: #7d9dc4;
  font-size: 12px;
}

.product-image-placeholder .el-icon {
  font-size: 34px;
  color: #9cc0fb;
}

.cover-badge {
  position: absolute;
  top: 10px;
  left: 10px;
  padding: 2px 10px;
  border-radius: 999px;
  background: rgba(249, 115, 22, 0.92);
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  box-shadow: 0 4px 10px rgba(249, 115, 22, 0.24);
}

.product-body {
  padding: 12px 4px 4px;
}

.product-name {
  margin: 0 0 8px;
  font-size: 15px;
  font-weight: 600;
  line-height: 1.45;
  min-height: 43px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.product-price {
  display: flex;
  align-items: baseline;
  gap: 2px;
  margin-bottom: 8px;
}

.price-symbol {
  font-size: 13px;
  font-weight: 600;
}

.price-value {
  font-size: 21px;
  font-weight: 800;
  letter-spacing: 0.2px;
}

.price-original {
  margin-left: 6px;
  color: #a8b3bf;
  font-size: 12px;
  text-decoration: line-through;
}

.product-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 10px;
  min-height: 24px;
}

.product-stats {
  display: flex;
  align-items: center;
  gap: 14px;
  padding-top: 8px;
  border-top: 1px dashed #e8f1fb;
  color: #8a97a6;
  font-size: 12px;
}

.shop-entry {
  margin-left: auto;
  padding: 0;
  font-size: 12px;
}
</style>
