import request from './request'

/**
 * POST /reviews/buyer
 * 买家评价商家（同时作为商品评价）。
 * 请求体 { orderItemId, rating, content }，评价人由后端从 JWT 解析。
 */
export function createBuyerReview(data) {
  return request.post('/reviews/buyer', data)
}

/**
 * POST /reviews/merchant
 * 商家评价买家。
 */
export function createMerchantReview(data) {
  return request.post('/reviews/merchant', data)
}

/**
 * GET /reviews/product/{productId}?page&size
 * 返回 { success, message, data: { list,total,page,size,totalPages,summary,
 * merchantId,shopName,satisfactionRate } }。
 */
export async function fetchProductReviews(productId, { page = 1, size = 5 } = {}) {
  const body = await request.get(`/reviews/product/${productId}`, {
    params: { page, size },
  })

  return body?.data ?? body
}

/**
 * GET /reviews/merchant/{merchantId}?page&size
 * 商家评价分页 + 满意度摘要。
 */
export async function fetchMerchantReviews(merchantId, { page = 1, size = 10 } = {}) {
  const body = await request.get(`/reviews/merchant/${merchantId}`, {
    params: { page, size },
  })

  return body?.data ?? body
}

/**
 * GET /reviews/merchant/{merchantId}/summary
 * 商家满意度摘要，返回 { reviewCount, validReviewCount, positiveCount,
 * averageRating, positiveRate }（positiveRate 即满意度）。
 */
export async function fetchMerchantSummary(merchantId) {
  const body = await request.get(`/reviews/merchant/${merchantId}/summary`)

  return body?.data ?? body
}

/**
 * GET /reviews/me/received?reviewType&page&size
 * 我收到的评价分页。
 * reviewType=MERCHANT_TO_BUYER 时摘要中的 positiveRate 即买家好评率。
 */
export async function fetchReceivedReviews({ reviewType, page = 1, size = 5 } = {}) {
  const params = { page, size }

  if (reviewType) {
    params.reviewType = reviewType
  }

  const body = await request.get('/reviews/me/received', { params })

  return body?.data ?? body
}

/**
 * GET /reviews/order/{orderId}?page&size
 * 某订单下的评价，用于买家订单页判断“是否已评价”。
 */
export async function fetchOrderReviews(orderId, { page = 1, size = 50 } = {}) {
  const body = await request.get(`/reviews/order/${orderId}`, {
    params: { page, size },
  })

  return body?.data ?? body
}

/**
 * GET /reviews/merchant/reviewable?page&size
 * 商家待评价买家任务分页。
 */
export async function fetchMerchantReviewTasks({ page = 1, size = 10 } = {}) {
  const body = await request.get('/reviews/merchant/reviewable', {
    params: { page, size },
  })

  return body?.data ?? body
}

/**
 * GET /admin/reviews?reviewType&merchantId&userId&valid&page&size
 * 管理员评价查询。
 */
export async function fetchAdminReviews(params = {}) {
  const body = await request.get('/admin/reviews', { params })

  return body?.data ?? body
}
