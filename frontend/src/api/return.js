import request from './request'

/**
 * POST /returns
 * 买家为订单明细申请退货。
 */
export function applyReturn(data) {
  return request.post('/returns', data)
}

/**
 * PUT /returns/{id}/audit
 * 商家审核退货：APPROVED / REJECTED。
 */
export function auditReturn(id, data) {
  return request.put(`/returns/${id}/audit`, data)
}

/**
 * GET /returns/my
 * 买家查看自己的退货申请。
 */
export async function fetchMyReturns(params = {}) {
  const body = await request.get('/returns/my', { params })

  return body?.data || { list: [], total: 0, page: 1, size: 10, totalPages: 0 }
}

/**
 * GET /returns/merchant
 * 商家查看本店铺的退货申请。
 */
export async function fetchMerchantReturns(params = {}) {
  const body = await request.get('/returns/merchant', { params })

  return body?.data || { list: [], total: 0, page: 1, size: 10, totalPages: 0 }
}
