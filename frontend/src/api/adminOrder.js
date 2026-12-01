import request from './request'

/**
 * GET /admin/orders?keyword=&status=&page=&size=（仅管理员）
 * 返回 { success, message, data: { list, total, page, size, totalPages } }。
 */
export async function getAdminOrders(params) {
  const body = await request.get('/admin/orders', { params })

  return body?.data ?? body
}

/**
 * GET /admin/orders/{orderId}
 * 返回 { success, message, data: 订单详情（含子订单与明细） }。
 */
export async function getAdminOrderDetail(orderId) {
  const body = await request.get(`/admin/orders/${orderId}`)

  return body?.data ?? body
}
