import request from './request'

/**
 * POST /orders
 * 请求体 { cartItemIds } 可选；不传时后端结算当前用户全部 selected = 1 的购物车记录。
 * 返回完整响应体 { success, message, data: { orderId, orderNo, totalAmount, status, merchantOrders } }。
 */
export function createOrder(cartItemIds) {
  const payload = Array.isArray(cartItemIds) && cartItemIds.length > 0
    ? { cartItemIds }
    : {}

  return request.post('/orders', payload)
}

/**
 * POST /orders/buy-now
 * 请求体 { productId, quantity }，不经过购物车直接创建待支付订单。
 * 价格、库存与订单金额均由后端重新读取计算，创建成功后不会自动支付。
 * 返回结构与 POST /orders 一致。
 */
export function buyNow(productId, quantity) {
  return request.post('/orders/buy-now', {
    productId: Number(productId),
    quantity: Number(quantity),
  })
}

/**
 * GET /orders?status&page&size&removed
 * removed 缺省为 false，只返回普通订单列表；
 * removed = true 时返回买家已移除的订单。
 * 返回 { success, message, data: { list, total, page, size, totalPages } }。
 */
export async function fetchOrders({ status, page, size, removed } = {}) {
  const params = {}

  if (status) {
    params.status = status
  }

  if (page) {
    params.page = page
  }

  if (size) {
    params.size = size
  }

  if (removed) {
    params.removed = true
  }

  const body = await request.get('/orders', { params })

  return body?.data ?? body
}

/**
 * GET /orders/{id}，id 为主订单 id。
 * 返回 { success, message, data: OrderDetailResponse }。
 */
export async function fetchOrderDetail(id) {
  const body = await request.get(`/orders/${id}`)

  return body?.data ?? body
}

/**
 * PUT /orders/{id}/cancel，无请求体，id 为主订单 id。
 * 仅本人待支付订单可取消，后端负责恢复库存并同步商家子订单状态。
 * 返回 { success, message }。
 */
export function cancelOrder(id) {
  return request.put(`/orders/${id}/cancel`)
}

/**
 * PUT /orders/{id}/remove，无请求体，id 为主订单 id。
 * 仅买家本人、已取消且从未支付、无任何资金流水的订单可移除；
 * 后端做软删除标记，不物理删除订单与明细。
 * 返回 { success, message }。
 */
export function removeOrder(id) {
  return request.put(`/orders/${id}/remove`)
}

/**
 * PUT /orders/{id}/pay，请求体 { pointsUsed }，id 为主订单 id。
 * 前端只提交积分数量，抵扣金额、现金应付金额与钱包扣款均由后端计算校验。
 * 返回 { success, message, data: { orderId, orderNo, payAmount, pointsUsed, pointsDiscountAmount, cashPayAmount, status, paidAt } }。
 */
export function payOrder(id, pointsUsed) {
  return request.put(`/orders/${id}/pay`, {
    pointsUsed: Number(pointsUsed) || 0,
  })
}

/**
 * GET /merchant/orders?status&page&size
 * 商家子订单分页列表，返回 { success, message, data: { list, total, page, size, totalPages } }。
 * 商家身份由后端根据 JWT 当前用户确定，前端不传 merchantId。
 */
export async function fetchMerchantOrders({ status, page, size } = {}) {
  const params = {}

  if (status) {
    params.status = status
  }

  if (page) {
    params.page = page
  }

  if (size) {
    params.size = size
  }

  const body = await request.get('/merchant/orders', { params })

  return body?.data ?? body
}

/**
 * GET /merchant/orders/{id}，id 为商家子订单 id。
 * 后端校验该子订单归属当前商家，返回 MerchantOrderDetailResponse。
 */
export async function fetchMerchantOrderDetail(id) {
  const body = await request.get(`/merchant/orders/${id}`)

  return body?.data ?? body
}

/**
 * PUT /merchant-orders/{id}/confirm-receipt，id 为商家子订单 id。
 * 返回 { success, message, data: ReceiptConfirmResponse }。
 */
export function confirmReceipt(merchantOrderId) {
  return request.put(`/merchant-orders/${merchantOrderId}/confirm-receipt`)
}
