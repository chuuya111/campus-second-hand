import request from './request'

/**
 * GET /points
 * 返回 { success, message, data: { userId, balance, availablePoints, negative, updatedAt } }。
 * 当前用户身份由后端从 Authorization 解析，前端不传 userId。
 */
export async function getPointsAccount() {
  const body = await request.get('/points')

  return body?.data ?? body
}

/**
 * GET /points/records?page=&size=
 * 返回 { success, message, data: { list, total, page, size, totalPages } }。
 */
export async function getPointsRecords(params) {
  const body = await request.get('/points/records', { params })

  return body?.data ?? body
}
