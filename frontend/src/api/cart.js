import request from './request'

/**
 * POST /cart/items 返回 { success, message, data: CartItem }，
 * 返回完整响应体以便使用后端 message。
 */
export function addToCart(data) {
  return request.post('/cart/items', data)
}

/**
 * GET /cart 返回 { success, message, data }，
 * data 包含 items / itemCount / totalQuantity / selectedQuantity / selectedAmount / unavailableCount。
 */
export async function fetchCart() {
  const body = await request.get('/cart')

  return body?.data ?? body
}

/**
 * PUT /cart/items/{id} 请求体 { quantity }，返回 { success, message }。
 */
export function updateCartQuantity(id, quantity) {
  return request.put(`/cart/items/${id}`, { quantity })
}

/**
 * PUT /cart/items/{id}/select 请求体 { selected: 0|1 }，返回 { success, message }。
 */
export function updateCartSelected(id, selected) {
  return request.put(`/cart/items/${id}/select`, {
    selected: Number(selected) === 1 ? 1 : 0,
  })
}

/**
 * PUT /cart/items/select 请求体 { itemIds?, selected: 0|1 }。
 * itemIds 为空或不传时作用于当前用户全部购物车记录（全选 / 取消全选），
 * 后端在事务内先校验归属再一次性更新，避免部分成功。
 */
export function updateCartSelectedBatch(itemIds, selected) {
  const payload = {
    selected: Number(selected) === 1 ? 1 : 0,
  }

  if (Array.isArray(itemIds) && itemIds.length > 0) {
    payload.itemIds = itemIds
  }

  return request.put('/cart/items/select', payload)
}

/**
 * DELETE /cart/items/{id} 返回 { success, message }。
 */
export function removeCartItem(id) {
  return request.delete(`/cart/items/${id}`)
}
