<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createCategory,
  deleteCategory,
  disableCategory,
  enableCategory,
  fetchAdminCategoryList,
  updateCategory,
} from '../../api/category'
import { formatDateTime } from '../../utils/order'

const router = useRouter()

const categories = ref([])
const loading = ref(false)
const loadError = ref(false)
const loadErrorMessage = ref('')

// 行内操作互斥：同一时间只允许一个启停/删除请求
const busyId = ref(null)
const busyAction = ref('')

const dialogVisible = ref(false)
const formMode = ref('create')
const formTarget = ref(null)
const formRef = ref(null)
const submitting = ref(false)
const form = reactive({
  name: '',
  sortOrder: 0,
})

const formRules = {
  name: [
    { required: true, message: '请输入分类名称', trigger: 'blur' },
    { max: 50, message: '分类名称不能超过50个字符', trigger: 'blur' },
  ],
}

const isEmpty = computed(
  () => !loading.value && !loadError.value && categories.value.length === 0
)
const isBusy = computed(() => busyId.value !== null || submitting.value)
const dialogTitle = computed(() =>
  formMode.value === 'create' ? '新增分类' : '编辑分类'
)

function isActionLoading(row, action) {
  return busyId.value === row.id && busyAction.value === action
}

function statusText(status) {
  return status === 1 ? '启用中' : '已停用'
}

function statusTagType(status) {
  return status === 1 ? 'success' : 'info'
}

async function loadCategories() {
  if (loading.value) {
    return
  }

  loading.value = true
  loadError.value = false
  loadErrorMessage.value = ''

  try {
    categories.value = await fetchAdminCategoryList()
  } catch (error) {
    categories.value = []
    loadError.value = true
    loadErrorMessage.value = error?.message || '分类列表加载失败，请稍后重试'

    if (!error?.isMessageShown) {
      ElMessage.error(loadErrorMessage.value)
    }
  } finally {
    loading.value = false
  }
}

function openCreateDialog() {
  if (isBusy.value) {
    return
  }

  formMode.value = 'create'
  formTarget.value = null
  form.name = ''
  form.sortOrder = 0
  dialogVisible.value = true
}

function openEditDialog(row) {
  if (isBusy.value) {
    return
  }

  formMode.value = 'edit'
  formTarget.value = row
  form.name = row.name || ''
  form.sortOrder = Number.isInteger(row.sortOrder) ? row.sortOrder : 0
  dialogVisible.value = true
}

function closeDialog() {
  if (submitting.value) {
    return
  }

  dialogVisible.value = false
  formTarget.value = null
  formRef.value?.clearValidate()
}

async function submitForm() {
  if (submitting.value) {
    return
  }

  try {
    await formRef.value?.validate()
  } catch {
    return
  }

  const payload = {
    name: form.name.trim(),
    sortOrder: Number(form.sortOrder ?? 0),
  }

  submitting.value = true

  try {
    const body = formMode.value === 'create'
      ? await createCategory(payload)
      : await updateCategory(formTarget.value.id, payload)

    ElMessage.success(
      body?.message || (formMode.value === 'create' ? '分类新增成功' : '分类修改成功')
    )
    dialogVisible.value = false
    formTarget.value = null
    await loadCategories()
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '保存失败，请稍后重试')
    }
  } finally {
    submitting.value = false
  }
}

async function handleToggle(row) {
  if (isBusy.value) {
    return
  }

  const isDisable = row.status === 1

  try {
    await ElMessageBox.confirm(
      isDisable
        ? `确定停用分类“${row.name}”吗？停用后买家端将不再展示该分类。`
        : `确定启用分类“${row.name}”吗？启用后买家端可再次看到该分类。`,
      isDisable ? '停用分类' : '启用分类',
      {
        type: 'warning',
        confirmButtonText: isDisable ? '停用' : '启用',
        cancelButtonText: '取消',
      }
    )
  } catch {
    return
  }

  busyId.value = row.id
  busyAction.value = isDisable ? 'disable' : 'enable'

  try {
    const body = isDisable
      ? await disableCategory(row.id)
      : await enableCategory(row.id)

    ElMessage.success(body?.message || (isDisable ? '分类已停用' : '分类已启用'))
    await loadCategories()
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '操作失败，请稍后重试')
    }
  } finally {
    busyId.value = null
    busyAction.value = ''
  }
}

