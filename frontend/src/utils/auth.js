export const TOKEN_KEY = 'token'
export const USER_INFO_KEY = 'userInfo'
export const LOGIN_ROLES = ['USER', 'ADMIN']

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function getStoredUserInfo() {
  const value = localStorage.getItem(USER_INFO_KEY)

  if (!value) {
    return null
  }

  try {
    return JSON.parse(value)
  } catch {
    localStorage.removeItem(USER_INFO_KEY)
    return null
  }
}

export function saveAuthStorage(token, userInfo) {
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(USER_INFO_KEY, JSON.stringify(userInfo))
}

export function clearAuthStorage() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_INFO_KEY)
}
