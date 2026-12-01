import request from './request'

/**
 * GET /admin/platform/wallet（仅管理员）
 * 返回 { success, message, data: { accountId, accountName, balance,
 * totalFeeIncome, monthFeeIncome, todayFeeIncome, updatedAt } }。
 */
export async function getPlatformWallet() {
  const body = await request.get('/admin/platform/wallet')

  return body?.data ?? body
}

/**
 * GET /admin/platform/fee-records?page=&size=
 * 返回 { success, message, data: { list, total, page, size, totalPages } }。
 */
export async function getPlatformFeeRecords(params) {
  const body = await request.get('/admin/platform/fee-records', { params })

  return body?.data ?? body
}

/**
 * GET /admin/platform/flows?page=&size=
 * 返回 { success, message, data: { list, total, page, size, totalPages } }。
 */
export async function getPlatformFlows(params) {
  const body = await request.get('/admin/platform/flows', { params })

  return body?.data ?? body
}
