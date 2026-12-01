import request from './request'

/**
 * POST /merchant/apply
 * 后端成功响应为 { message, data: Merchant }（无 success 字段），失败为 400 { message }。
 * 返回完整响应体以读取后端 message。
 */
export function applyMerchant(data) {
  return request.post('/merchant/apply', data)
}

/**
 * GET /merchant/me
 * 后端未申请时返回 { message: '你还没有提交商家申请' }；
 * 已申请时直接返回 Merchant 对象，不使用 { success, data } 包装。
 */
export async function fetchMyMerchant() {
  const body = await request.get('/merchant/me')

  if (body && typeof body === 'object' && !Array.isArray(body)) {
    if (body.auditStatus) {
      return body
    }

    if (body.data?.auditStatus) {
      return body.data
    }
  }

  return null
}

/**
 * GET /admin/merchants/pending
 * 后端直接返回 Merchant 数组，不是 { success, message, data } 结构。
 */
export async function fetchPendingMerchants() {
  const body = await request.get('/admin/merchants/pending')

  return Array.isArray(body) ? body : []
}

/**
 * PUT /admin/merchants/{id}/status?status=APPROVED|REJECTED
 * 后端成功返回 { message }，失败统一为 400 { message }（含权限不足）。
 */
export function auditMerchant(id, status) {
  return request.put(`/admin/merchants/${id}/status`, null, {
    params: { status },
  })
}

/**
 * GET /admin/merchants
 * 管理员分页查询商家，返回 { list, total, page, size, totalPages }。
 */
export async function fetchAdminMerchants(params = {}) {
  const body = await request.get('/admin/merchants', { params })

  return (
    body?.data || {
      list: [],
      total: 0,
      page: 1,
      size: 10,
      totalPages: 0,
    }
  )
}

/**
 * PUT /admin/merchants/{merchantId}/level
 * 只提交等级与调整原因，手续费率由后端按等级映射计算。
 */
export async function changeMerchantLevel(merchantId, data) {
  const body = await request.put(`/admin/merchants/${merchantId}/level`, data)

  return body?.data || null
}

/**
 * GET /admin/merchants/{merchantId}/level-history
 * 商家等级调整历史分页。
 */
export async function fetchMerchantLevelHistory(merchantId, params = {}) {
  const body = await request.get(`/admin/merchants/${merchantId}/level-history`, {
    params,
  })

  return (
    body?.data || {
      list: [],
      total: 0,
      page: 1,
      size: 10,
      totalPages: 0,
    }
  )
}

/**
 * GET /admin/merchants/{merchantId}/evaluation
 * 商家动态等级评估详情：近12个月统计、保护期、最近一次评估。
 */
export async function fetchMerchantEvaluation(merchantId) {
  const body = await request.get(`/admin/merchants/${merchantId}/evaluation`)

  return body?.data || null
}
