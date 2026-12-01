import request from './request'

/**
 * GET /wallet 返回 { success, message, data: { walletId, balance, updatedAt } }。
 * 当前用户身份由后端从 Authorization 解析，前端不传 userId。
 */
export async function getWallet() {
  const body = await request.get('/wallet')

  return body?.data ?? body
}

/**
 * GET /wallet/records?page=&size=
 * 返回 { success, message, data: { list, total, page, size, totalPages } }。
 */
export async function getWalletRecords(params) {
  const body = await request.get('/wallet/records', { params })

  return body?.data ?? body
}
