import axios from 'axios'
import { ElMessage } from 'element-plus'
import { getToken } from '../utils/auth'

const DEFAULT_ERROR_MESSAGES = {
  401: '登录状态已失效，请重新登录',
  403: '没有权限执行此操作',
  404: '请求的资源不存在',
  500: '系统繁忙，请稍后重试',
}

const request = axios.create({
  baseURL: 'http://localhost:8080',
  timeout: 10000,
  headers: {
    'Content-Type': 'application/json',
  },
})

// 同一时间只允许一次 401 清理与提示，避免并发请求重复执行
let unauthorizedPromise = null

function showError(error, message) {
  error.message = message
  error.isMessageShown = true
  ElMessage.error(message)
}

async function handleUnauthorized() {
  const [{ useAuthStore }, { default: router }] = await Promise.all([
    import('../stores/auth'),
    import('../router'),
  ])
  const authStore = useAuthStore()
  const currentRoute = router.currentRoute.value

  authStore.logout()

  if (currentRoute.name === 'login') {
    return
  }

  try {
    await router.replace({
      name: 'login',
      query: { redirect: currentRoute.fullPath },
    })
  } catch {
    // 首次导航可能被新的导航取消，此处忽略即可
  }
}

function resolveUnauthorized() {
  if (!unauthorizedPromise) {
    unauthorizedPromise = handleUnauthorized().finally(() => {
      unauthorizedPromise = null
    })
  }

  return unauthorizedPromise
}

request.interceptors.request.use(
  (config) => {
    const token = getToken()

    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }

    return config
  },
  (error) => Promise.reject(error)
)

request.interceptors.response.use(
  (response) => {
    const body = response.data
    const isWrappedResponse = body
      && typeof body === 'object'
      && !Array.isArray(body)
      && Object.prototype.hasOwnProperty.call(body, 'success')

    if (isWrappedResponse && body.success === false) {
      const error = new Error(body.message || '请求失败')
      error.response = response
      error.responseBody = body
      showError(error, error.message)
      return Promise.reject(error)
    }

    // 原样保留后端响应：{success,message,data}、对象、数组均不做解包
    return body
  },
  async (error) => {
    const status = error.response?.status
    const responseData = error.response?.data
    const serverMessage = responseData
      && typeof responseData === 'object'
      ? responseData.message
      : ''

    let message = serverMessage || DEFAULT_ERROR_MESSAGES[status]

    if (!message) {
      if (!error.response) {
        message = error.code === 'ECONNABORTED'
          ? '请求超时，请稍后重试'
          : '网络连接失败，请检查网络或后端服务'
      } else {
        message = `请求失败（${status}）`
      }
    }

    if (status === 401) {
      const isFirstUnauthorized = !unauthorizedPromise

      await resolveUnauthorized()

      if (!isFirstUnauthorized) {
        // 并发 401：认证清理与提示已由首个请求处理
        error.message = message
        error.isMessageShown = true
        return Promise.reject(error)
      }
    }

    showError(error, message)
    return Promise.reject(error)
  }
)

export default request