async function handleDelete(row) {
  if (isBusy.value) {
    return
  }

  try {
    await ElMessageBox.confirm(
      `确定删除分类“${row.name}”吗？删除后不可恢复；该分类仍有关联商品（含已删除商品）时不能删除。`,
      '删除分类',
      {
        type: 'warning',
        confirmButtonText: '删除',
        cancelButtonText: '取消',
      }
    )
  } catch {
    return
  }

  busyId.value = row.id
  busyAction.value = 'delete'

  try {
    const body = await deleteCategory(row.id)
    ElMessage.success(body?.message || '分类删除成功')
    await loadCategories()
  } catch (error) {
    if (!error?.isMessageShown) {
      ElMessage.error(error?.message || '删除失败，请稍后重试')
    }
  } finally {
    busyId.value = null
    busyAction.value = ''
  }
}

onMounted(loadCategories)
</script>

<template>
  <div class="admin-category-page">
    <div class="admin-topbar">
      <el-button link @click="router.push({ name: 'home' })">返回首页</el-button>
      <el-button
        link
        type="primary"
        :loading="loading"
        :disabled="isBusy"
        @click="loadCategories"
      >
        刷新
      </el-button>
      <el-button
        type="primary"
        size="small"
        :disabled="isBusy || loading"
        @click="openCreateDialog"
      >
        新增分类
      </el-button>
    </div>

    <el-card class="admin-card" shadow="never">
      <template #header>
        <div class="admin-header">
          <span class="admin-title">分类管理</span>
          <span class="admin-count">共 {{ categories.length }} 个分类</span>
        </div>
      </template>

      <el-result
        v-if="loadError"
        icon="error"
        title="分类列表加载失败"
        :sub-title="loadErrorMessage"
      >
        <template #extra>
          <el-button type="primary" :disabled="isBusy" @click="loadCategories">重试</el-button>
        </template>
      </el-result>

      <el-empty
        v-else-if="isEmpty"
        description="暂无分类"
      >
        <el-button type="primary" :disabled="isBusy" @click="loadCategories">刷新</el-button>
      </el-empty>

      <el-table
        v-else
        v-loading="loading"
        :data="categories"
        border
        class="admin-table"
      >
        <el-table-column prop="id" label="分类 ID" width="100" />

        <el-table-column prop="name" label="分类名称" min-width="180">
          <template #default="{ row }">
            {{ row.name || '-' }}
          </template>
        </el-table-column>

        <el-table-column label="排序" width="100">
          <template #default="{ row }">
            {{ row.sortOrder ?? 0 }}
          </template>
        </el-table-column>

        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)" size="small">
              {{ statusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column label="创建时间" width="180">
          <template #default="{ row }">
            {{ formatDateTime(row.createdAt) }}
          </template>
        </el-table-column>

        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button
              type="primary"
              link
              :disabled="isBusy || loading"
              @click="openEditDialog(row)"
            >
              编辑
            </el-button>
            <el-button
              v-if="row.status === 1"
              type="warning"
              link
              :loading="isActionLoading(row, 'disable')"
              :disabled="isBusy || loading"
              @click="handleToggle(row)"
            >
              停用
            </el-button>
            <el-button
              v-else
              type="success"
              link
              :loading="isActionLoading(row, 'enable')"
              :disabled="isBusy || loading"
              @click="handleToggle(row)"
            >
              启用
            </el-button>
            <el-button
              type="danger"
              link
              :loading="isActionLoading(row, 'delete')"
              :disabled="isBusy || loading"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <p v-if="!loadError" class="admin-tip">
        列表来自 GET /admin/categories，包含启用与停用分类；停用后分类仍会保留在列表中，可直接重新启用。
        分类无任何商品关联（含已删除商品）时才允许删除，否则会提示仍有关联商品。
      </p>
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogTitle"
      width="480px"
      :close-on-click-modal="!submitting"
      :close-on-press-escape="!submitting"
      :show-close="!submitting"
      @closed="closeDialog"
    >
      <el-form
        ref="formRef"
        :model="form"
        :rules="formRules"
        label-width="90px"
        :disabled="submitting"
        @submit.prevent
      >
        <el-form-item label="分类名称" prop="name">
          <el-input
            v-model="form.name"
            maxlength="50"
            show-word-limit
            placeholder="请输入分类名称（最多50个字符）"
          />
        </el-form-item>

        <el-form-item label="排序" prop="sortOrder">
          <el-input-number v-model="form.sortOrder" :min="0" :step="1" />
          <span class="form-hint">数值越小越靠前</span>
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button :disabled="submitting" @click="closeDialog">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">
          保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-category-page {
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

.admin-tip {
  margin: 12px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}

.form-hint {
  margin-left: 10px;
  color: #909399;
  font-size: 12px;
}
</style>
