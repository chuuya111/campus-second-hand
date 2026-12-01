import { defineStore } from 'pinia'
import { getMyProfile, login as loginRequest } from '../api/auth'
import { updateMyProfile } from '../api/user'
import {
  clearAuthStorage,
  getStoredUserInfo,
  getToken,
  LOGIN_ROLES,
  saveAuthStorage,
} from '../utils/auth'

function normalizeUserInfo(data) {
  return {
    userId: data.userId ?? data.id ?? null,
    username: data.username || '',
    realName: data.realName || '',
    phone: data.phone || '',
    email: data.email || '',
    avatar: data.avatar || '',
    city: data.city || '',
    gender: data.gender || '',
    bankAccount: data.bankAccount || '',
    role: data.role || '',
  }
}

// 认证初始化只允许执行一次，避免并发路由守卫重复请求 /users/me
let initializePromise = null

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: getToken(),
    userInfo: getStoredUserInfo(),
    initialized: false,
  }),

  getters: {
    isLoggedIn: (state) => Boolean(state.token),
    userRole: (state) => state.userInfo?.role || '',
    isAdmin: (state) => state.userInfo?.role === 'ADMIN',
  },

  actions: {
    /**
     * 应用启动时的认证初始化。
     * - 无 Token：不请求后端，直接完成初始化；
     * - 有 Token：调用 GET /users/me 由服务端确认身份与角色；
     * - 401：清除登录态；其他错误保留本地缓存，不视为 Token 失效。
     */
    initializeAuth() {
      if (this.initialized) {
        return Promise.resolve()
      }

      if (initializePromise) {
        return initializePromise
      }

      initializePromise = this.restoreSession().finally(() => {
        this.initialized = true
        initializePromise = null
      })

      return initializePromise
    },

    async restoreSession() {
      const token = getToken()
      this.token = token

      if (!token) {
        this.userInfo = null
        clearAuthStorage()
        return
      }

      try {
        const profile = await getMyProfile()

        if (!LOGIN_ROLES.includes(profile?.role)) {
          this.logout()
          return
        }

        this.userInfo = normalizeUserInfo(profile)
        saveAuthStorage(this.token, this.userInfo)
      } catch (error) {
        if (error?.response?.status === 401) {
          this.logout()
        }
      }
    },

    async login(credentials) {
      const data = await loginRequest(credentials)
      this.setLoginData(data)
      return this.userInfo
    },

    setLoginData(data) {
      if (!data?.token) {
        throw new Error('登录响应缺少有效 Token')
      }

      if (!LOGIN_ROLES.includes(data.role)) {
        throw new Error('当前账号角色不支持登录')
      }

      this.token = data.token
      this.userInfo = normalizeUserInfo(data)
      this.initialized = true
      saveAuthStorage(this.token, this.userInfo)
    },

    async fetchCurrentUser() {
      const profile = await getMyProfile()

      if (!LOGIN_ROLES.includes(profile?.role)) {
        this.logout()
        throw new Error('当前账号角色不支持登录')
      }

      this.userInfo = normalizeUserInfo(profile)
      saveAuthStorage(this.token, this.userInfo)
      return this.userInfo
    },

    /**
     * 修改个人资料：以后端返回的最新资料覆盖 Pinia 与 localStorage。
     */
    async updateProfile(payload) {
      const profile = await updateMyProfile(payload)

      this.userInfo = normalizeUserInfo(profile)
      saveAuthStorage(this.token, this.userInfo)
      return this.userInfo
    },

    logout() {
      this.token = ''
      this.userInfo = null
      clearAuthStorage()
    },
  },
})
