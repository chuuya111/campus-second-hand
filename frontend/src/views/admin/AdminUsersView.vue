<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  auditUser,
  deleteUser,
  fetchAllUsers,
  fetchPendingUsers,
  rechargeUser,
  updateUser,
} from '../../api/adminUser'

const router = useRouter()

const activeTab = ref('pending')

const pendingUsers = ref([])
const pendingLoading = ref(false)
const pendingError = ref(false)
const pendingErrorMessage = ref('')

const allUsers = ref([])
const allLoading = ref(false)
const allError = ref(false)
const allErrorMessage = ref('')

const auditingId = ref(null)
const auditingStatus = ref('')

const keyword = ref('')

const editVisible = ref(false)
const editSaving = ref(false)
const editFormRef = ref(null)
const editingId = ref(null)
const editForm = reactive({
  realName: '',
  phone: '',
  email: '',
  city: '',
  gender: '',
  bankAccount: '',
  status: 'ACTIVE',
})

const rechargeVisible = ref(false)
const recharging = ref(false)
const rechargeFormRef = ref(null)
const rechargeTarget = ref(null)
const rechargeForm = reactive({
  amount: '',
})

const isBusy = computed(() => auditingId.value !== null)

const filteredUsers = computed(() => {
  const text = keyword.value.trim().toLowerCase()

  if (!text) {
    return allUsers.value
  }

  return allUsers.value.filter((user) =>
    [user.username, user.realName, user.phone, user.city, user.email]
      .filter(Boolean)
      .some((value) => String(value).toLowerCase().includes(text))
  )
})

function validatePhone(rule, value, callback) {
  if (!value) {
    callback()
    return
  }

  if (!/^1[3-9]\d{9}$/.test(value)) {
    callback(new Error('手机号格式不正确'))
    return
  }

  callback()
}

function validateBankAccount(rule, value, callback) {
  if (!value) {
    callback()
    return
  }

  if (!/^\d{16}$/.test(value)) {
    callback(new Error('银行账号必须为16位数字'))
    return
  }

  callback()
}

function validateRechargeAmount(rule, value, callback) {
  if (!value) {
    callback(new Error('请输入充值金额'))
    return
  }

  if (!/^\d+(\.\d{1,2})?$/.test(String(value).trim())) {
    callback(new Error('充值金额最多两位小数'))
    return
  }

  const amount = Number(value)

  if (!Number.isFinite(amount) || amount <= 0) {
    callback(new Error('充值金额必须大于0'))
    return
  }

  if (amount > 10000) {
    callback(new Error('单次充值金额不能超过10000元'))
    return
  }

  callback()
}

const rechargeRules = {
  amount: [
    { validator: validateRechargeAmount, trigger: 'blur' },
  ],
}

const editRules = {
  realName: [
    { max: 50, message: '真实姓名不能超过50位', trigger: 'blur' },
  ],
  phone: [
    { validator: validatePhone, trigger: 'blur' },
  ],
  email: [
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' },
  ],
  city: [
    { max: 50, message: '城市不能超过50位', trigger: 'blur' },
  ],
  bankAccount: [
    { validator: validateBankAccount, trigger: 'blur' },
  ],
}

function statusText(status) {
  return {
    PENDING: '待审核',
    ACTIVE: '已通过',
    REJECTED: '已拒绝',
  }[status] || status || '-'
}

function statusTagType(status) {
  return {
    PENDING: 'warning',
    ACTIVE: 'success',
    REJECTED: 'danger',
  }[status] || 'info'
}

function roleText(role) {
  return {
    USER: '普通用户',
    MERCHANT: '商家',
    ADMIN: '管理员',
  }[role] || role || '-'
}

function isAuditing(user, status) {
  return auditingId.value === user.id && auditingStatus.value === status
}

async function loadPendingUsers() {
  if (pendingLoading.value) {
    return
  }

  pendingLoading.value = true
  pendingError.value = false
  pendingErrorMessage.value = ''

  try {
    pendingUsers.value = await fetchPendingUsers()
  } catch (error) {
    pendingUsers.value = []
    pendingError.value = true
    pendingErrorMessage.value = error?.message || '待审核用户加载失败，请稍后重试'

    if (!error?.isMessageShown) {
      ElMessage.error(pendingErrorMessage.value)
    }
  } finally {
    pendingLoading.value = false
  }
}

