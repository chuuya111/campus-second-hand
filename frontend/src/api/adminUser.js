import request from './request'

/**
 * GET /admin/users/pending
 * 后端直接返回 User 数组，不是 { success, message, data } 结构。
 */
export async function fetchPendingUsers() {
  const body = await request.get('/admin/users/pending')

  return Array.isArray(body) ? body : []
}

/**
 * PUT /admin/users/{id}/status?status=ACTIVE|REJECTED
 * 无请求体；成功返回 { message }，业务及权限失败返回 400 { message }。
 */
export function auditUser(id, status) {
  return request.put(`/admin/users/${id}/status`, null, {
    params: { status },
  })
}

/**
 * GET /admin/users 返回 { success, message, data: UserProfile[] }。
 */
export async function fetchAllUsers() {
  const body = await request.get('/admin/users')

  return Array.isArray(body?.data) ? body.data : []
}

/**
 * PUT /admin/users/{id} 返回 { success, message, data: UserProfile }。
 */
export function updateUser(id, data) {
  return request.put(`/admin/users/${id}`, data)
}

/**
 * DELETE /admin/users/{id}
 */
export function deleteUser(id) {
  return request.delete(`/admin/users/${id}`)
}

/**
 * POST /admin/wallet/recharge
 * 管理员给指定用户充值。requestNo 用于幂等控制，重复提交不会重复入账。
 */
export function rechargeUser(userId, data) {
  return request.post('/admin/wallet/recharge', {
    targetUserId: userId,
    amount: data.amount,
    requestNo: data.requestNo,
  })
}
