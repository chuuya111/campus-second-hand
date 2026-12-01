import request from './request'

/**
 * GET /categories 返回 { success, message, data: Category[] }，
 * 后端只返回启用分类，按 sortOrder 升序。
 */
export async function getCategories() {
  const body = await request.get('/categories')

  return body?.data ?? body
}

/**
 * 管理员分类列表。
 * GET /admin/categories 返回 { success, message, data: Category[] }，
 * 包含启用与停用分类，按 sortOrder、id 升序。
 */
export async function fetchAdminCategoryList() {
  const body = await request.get('/admin/categories')

  return Array.isArray(body?.data) ? body.data : []
}

/**
 * POST /admin/categories
 * 请求体为分类实体 { name, sortOrder }，status 由后端强制置为 1。
 * 成功返回 { success, message, data }。
 */
export function createCategory(data) {
  return request.post('/admin/categories', data)
}

/**
 * PUT /admin/categories/{id}
 * 请求体 { name, sortOrder }，未传的 parentId / status 保持原值。
 * 成功返回 { success, message }。
 */
export function updateCategory(id, data) {
  return request.put(`/admin/categories/${id}`, data)
}

/**
 * PUT /admin/categories/{id}/enable —— 无请求体，成功返回 { success, message }。
 */
export function enableCategory(id) {
  return request.put(`/admin/categories/${id}/enable`)
}

/**
 * PUT /admin/categories/{id}/disable —— 无请求体，成功返回 { success, message }。
 */
export function disableCategory(id) {
  return request.put(`/admin/categories/${id}/disable`)
}

/**
 * DELETE /admin/categories/{id}
 * 该分类仍有关联商品（含已软删除商品）或仍有子分类时后端拒绝删除；
 * 已停用分类在无关联时同样可以删除。成功返回 { success, message }。
 */
export function deleteCategory(id) {
  return request.delete(`/admin/categories/${id}`)
}
