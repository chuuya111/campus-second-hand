// 商品状态展示文案，状态值来自后端 Product.status
export const PRODUCT_STATUS_TEXT = {
  PENDING: '待审核',
  APPROVED: '审核通过',
  REJECTED: '审核拒绝',
  ON_SALE: '出售中',
  OFF_SALE: '已下架',
}

export const PRODUCT_STATUS_TAG_TYPE = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  ON_SALE: 'success',
  OFF_SALE: 'info',
}

export function productStatusText(status) {
  return PRODUCT_STATUS_TEXT[status] || status || '-'
}

export function productStatusTagType(status) {
  return PRODUCT_STATUS_TAG_TYPE[status] || 'info'
}

// 与后端规则保持一致：最多 10 张，单条不超过 500 字符
export const MAX_PRODUCT_IMAGES = 10
export const MAX_IMAGE_URL_LENGTH = 500

// 与后端 product.size 保持一致：varchar(100)
export const MAX_PRODUCT_SIZE_LENGTH = 100

// 原价高于当前销售价时才视为有优惠，相等时不展示虚假折扣
export function hasOriginalPriceDiscount(product) {
  const price = Number(product?.price)
  const originalPrice = Number(product?.originalPrice)

  return Number.isFinite(price)
    && Number.isFinite(originalPrice)
    && originalPrice > price
}

export function formatProductPrice(value) {
  const price = Number(value)

  return Number.isFinite(price) ? price.toFixed(2) : '-'
}
