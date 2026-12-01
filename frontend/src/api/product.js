import request from './request'

/**
 * GET /products 返回 { success, message, data: { page, size, total, totalPages, records } }，
 * records 每项为 { product, imageUrls }。Axios 层保留原始响应，这里提取 data。
 */
export async function getProducts(params) {
  const body = await request.get('/products', { params })

  return body?.data ?? body
}

/**
 * GET /products/{id} 返回 { success, message, data: { product, imageUrls } }。
 * 商品不存在或未上架时后端返回 404。
 */
export async function getProductDetail(id) {
  const body = await request.get(`/products/${id}`)

  return body?.data ?? body
}

/**
 * GET /products/my 返回 { success, message, data: Product[] }。
 * 仅当前登录商家自己的商品，无分页、不含 imageUrls。
 */
export async function getMyProducts() {
  const body = await request.get('/products/my')

  return Array.isArray(body?.data) ? body.data : []
}

/**
 * 商家接口成功响应带 message，返回完整响应体以便展示后端文案。
 */
export function createProduct(data) {
  return request.post('/products', data)
}

export function updateProduct(id, data) {
  return request.put(`/products/${id}`, data)
}

export function deleteProduct(id) {
  return request.delete(`/products/${id}`)
}

export function putProductOnSale(id) {
  return request.put(`/products/${id}/on-sale`)
}

export function takeProductOffSale(id) {
  return request.put(`/products/${id}/off-sale`)
}

/**
 * GET /admin/products/pending 返回 { success, message, data: Product[] }。
 * 仅 PENDING 且未删除商品，无分页，按创建时间升序，附带 imageUrls（无图时为 []）。
 */
export async function getPendingAuditProducts() {
  const body = await request.get('/admin/products/pending')

  return Array.isArray(body?.data) ? body.data : []
}

/**
 * PUT /admin/products/{id}/audit?status=APPROVED|REJECTED&remark=xxx
 * status 与 remark 均通过 Query 参数传递，remark 选填（最多500字符）。
 * 成功返回 { success, message }，这里返回完整响应体以展示后端文案。
 */
export function auditProduct(id, status, remark) {
  const params = { status }

  if (remark) {
    params.remark = remark
  }

  return request.put(`/admin/products/${id}/audit`, null, { params })
}
