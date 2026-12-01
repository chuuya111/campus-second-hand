import request from './request'

export function login(data) {
  return request.post('/users/login', data)
}

/**
 * GET /captcha 返回 { success, message, data: { captchaId, imageBase64 } }。
 * 验证码由后端生成，注册时必须回传 captchaId 与 captchaCode。
 */
export async function getCaptcha() {
  const body = await request.get('/captcha')

  return body?.data ?? null
}

/**
 * POST /users/register 成功返回 201 { message }，失败返回 400 { message }。
 */
export function register(data) {
  return request.post('/users/register', data)
}

/**
 * GET /users/me 返回 { success, message, data }。
 * Axios 层保留完整原始响应，这里在 API 层显式提取 data。
 */
export async function getMyProfile() {
  const body = await request.get('/users/me')

  return body?.data ?? body
}
