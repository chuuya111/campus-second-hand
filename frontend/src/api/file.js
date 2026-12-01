import request from './request'

/**
 * POST /files/upload（multipart/form-data）
 * 成功返回 { success, message, data: { url } }，
 * url 为后端 /uploads/xxx 地址，可直接用于商家资料图片。
 */
export async function uploadImage(file) {
  const formData = new FormData()
  formData.append('file', file)

  const body = await request.post('/files/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 20000,
  })

  return body?.data?.url || ''
}
