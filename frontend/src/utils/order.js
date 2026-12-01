// 订单状态展示文案，状态值来自后端 Order / MerchantOrder 字段
export const ORDER_STATUS_TEXT = {
  PENDING: '待支付',
  PAID: '已支付',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
  REFUNDING: '退款中',
  REFUNDED: '已退款',
}

export const ORDER_STATUS_TAG_TYPE = {
  PENDING: 'warning',
  PAID: 'primary',
  COMPLETED: 'success',
  CANCELLED: 'info',
  REFUNDING: 'warning',
  REFUNDED: 'info',
}

export function orderStatusText(status) {
  return ORDER_STATUS_TEXT[status] || status || '-'
}

export function orderStatusTagType(status) {
  return ORDER_STATUS_TAG_TYPE[status] || 'info'
}

/**
 * 后端 LocalDateTime 序列化形如 2026-11-20T10:30:00，仅做展示格式化，不改变数据含义。
 */
export function formatDateTime(value) {
  if (!value) {
    return '-'
  }

  return String(value).replace('T', ' ').slice(0, 19)
}

export function formatAmount(value) {
  const amount = Number(value)

  if (!Number.isFinite(amount)) {
    return '0.00'
  }

  return amount.toFixed(2)
}