async function loadAllUsers() {
  if (allLoading.value) {
    return
  }

  allLoading.value = true
  allError.value = false
  allErrorMessage.value = ''

  try {
    allUsers.value = await fetchAllUsers()
  } catch (error) {
    allUsers.value = []
    allError.value = true
    allErrorMessage.value = error?.message || '用户列表加载失败，请稍后重试'

    if (!error?.isMessageShown) {
      ElMessage.error(allErrorMessage.value)
    }
  } finally {
    allLoading.value = false
  }
}

async function refreshCurrent() {
  if (activeTab.value === 'pending') {
    await loadPendingUsers()
  } else {
    await loadAllUsers()
  }
}

async function handleTabChange(name) {
  if (name === 'all' && allUsers.value.length === 0) {
    await loadAllUsers()
  }
}

async function handleAudit(user, status) {
  if (isBusy.value) {
    return
  }

  const isApprove = status === 'ACTIVE'
  auditingId.value = user.id
  auditingStatus.value = status

  try {
    await ElMessageBox.confirm(
      isApprove
        ? `确定审核通过用户“${user.username || '-'}”（ID：${user.id}）吗？`
        : `确定拒绝用户“${user.username || '-'}”（ID：${user.id}）吗？`,
      isApprove ? '审核通过' : '审核拒绝',
      {
        type: 'warning',
        confirmButtonText: isApprove ? '通过' : '拒绝',
        cancelButtonText: '取消',
      }
    )
  } catch {
    auditingId.value = null
    auditingStatus.value = ''
    return
  }

  try {
    const body = await auditUser(user.id, status)
    ElMessage.success(
      body?.message || (isApprove ? '用户审核通过' : '用户审核未通过')
    )
    await Promise.all([loadPendingUsers(), loadAllUsers()])
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '审核失败，请稍后重试')
    }
  } finally {
    auditingId.value = null
    auditingStatus.value = ''
  }
}

function openEditDialog(user) {
  editingId.value = user.id
  editForm.realName = user.realName || ''
  editForm.phone = user.phone || ''
  editForm.email = user.email || ''
  editForm.city = user.city || ''
  editForm.gender = user.gender || ''
  editForm.bankAccount = user.bankAccount || ''
  editForm.status = user.status || 'ACTIVE'
  editVisible.value = true
}

async function handleSaveEdit() {
  if (editSaving.value || !editFormRef.value) {
    return
  }

  const valid = await editFormRef.value.validate().catch(() => false)

  if (!valid) {
    return
  }

  editSaving.value = true

  try {
    const body = await updateUser(editingId.value, {
      realName: editForm.realName.trim() || null,
      phone: editForm.phone.trim() || null,
      email: editForm.email.trim() || null,
      city: editForm.city.trim() || null,
      gender: editForm.gender || null,
      bankAccount: editForm.bankAccount.trim() || null,
      status: editForm.status,
    })

    ElMessage.success(body?.message || '用户资料修改成功')
    editVisible.value = false
    await Promise.all([loadPendingUsers(), loadAllUsers()])
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '用户资料修改失败')
    }
  } finally {
    editSaving.value = false
  }
}

function openRechargeDialog(user) {
  rechargeTarget.value = user
  rechargeForm.amount = ''
  rechargeVisible.value = true
}

async function handleRecharge() {
  if (recharging.value || !rechargeFormRef.value || !rechargeTarget.value) {
    return
  }

  const valid = await rechargeFormRef.value.validate().catch(() => false)

  if (!valid) {
    return
  }

  recharging.value = true

  try {
    const requestNo = `AR${Date.now()}${Math.random().toString(36).slice(2, 10)}`

    const body = await rechargeUser(rechargeTarget.value.id, {
      amount: Number(rechargeForm.amount),
      requestNo,
    })

    ElMessage.success(
      `${body?.message || '充值成功'}，用户当前余额 ${body?.data?.balance ?? '-'} 元`
    )
    rechargeVisible.value = false
    await Promise.all([loadPendingUsers(), loadAllUsers()])
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '充值失败，请稍后重试')
    }
  } finally {
    recharging.value = false
  }
}

async function handleDelete(user) {
  try {
    await ElMessageBox.confirm(
      `确定删除用户“${user.username || '-'}”（ID：${user.id}）吗？`
        + '存在订单、钱包流水、退货、评价等历史数据时后端会拒绝删除。',
      '删除用户',
      {
        type: 'warning',
        confirmButtonText: '删除',
        cancelButtonText: '取消',
      }
    )
  } catch {
    return
  }

  try {
    const body = await deleteUser(user.id)
    ElMessage.success(body?.message || '用户删除成功')
    await Promise.all([loadPendingUsers(), loadAllUsers()])
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '用户删除失败')
    }
  }
}

