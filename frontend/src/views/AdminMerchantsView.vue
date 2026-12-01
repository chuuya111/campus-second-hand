<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  auditMerchant,
  changeMerchantLevel,
  fetchAdminMerchants,
  fetchMerchantEvaluation,
  fetchMerchantLevelHistory,
  fetchPendingMerchants,
} from '../api/merchant'
import { formatDateTime } from '../utils/order'
import { resolveFileUrl } from '../utils/fileUrl'

const router = useRouter()

const merchants = ref([])
const loading = ref(false)
const loadError = ref(false)
const loadErrorMessage = ref('')
const auditingId = ref(null)
const auditingStatus = ref('')

// ==================== 商家等级管理 ====================

const LEVEL_OPTIONS = [1, 2, 3, 4, 5].map((level) => ({
  value: level,
  label: `${level}级`,
}))

const FEE_RATE_BY_LEVEL = {
  1: 0.001,
  2: 0.002,
  3: 0.005,
  4: 0.0075,
  5: 0.01,
}

const STATUS_OPTIONS = [
  { value: 'PENDING', label: '待审核' },
  { value: 'APPROVED', label: '已通过' },
  { value: 'REJECTED', label: '已拒绝' },
]

const manageLoading = ref(false)
const manageError = ref(false)
const manageErrorMessage = ref('')
const manageList = ref([])
const manageTotal = ref(0)
const managePage = ref(1)
const MANAGE_PAGE_SIZE = 10
const manageFilters = reactive({
  keyword: '',
  level: '',
  status: '',
})

const levelDialogVisible = ref(false)
const levelSubmitting = ref(false)
const levelTarget = ref(null)
const levelForm = reactive({
  level: 1,
  reason: '',
})

const historyDialogVisible = ref(false)
const historyLoading = ref(false)
const historyError = ref(false)
const historyMerchant = ref(null)
const historyList = ref([])
const historyTotal = ref(0)
const historyPage = ref(1)
const HISTORY_PAGE_SIZE = 10

const EVALUATION_ACTION_TEXT = {
  UPGRADE: '自动升级',
  DOWNGRADE: '自动降级',
  NONE: '等级不变',
  PROTECTED: '保护期跳过',
}

const PROTECTION_TEXT = {
  NEW_MERCHANT: '新商家90天保护期',
  MANUAL_CHANGE: '管理员调级后90天保护期',
}

const evaluationDialogVisible = ref(false)
const evaluationLoading = ref(false)
const evaluationError = ref('')
const evaluationData = ref(null)

const selectedFeeRate = computed(() => {
  const rate = FEE_RATE_BY_LEVEL[levelForm.level]

  return rate === undefined ? '-' : formatFeeRate(rate)
})

function formatFeeRate(rate) {
  const number = Number(rate)

  if (!Number.isFinite(number)) {
    return '-'
  }

  // 0.0010 -> 0.1%，0.0075 -> 0.75%，0.0100 -> 1%
  return `${(number * 100).toFixed(4).replace(/0+$/, '').replace(/\.$/, '')}%`
}

function statusText(statusValue) {
  const matched = STATUS_OPTIONS.find((item) => item.value === statusValue)

  return matched ? matched.label : statusValue || '-'
}

function statusTagType(statusValue) {
  if (statusValue === 'APPROVED') {
    return 'success'
  }

  if (statusValue === 'REJECTED') {
    return 'danger'
  }

  return 'warning'
}

function formatPercent(value) {
  const number = Number(value)

  return Number.isFinite(number) ? `${number.toFixed(2)}%` : '-'
}

function evaluationActionText(action) {
  return EVALUATION_ACTION_TEXT[action] || action || '-'
}

function protectionText(type) {
  return PROTECTION_TEXT[type] || type || ''
}

