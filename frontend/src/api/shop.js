import request from './request'

/**
 * GET /shops/{merchantId} 返回 { success, message, data: ShopInfoResponse }。
 * 店铺不存在或未审核通过时返回 404。
 */
export async function getShopInfo(merchantId) {
  const body = await request.get(`/shops/${merchantId}`)

  return body?.data ?? body
}

/**
 * GET /shops/{merchantId}/reviews?page=&size=
 * 返回 { success, message, data: { list, total, page, size, totalPages, ...统计 } }。
 */
export async function getShopReviews(merchantId, params) {
  const body = await request.get(`/shops/${merchantId}/reviews`, { params })

  return body?.data ?? body
}

/**
 * GET /shops/{merchantId}/products?status=&page=&size=
 * status 可选 ON_SALE（默认，含库存>0）/ SOLD（库存为0）/ OFF_SALE（已下架）。
 * 返回 { success, message, data: { page, size, total, totalPages, records } }，
 * records 每项为 { product, imageUrls }。
 */
export async function getShopProducts(merchantId, params) {
  const body = await request.get(`/shops/${merchantId}/products`, { params })

  return body?.data ?? body
}
