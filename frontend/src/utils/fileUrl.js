const BACKEND_BASE = 'http://localhost:8080'

/**
 * 将后端返回的 /uploads/xxx 相对地址转换为可访问的绝对地址。
 * 已经是 http(s) 绝对地址时原样返回。
 */
export function resolveFileUrl(url) {
  if (!url) {
    return ''
  }

  if (/^https?:\/\//i.test(url)) {
    return url
  }

  if (url.startsWith('/')) {
    return BACKEND_BASE + url
  }

  return url
}
