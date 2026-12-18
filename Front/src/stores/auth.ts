import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { setLoginInProgress } from '@/api/client'
import { getCurrentUser, login, loginByCode, logout, type CurrentUserResponse, type LoginRequest, type LoginByCodeRequest } from '@/api/modules/auth'
import { clearAuthStorage, getAuthRole, getAuthToken, setAuthRole, setAuthToken } from '@/utils/guard'
import { usePracticeStore } from '@/stores/practice'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(getAuthToken())
  const role = ref(getAuthRole() || '')
  const loading = ref(false)
  const profileLoading = ref(false)
  const userProfile = ref<CurrentUserResponse | null>(null)
  const isAuthed = computed(() => !!token.value)
  const isAdmin = computed(() => role.value === 'ADMIN')
  const displayName = computed(() => userProfile.value?.username || '')
  const displayEmail = computed(() => userProfile.value?.email || '')
  const continuousCheckinDays = computed(() => userProfile.value?.continuousCheckinDays ?? 0)
  const doneQuestionCount = computed(() => userProfile.value?.doneQuestionCount ?? 0)
  const status = computed(() => userProfile.value?.status ?? 0)
  const avatarText = computed(() => (displayName.value || displayEmail.value || 'U').slice(0, 1).toUpperCase())

  async function fetchCurrentUserProfile() {
    if (!token.value) return
    profileLoading.value = true
    try {
      const requestToken = token.value
      const profile = await getCurrentUser()
      if (token.value !== requestToken) return
      userProfile.value = profile
      role.value = profile.role
      setAuthRole(profile.role)
    } catch {
      // Keep the authenticated session when a profile request fails.
    } finally {
      profileLoading.value = false
    }
  }

  function resetPractice() {
    try { usePracticeStore().resetUserState() } catch { /* Store may not yet be available. */ }
  }

  async function doLogin(body: LoginRequest) {
    loading.value = true
    setLoginInProgress(true)
    try {
      const result = await login(body)
      userProfile.value = null
      token.value = result.token
      role.value = result.role
      setAuthToken(result.token)
      setAuthRole(result.role)
      resetPractice()
      await fetchCurrentUserProfile()
    } finally {
      loading.value = false
      setLoginInProgress(false)
    }
  }

  async function doLoginByCode(body: LoginByCodeRequest) {
    loading.value = true
    setLoginInProgress(true)
    try {
      const result = await loginByCode(body)
      userProfile.value = null
      token.value = result.token
      role.value = result.role
      setAuthToken(result.token)
      setAuthRole(result.role)
      resetPractice()
      await fetchCurrentUserProfile()
    } finally {
      loading.value = false
      setLoginInProgress(false)
    }
  }

  function reset() {
    token.value = ''
    role.value = ''
    userProfile.value = null
    clearAuthStorage()
    resetPractice()
  }

  async function doLogout() {
    try { await logout() } finally { reset() }
  }

  return { token, role, loading, profileLoading, userProfile, isAuthed, isAdmin, displayName, displayEmail,
    continuousCheckinDays, doneQuestionCount, status, avatarText, fetchCurrentUserProfile, doLogin, doLoginByCode, doLogout, reset }
})
