import { defineStore } from 'pinia'
import {
  addToCart,
  fetchCart,
  removeCartItem,
  updateCartQuantity,
  updateCartSelected,
  updateCartSelectedBatch,
} from '../api/cart'
import { useAuthStore } from './auth'

const EMPTY_SUMMARY = () => ({
  itemCount: 0,
  totalQuantity: 0,
  selectedQuantity: 0,
  selectedAmount: 0,
  unavailableCount: 0,
})

// 请求序号用于避免旧响应覆盖新数据
let cartRequestSeq = 0

export const useCartStore = defineStore('cart', {
  state: () => ({
    items: [],
    summary: EMPTY_SUMMARY(),
    loading: false,
    loadedUserId: null,
  }),

  getters: {
    /**
     * 只有当前登录用户与加载时的用户一致才展示数据，
     * 退出登录或切换账号后自动失效，避免购物车串数据。
     */
    currentItems(state) {
      const authStore = useAuthStore()

      if (state.loadedUserId === null) {
        return []
      }

      if (state.loadedUserId !== authStore.userInfo?.userId) {
        return []
      }

      return state.items
    },

    unavailableCount() {
      return this.currentItems.filter((item) => !item.available).length
    },

    /**
     * 与 currentItems 保持同一用户隔离规则，
     * 避免退出登录或切换账号后仍展示上一个用户的结算统计。
     */
    currentSummary(state) {
      const authStore = useAuthStore()

      if (state.loadedUserId === null) {
        return EMPTY_SUMMARY()
      }

      if (state.loadedUserId !== authStore.userInfo?.userId) {
        return EMPTY_SUMMARY()
      }

      return state.summary
    },
  },

  actions: {
    async fetchCart() {
      const authStore = useAuthStore()

      if (!authStore.isLoggedIn) {
        this.clear()
        return null
      }

      const seq = ++cartRequestSeq
      this.loading = true

      try {
        const data = await fetchCart()

        if (seq !== cartRequestSeq) {
          return null
        }

        this.items = Array.isArray(data?.items) ? data.items : []
        this.summary = {
          itemCount: Number(data?.itemCount) || 0,
          totalQuantity: Number(data?.totalQuantity) || 0,
          selectedQuantity: Number(data?.selectedQuantity) || 0,
          selectedAmount: Number(data?.selectedAmount) || 0,
          unavailableCount: Number(data?.unavailableCount) || 0,
        }
        this.loadedUserId = authStore.userInfo?.userId ?? null

        return data
      } finally {
        if (seq === cartRequestSeq) {
          this.loading = false
        }
      }
    },

    async addItem(productId, quantity) {
      const body = await addToCart({ productId, quantity })

      return body
    },

    async updateQuantity(id, quantity) {
      const body = await updateCartQuantity(id, quantity)

      return body
    },

    async setSelected(id, selected) {
      const body = await updateCartSelected(id, selected)

      return body
    },

    async setSelectedBatch(itemIds, selected) {
      const body = await updateCartSelectedBatch(itemIds, selected)

      return body
    },

    async removeItem(id) {
      const body = await removeCartItem(id)

      return body
    },

    clear() {
      this.items = []
      this.summary = EMPTY_SUMMARY()
      this.loading = false
      this.loadedUserId = null
    },
  },
})