async function loadEvaluation(merchantId) {
  evaluationLoading.value = true
  evaluationError.value = ''
  evaluationData.value = null

  try {
    evaluationData.value = await fetchMerchantEvaluation(merchantId)
  } catch (error) {
    evaluationError.value = error.message || '评估详情加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(evaluationError.value)
    }
  } finally {
    evaluationLoading.value = false
  }
}

function openEvaluationDialog(merchant) {
  evaluationDialogVisible.value = true
  loadEvaluation(merchant.id)
}

const isEmpty = computed(() => !loading.value && merchants.value.length === 0)

function shopName(merchant) {
  return merchant?.shopName || `商家 #${merchant?.id ?? '-'}`
}

async function loadMerchants() {
  loading.value = true
  loadError.value = false
  loadErrorMessage.value = ''

  try {
    merchants.value = await fetchPendingMerchants()
  } catch (error) {
    merchants.value = []
    loadError.value = true
    loadErrorMessage.value = error.message || '待审核商家加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(loadErrorMessage.value)
    }
  } finally {
    loading.value = false
  }
}

async function handleAudit(merchant, status) {
  if (auditingId.value !== null) {
    return
  }

  const isApprove = status === 'APPROVED'

  try {
    await ElMessageBox.confirm(
      isApprove
        ? `确定审核通过商家“${shopName(merchant)}”的入驻申请吗？`
        : `确定拒绝商家“${shopName(merchant)}”的入驻申请吗？拒绝后该用户可以修改资料后重新申请。`,
      isApprove ? '审核通过' : '审核拒绝',
      {
        type: 'warning',
        confirmButtonText: isApprove ? '通过' : '拒绝',
        cancelButtonText: '取消',
      }
    )
  } catch {
    return
  }

  auditingId.value = merchant.id
  auditingStatus.value = status

  try {
    const body = await auditMerchant(merchant.id, status)
    ElMessage.success(body?.message || (isApprove ? '商家审核通过' : '商家审核拒绝'))
    await loadMerchants()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '审核失败，请稍后重试')
    }
  } finally {
    auditingId.value = null
    auditingStatus.value = ''
  }
}

async function loadManagedMerchants() {
  manageLoading.value = true
  manageError.value = false
  manageErrorMessage.value = ''

  try {
    const data = await fetchAdminMerchants({
      keyword: manageFilters.keyword.trim() || undefined,
      level: manageFilters.level === '' ? undefined : manageFilters.level,
      status: manageFilters.status || undefined,
      page: managePage.value,
      size: MANAGE_PAGE_SIZE,
    })

    manageList.value = Array.isArray(data?.list) ? data.list : []
    manageTotal.value = Number(data?.total ?? 0)
  } catch (error) {
    manageList.value = []
    manageTotal.value = 0
    manageError.value = true
    manageErrorMessage.value = error.message || '商家列表加载失败，请稍后重试'

    if (!error.isMessageShown) {
      ElMessage.error(manageErrorMessage.value)
    }
  } finally {
    manageLoading.value = false
  }
}

function handleManageSearch() {
  managePage.value = 1
  loadManagedMerchants()
}

function handleManageReset() {
  manageFilters.keyword = ''
  manageFilters.level = ''
  manageFilters.status = ''
  managePage.value = 1
  loadManagedMerchants()
}

function handleManagePageChange(nextPage) {
  managePage.value = nextPage
  loadManagedMerchants()
}

function openLevelDialog(merchant) {
  levelTarget.value = merchant
  levelForm.level = merchant?.level ?? 1
  levelForm.reason = ''
  levelDialogVisible.value = true
}