onMounted(loadPendingUsers)
</script>

<template>
  <div class="admin-user-page">
    <div class="admin-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button
        link
        type="primary"
        :loading="pendingLoading || allLoading"
        :disabled="isBusy"
        @click="refreshCurrent"
      >
        刷新
      </el-button>
    </div>

    <el-card class="admin-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">用户管理</span>
          <span class="admin-count">
            待审核 {{ pendingUsers.length }} 条 · 用户总数 {{ allUsers.length }} 条
          </span>
        </div>
      </template>

      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <el-tab-pane label="待审核用户" name="pending">
          <el-result
            v-if="pendingError"
            icon="error"
            title="待审核用户加载失败"
            :sub-title="pendingErrorMessage"
          >
            <template #extra>
              <el-button type="primary" :disabled="isBusy" @click="loadPendingUsers">
                重试
              </el-button>
            </template>
          </el-result>

          <el-empty
            v-else-if="!pendingLoading && pendingUsers.length === 0"
            description="暂无待审核用户"
          >
            <el-button type="primary" :disabled="isBusy" @click="loadPendingUsers">
              刷新
            </el-button>
          </el-empty>

          <el-table
            v-else
            v-loading="pendingLoading"
            :data="pendingUsers"
            border
            class="admin-table"
          >
            <el-table-column prop="id" label="用户 ID" width="100" />
            <el-table-column prop="username" label="用户名" min-width="150">
              <template #default="{ row }">
                {{ row.username || '-' }}
              </template>
            </el-table-column>
            <el-table-column prop="realName" label="真实姓名" min-width="130">
              <template #default="{ row }">
                {{ row.realName || '-' }}
              </template>
            </el-table-column>
            <el-table-column prop="phone" label="手机号" min-width="130">
              <template #default="{ row }">
                {{ row.phone || '-' }}
              </template>
            </el-table-column>
            <el-table-column label="审核状态" width="110">
              <template #default="{ row }">
                <el-tag :type="statusTagType(row.status)" size="small">
                  {{ statusText(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="210" fixed="right">
              <template #default="{ row }">
                <template v-if="row.status === 'PENDING'">
                  <el-button
                    type="success"
                    link
                    :loading="isAuditing(row, 'ACTIVE')"
                    :disabled="isBusy || pendingLoading"
                    @click="handleAudit(row, 'ACTIVE')"
                  >
                    通过
                  </el-button>
                  <el-button
                    type="danger"
                    link
                    :loading="isAuditing(row, 'REJECTED')"
                    :disabled="isBusy || pendingLoading"
                    @click="handleAudit(row, 'REJECTED')"
                  >
                    拒绝
                  </el-button>
                </template>
                <el-button
                  type="primary"
                  link
                  :disabled="isBusy"
                  @click="openEditDialog(row)"
                >
                  编辑
                </el-button>
                <span v-if="row.status !== 'PENDING'">-</span>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="全部用户" name="all">
          <div class="all-toolbar">
            <el-input
              v-model="keyword"
              placeholder="搜索用户名 / 姓名 / 手机号 / 城市 / 邮箱"
              clearable
              class="search-input"
            />
            <el-button :loading="allLoading" @click="loadAllUsers">
              刷新列表
            </el-button>
          </div>

          <el-result
            v-if="allError"
            icon="error"
            title="用户列表加载失败"
            :sub-title="allErrorMessage"
          >
            <template #extra>
              <el-button type="primary" @click="loadAllUsers">重试</el-button>
            </template>
          </el-result>

          <el-empty
            v-else-if="!allLoading && filteredUsers.length === 0"
            description="暂无用户"
          >
            <el-button type="primary" @click="loadAllUsers">刷新</el-button>
          </el-empty>

          <el-table
            v-else
            v-loading="allLoading"
            :data="filteredUsers"
            border
            class="admin-table"
          >
            <el-table-column prop="id" label="ID" width="80" />
            <el-table-column prop="username" label="用户名" min-width="130" />
            <el-table-column label="真实姓名" min-width="110">
              <template #default="{ row }">
                {{ row.realName || '-' }}
              </template>
            </el-table-column>
            <el-table-column label="手机号" min-width="125">
              <template #default="{ row }">
                {{ row.phone || '-' }}
              </template>
            </el-table-column>
            <el-table-column label="城市" width="100">
              <template #default="{ row }">
                {{ row.city || '-' }}
              </template>
            </el-table-column>
            <el-table-column label="性别" width="80">
              <template #default="{ row }">
                {{ row.gender || '-' }}
              </template>
            </el-table-column>
            <el-table-column label="银行账号" min-width="160">
              <template #default="{ row }">
                {{ row.bankAccount || '-' }}
              </template>
            </el-table-column>
            <el-table-column label="角色" width="100">
              <template #default="{ row }">
                {{ roleText(row.role) }}
              </template>
            </el-table-column>
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag :type="statusTagType(row.status)" size="small">
                  {{ statusText(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="220" fixed="right">
              <template #default="{ row }">
                <el-button
                  type="success"
                  link
                  :disabled="isBusy || row.role === 'ADMIN' || row.status !== 'ACTIVE'"
                  @click="openRechargeDialog(row)"
                >
                  充值
                </el-button>
                <el-button
                  type="primary"
                  link
                  :disabled="isBusy || row.role === 'ADMIN'"
                  @click="openEditDialog(row)"
                >
                  编辑
                </el-button>
                <el-button
                  type="danger"
                  link
                  :disabled="isBusy || row.role === 'ADMIN'"
                  @click="handleDelete(row)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <el-dialog v-model="rechargeVisible" title="管理员充值" width="460px">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="recharge-tip"
        title="充值属于资金操作，将写入管理员充值流水；重复提交同一请求不会重复入账。"
      />
      <el-form
        ref="rechargeFormRef"
        :model="rechargeForm"
        :rules="rechargeRules"
        label-width="90px"
        class="recharge-form"
      >
        <el-form-item label="目标用户">
          <span>
            {{ rechargeTarget?.username || '-' }}
            （ID：{{ rechargeTarget?.id ?? '-' }}）
          </span>
        </el-form-item>
        <el-form-item label="充值金额" prop="amount">
          <el-input
            v-model.trim="rechargeForm.amount"
            maxlength="8"
            placeholder="请输入充值金额，最多两位小数"
          >
            <template #append>元</template>
          </el-input>
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="rechargeVisible = false">取消</el-button>
        <el-button type="primary" :loading="recharging" @click="handleRecharge">
          确认充值
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="editVisible" title="编辑用户资料" width="520px">
      <el-form
        ref="editFormRef"
        :model="editForm"
        :rules="editRules"
        label-width="90px"
      >
        <el-form-item label="真实姓名" prop="realName">
          <el-input v-model.trim="editForm.realName" maxlength="50" />
        </el-form-item>
        <el-form-item label="手机号" prop="phone">
          <el-input v-model.trim="editForm.phone" maxlength="11" />
        </el-form-item>
        <el-form-item label="邮箱" prop="email">
          <el-input v-model.trim="editForm.email" maxlength="100" />
        </el-form-item>
        <el-form-item label="城市" prop="city">
          <el-input v-model.trim="editForm.city" maxlength="50" />
        </el-form-item>
        <el-form-item label="性别" prop="gender">
          <el-select v-model="editForm.gender" clearable style="width: 100%">
            <el-option label="男" value="男" />
            <el-option label="女" value="女" />
            <el-option label="保密" value="保密" />
          </el-select>
        </el-form-item>
        <el-form-item label="银行账号" prop="bankAccount">
          <el-input v-model.trim="editForm.bankAccount" maxlength="16" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-select v-model="editForm.status" style="width: 100%">
            <el-option label="待审核" value="PENDING" />
            <el-option label="已通过" value="ACTIVE" />
            <el-option label="已拒绝" value="REJECTED" />
          </el-select>
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="editSaving" @click="handleSaveEdit">
          保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-user-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.admin-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1250px;
  margin: 0 auto 12px;
}

.admin-card {
  max-width: 1250px;
  margin: 0 auto;
}

.admin-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.admin-title {
  font-size: 17px;
  font-weight: 700;
}

.admin-count {
  color: #909399;
  font-size: 13px;
}

.admin-table {
  width: 100%;
}

.all-toolbar {
  display: flex;
  gap: 12px;
  margin-bottom: 12px;
}

.search-input {
  max-width: 360px;
}

.recharge-tip {
  margin-bottom: 16px;
}

.recharge-form {
  margin-top: 4px;
}
</style>
