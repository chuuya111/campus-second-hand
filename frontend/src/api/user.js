import request from './request'

/**
 * PUT /users/me 返回 { success, message, data }，
 * Axios 层保留原始响应，这里在 API 层显式提取 data。
 */
export async function updateMyProfile(data) {
  const body = await request.put('/users/me', data)

  return body?.data ?? body
}

/**
 * PUT /users/me/password 返回 { success, message }，无 data 字段，
 * 因此返回完整响应体，由调用方读取 message。
 */
export function changeMyPassword(data) {
  return request.put('/users/me/password', data)
}