async function submitLevelChange() {
  if (levelSubmitting.value || !levelTarget.value) {
    return
  }

  if (!levelForm.level || levelForm.level < 1 || levelForm.level > 5) {
    ElMessage.warning('商家等级只能为1到5级')
    return
  }

  const reason = levelForm.reason.trim()

  if (!reason) {
    ElMessage.warning('请填写调整原因')
    return
  }

  levelSubmitting.value = true

  try {
    const updated = await changeMerchantLevel(levelTarget.value.id, {
      level: levelForm.level,
      reason,
    })

    ElMessage.success('商家等级调整成功')
    levelDialogVisible.value = false

    // 使用后端返回的最新数据刷新列表，确保展示等级与费率一致
    if (updated?.id) {
      const index = manageList.value.findIndex((item) => item.id === updated.id)

      if (index >= 0) {
        manageList.value[index] = { ...manageList.value[index], ...updated }
      }
    }

    await loadManagedMerchants()
  } catch (error) {
    if (!error.isMessageShown) {
      ElMessage.error(error.message || '商家等级调整失败，请稍后重试')
    }
  } finally {
    levelSubmitting.value = false
  }
}

async function loadLevelHistory() {
  if (!historyMerchant.value) {
    return
  }

  historyLoading.value = true
  historyError.value = false

  try {
    const data = await fetchMerchantLevelHistory(historyMerchant.value.id, {
      page: historyPage.value,
      size: HISTORY_PAGE_SIZE,
    })

    historyList.value = Array.isArray(data?.list) ? data.list : []
    historyTotal.value = Number(data?.total ?? 0)
  } catch (error) {
    historyList.value = []
    historyTotal.value = 0
    historyError.value = true

    if (!error.isMessageShown) {
      ElMessage.error(error.message || '等级调整历史加载失败，请稍后重试')
    }
  } finally {
    historyLoading.value = false
  }
}

function openHistoryDialog(merchant) {
  historyMerchant.value = merchant
  historyPage.value = 1
  historyList.value = []
  historyTotal.value = 0
  historyDialogVisible.value = true
  loadLevelHistory()
}

function handleHistoryPageChange(nextPage) {
  historyPage.value = nextPage
  loadLevelHistory()
}

onMounted(() => {
  loadMerchants()
  loadManagedMerchants()
})
</script>

<template>
  <div class="admin-merchant-page">
    <div class="admin-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button link type="primary" :loading="loading" @click="loadMerchants">
        刷新
      </el-button>
    </div>

    <el-card class="admin-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">商家入驻审核</span>
          <span class="admin-count">待审核 {{ merchants.length }} 条</span>
        </div>
      </template>

      <el-result
        v-if="loadError"
        icon="error"
        title="待审核商家加载失败"
        :sub-title="loadErrorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="loadMerchants">重试</el-button>
        </template>
      </el-result>

      <el-empty
        v-else-if="isEmpty"
        description="暂无待审核商家申请"
      >
        <el-button type="primary" @click="loadMerchants">刷新</el-button>
      </el-empty>

      <el-table
        v-else
        v-loading="loading"
        :data="merchants"
        border
        class="admin-table"
      >
        <el-table-column prop="shopName" label="店铺名称" min-width="140">
          <template #default="{ row }">
            {{ row.shopName || '-' }}
          </template>
        </el-table-column>

        <el-table-column prop="shopDescription" label="店铺介绍" min-width="200">
          <template #default="{ row }">
            {{ row.shopDescription || '-' }}
          </template>
        </el-table-column>

        <el-table-column label="申请人资料" min-width="210">
          <template #default="{ row }">
            <div class="applicant-info">
              <span>姓名：{{ row.realName || '-' }}</span>
              <span>性别：{{ row.gender || '-' }}</span>
              <span>手机号：{{ row.phone || '-' }}</span>
              <span>银行账号：{{ row.bankAccount || '-' }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="申请资料" min-width="180">
          <template #default="{ row }">
            <div class="material-links">
              <div v-if="row.idCardImage" class="material-item">
                <span class="material-label">身份证</span>
                <el-image
                  class="material-image"
                  :src="resolveFileUrl(row.idCardImage)"
                  :preview-src-list="[resolveFileUrl(row.idCardImage)]"
                  fit="cover"
                  preview-teleported
                />
              </div>
              <span v-else class="material-empty">身份证图片：未上传</span>

              <div v-if="row.businessLicenseImage" class="material-item">
                <span class="material-label">营业执照</span>
                <el-image
                  class="material-image"
                  :src="resolveFileUrl(row.businessLicenseImage)"
                  :preview-src-list="[resolveFileUrl(row.businessLicenseImage)]"
                  fit="cover"
                  preview-teleported
                />
              </div>
              <span v-else class="material-empty">营业执照图片：未上传</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="申请时间" width="180">
          <template #default="{ row }">
            {{ formatDateTime(row.createdAt) }}
          </template>
        </el-table-column>

        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button
              type="success"
              link
              :loading="auditingId === row.id && auditingStatus === 'APPROVED'"
              :disabled="auditingId !== null"
              @click="handleAudit(row, 'APPROVED')"
            >
              通过
            </el-button>
            <el-button
              type="danger"
              link
              :loading="auditingId === row.id && auditingStatus === 'REJECTED'"
              :disabled="auditingId !== null"
              @click="handleAudit(row, 'REJECTED')"
            >
              拒绝
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card class="admin-card manage-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">商家等级管理</span>
          <span class="admin-count">共 {{ manageTotal }} 家</span>
        </div>
      </template>

      <div class="manage-filters">
        <el-input
          v-model="manageFilters.keyword"
          class="filter-keyword"
          placeholder="商家名称或关联用户"
          clearable
          @keyup.enter="handleManageSearch"
        />
        <el-select
          v-model="manageFilters.level"
          class="filter-select"
          placeholder="全部等级"
          clearable
        >
          <el-option
            v-for="item in LEVEL_OPTIONS"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <el-select
          v-model="manageFilters.status"
          class="filter-select"
          placeholder="全部状态"
          clearable
        >
          <el-option
            v-for="item in STATUS_OPTIONS"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <el-button type="primary" :loading="manageLoading" @click="handleManageSearch">
          查询
        </el-button>
        <el-button @click="handleManageReset">重置</el-button>
      </div>

      <el-result
        v-if="manageError"
        icon="error"
        title="商家列表加载失败"
        :sub-title="manageErrorMessage"
      >
        <template #extra>
          <el-button type="primary" @click="loadManagedMerchants">重试</el-button>
        </template>
      </el-result>

      <template v-else>
        <el-table
          v-loading="manageLoading"
          :data="manageList"
          border
          class="admin-table"
          empty-text="暂无商家"
        >
          <el-table-column label="店铺名称" min-width="150">
            <template #default="{ row }">
              {{ row.shopName || '-' }}
            </template>
          </el-table-column>

          <el-table-column label="关联用户" min-width="140">
            <template #default="{ row }">
              {{ row.username || '-' }}
            </template>
          </el-table-column>

          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="statusTagType(row.auditStatus)" size="small">
                {{ statusText(row.auditStatus) }}
              </el-tag>
            </template>
          </el-table-column>

          <el-table-column label="当前等级" width="110">
            <template #default="{ row }">
              {{ row.level ? `${row.level}级` : '-' }}
            </template>
          </el-table-column>

          <el-table-column label="手续费率" width="110">
            <template #default="{ row }">
              {{ formatFeeRate(row.feeRate) }}
            </template>
          </el-table-column>

          <el-table-column label="创建时间" width="180">
            <template #default="{ row }">
              {{ formatDateTime(row.createdAt) }}
            </template>
          </el-table-column>

          <el-table-column label="操作" width="260" fixed="right">
            <template #default="{ row }">
              <el-button type="primary" link @click="openLevelDialog(row)">
                调整等级
              </el-button>
              <el-button link @click="openEvaluationDialog(row)">
                评估详情
              </el-button>
              <el-button link @click="openHistoryDialog(row)">
                调整历史
              </el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-pagination
          class="manage-pagination"
          background
          layout="total, prev, pager, next"
          :total="manageTotal"
          :page-size="MANAGE_PAGE_SIZE"
          :current-page="managePage"
          :disabled="manageLoading"
          @current-change="handleManagePageChange"
        />
      </template>
    </el-card>

    <el-dialog v-model="levelDialogVisible" title="调整商家等级" width="480px">
      <p class="dialog-summary">
        商家：{{ levelTarget?.shopName || '-' }} /
        当前等级：{{ levelTarget?.level ? `${levelTarget.level}级` : '-' }} /
        当前费率：{{ formatFeeRate(levelTarget?.feeRate) }}
      </p>

      <el-form label-width="90px">
        <el-form-item label="目标等级" required>
          <el-select v-model="levelForm.level" class="dialog-select">
            <el-option
              v-for="item in LEVEL_OPTIONS"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="对应费率">
          <span class="fee-preview">{{ selectedFeeRate }}</span>
          <span class="form-tip">费率由等级自动确定，不可手动修改</span>
        </el-form-item>

        <el-form-item label="调整原因" required>
          <el-input
            v-model="levelForm.reason"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="请填写本次等级调整原因"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="levelDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="levelSubmitting" @click="submitLevelChange">
          确认调整
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="evaluationDialogVisible" title="商家等级评估详情" width="760px">
      <div v-loading="evaluationLoading" class="evaluation-body">
        <el-result
          v-if="evaluationError"
          icon="error"
          title="评估详情加载失败"
          :sub-title="evaluationError"
        />

        <el-descriptions v-else-if="evaluationData" :column="2" border>
          <el-descriptions-item label="店铺名称">
            {{ evaluationData.shopName || '-' }}
          </el-descriptions-item>
          <el-descriptions-item label="当前等级">
            {{ evaluationData.level ? `${evaluationData.level}级` : '-' }}
          </el-descriptions-item>
          <el-descriptions-item label="当前手续费率">
            {{ formatFeeRate(evaluationData.feeRate) }}
          </el-descriptions-item>
          <el-descriptions-item label="入驻时间">
            {{ formatDateTime(evaluationData.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="保护期状态">
            <el-tag
              :type="evaluationData.protectedNow ? 'warning' : 'success'"
              size="small"
            >
              {{ evaluationData.protectedNow ? '保护期内' : '可参与自动调级' }}
            </el-tag>
            <span v-if="evaluationData.protectedNow" class="form-tip">
              {{ protectionText(evaluationData.protectionType) }}
              <template v-if="evaluationData.protectionUntil">
                ，至 {{ formatDateTime(evaluationData.protectionUntil) }}
              </template>
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="最近评估时间">
            {{ formatDateTime(evaluationData.lastEvaluatedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="最近评估周期">
            {{ evaluationData.lastEvaluationPeriod || '暂无评估记录' }}
          </el-descriptions-item>
          <el-descriptions-item label="最近评估结果">
            {{ evaluationActionText(evaluationData.lastEvaluationAction) }}
            <el-tag
              v-if="evaluationData.lastRiskFlag"
              type="danger"
              size="small"
              class="risk-tag"
            >
              降级风险 ×{{ evaluationData.lastRiskStreak ?? 0 }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="近12个月有效评价">
            {{ evaluationData.validReviewCount ?? 0 }} 条
          </el-descriptions-item>
          <el-descriptions-item label="近12个月平均星级">
            {{ evaluationData.averageRating ?? '暂无评价数据' }}
          </el-descriptions-item>
          <el-descriptions-item label="近12个月满意度">
            {{
              evaluationData.validReviewCount
                ? formatPercent(evaluationData.satisfactionRate)
                : '暂无评价数据'
            }}
          </el-descriptions-item>
          <el-descriptions-item label="近12个月已结算交易额">
            {{ evaluationData.settledAmount ?? '0.00' }} 元
          </el-descriptions-item>
          <el-descriptions-item label="近12个月完成订单数">
            {{ evaluationData.completedOrderCount ?? 0 }} 单
          </el-descriptions-item>
          <el-descriptions-item label="最近评估说明" :span="2">
            {{ evaluationData.lastEvaluationReason || '暂无评估记录' }}
          </el-descriptions-item>
        </el-descriptions>
      </div>

      <template #footer>
        <el-button @click="evaluationDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="historyDialogVisible" title="等级调整历史" width="760px">
      <p class="dialog-summary">
        商家：{{ historyMerchant?.shopName || '-' }}（共 {{ historyTotal }} 条记录）
      </p>

      <el-table
        v-loading="historyLoading"
        :data="historyList"
        border
        max-height="420"
        empty-text="暂无等级调整记录"
      >
        <el-table-column label="变更时间" width="170">
          <template #default="{ row }">
            {{ formatDateTime(row.createdAt) }}
          </template>
        </el-table-column>
        <el-table-column label="原等级" width="80">
          <template #default="{ row }">{{ row.oldLevel }}级</template>
        </el-table-column>
        <el-table-column label="新等级" width="80">
          <template #default="{ row }">{{ row.newLevel }}级</template>
        </el-table-column>
        <el-table-column label="原费率" width="90">
          <template #default="{ row }">{{ formatFeeRate(row.oldFeeRate) }}</template>
        </el-table-column>
        <el-table-column label="新费率" width="90">
          <template #default="{ row }">{{ formatFeeRate(row.newFeeRate) }}</template>
        </el-table-column>
        <el-table-column label="类型" width="90">
          <template #default="{ row }">
            <el-tag :type="row.changeType === 'AUTO' ? 'warning' : 'info'" size="small">
              {{ row.changeType === 'AUTO' ? '自动' : '手动' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作管理员" width="140">
          <template #default="{ row }">{{ row.operatorName || row.operatorId || '-' }}</template>
        </el-table-column>
        <el-table-column label="调整原因" min-width="160">
          <template #default="{ row }">{{ row.reason || '-' }}</template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-if="historyTotal > HISTORY_PAGE_SIZE"
        class="manage-pagination"
        background
        layout="total, prev, pager, next"
        :total="historyTotal"
        :page-size="HISTORY_PAGE_SIZE"
        :current-page="historyPage"
        :disabled="historyLoading"
        @current-change="handleHistoryPageChange"
      />
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-merchant-page {
  min-height: 100%;
  padding: 16px;
  box-sizing: border-box;
}

.admin-topbar {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 1100px;
  margin: 0 auto 12px;
}

.admin-card {
  max-width: 1100px;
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

.manage-card {
  margin-top: 16px;
}

.manage-filters {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 14px;
}

.filter-keyword {
  width: 220px;
}

.filter-select {
  width: 140px;
}

.manage-pagination {
  margin-top: 14px;
  justify-content: flex-end;
}

.dialog-summary {
  margin: 0 0 14px;
  color: #606266;
  font-size: 13px;
  word-break: break-all;
}

.dialog-select {
  width: 100%;
}

.fee-preview {
  color: #303133;
  font-weight: 600;
}

.form-tip {
  margin-left: 10px;
  color: #909399;
  font-size: 12px;
}

.evaluation-body {
  min-height: 120px;
}

.risk-tag {
  margin-left: 8px;
}

.material-links {
  display: flex;
  flex-direction: column;
  gap: 6px;
  align-items: flex-start;
}

.material-item {
  display: flex;
  align-items: center;
  gap: 8px;
}

.material-label {
  color: #606266;
  font-size: 12px;
}

.material-image {
  width: 72px;
  height: 54px;
  border: 1px solid #ebeef5;
  border-radius: 4px;
}

.applicant-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  color: #606266;
  font-size: 13px;
}

.material-empty {
  color: #909399;
  font-size: 12px;
  word-break: break-all;
}
</style>
