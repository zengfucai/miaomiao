<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi } from '../../api'

const loading = ref(true)
const rows = ref([])
const total = ref(0)
const query = reactive({ keyword: '', category: '', enabled: '', page: 1, size: 20 })
const editVisible = ref(false)
const importVisible = ref(false)
const testVisible = ref(false)
const saving = ref(false)
const form = reactive({ id: null, word: '', category: 'GENERAL', enabled: true })
const importForm = reactive({ content: '', category: 'GENERAL' })
const importResult = ref(null)
const testText = ref('')
const testResult = ref(null)

async function load () {
  loading.value = true
  try {
    const params = { keyword: query.keyword || undefined, category: query.category || undefined, page: query.page, size: query.size }
    if (query.enabled !== '') params.enabled = query.enabled === '1'
    const res = await adminApi.sensitiveWords(params)
    rows.value = res?.list || []
    total.value = Number(res?.total || 0)
  } catch (e) {
    ElMessage.error(e?.message || '敏感词加载失败')
  } finally {
    loading.value = false
  }
}

function resetForm () {
  form.id = null
  form.word = ''
  form.category = 'GENERAL'
  form.enabled = true
}

function openCreate () {
  resetForm()
  editVisible.value = true
}

function openEdit (row) {
  form.id = row.id
  form.word = row.word
  form.category = row.category || 'GENERAL'
  form.enabled = Number(row.enabled) === 1 || row.enabled === true
  editVisible.value = true
}

async function save () {
  if (!form.word.trim()) return ElMessage.warning('请输入敏感词')
  saving.value = true
  try {
    if (form.id) {
      await adminApi.updateSensitiveWord(form.id, { word: form.word.trim(), category: form.category, enabled: form.enabled })
    } else {
      await adminApi.createSensitiveWord({ word: form.word.trim(), category: form.category })
    }
    ElMessage.success(form.id ? '已保存，立即生效' : '已新增，立即生效')
    editVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function toggle (row) {
  const next = !(Number(row.enabled) === 1 || row.enabled === true)
  try {
    await adminApi.updateSensitiveWord(row.id, { enabled: next })
    ElMessage.success(next ? '已启用，立即生效' : '已停用，立即生效')
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '操作失败')
  }
}

async function remove (row) {
  try {
    await ElMessageBox.confirm(`确定删除敏感词「${row.word}」？删除后立即生效。`, '删除确认', { type: 'warning' })
    await adminApi.deleteSensitiveWord(row.id)
    ElMessage.success('已删除，立即生效')
    await load()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.message || '删除失败')
  }
}

async function doImport () {
  if (!importForm.content.trim()) return ElMessage.warning('请粘贴要导入的敏感词')
  saving.value = true
  try {
    const res = await adminApi.importSensitiveWords({ content: importForm.content, category: importForm.category })
    importResult.value = res
    ElMessage.success(`导入完成：新增 ${res?.imported || 0}，跳过 ${res?.skipped || 0}`)
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '导入失败')
  } finally {
    saving.value = false
  }
}

async function doTest () {
  if (!testText.value.trim()) return ElMessage.warning('请输入要测试的文本')
  try {
    testResult.value = await adminApi.testSensitiveWords(testText.value)
  } catch (e) {
    ElMessage.error(e?.message || '测试失败')
  }
}

function categoryLabel (c) {
  return { GENERAL: '通用', PROHIBITED: '禁止发布', RESTRICTED: '限制推广' }[c] || c || '通用'
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="head">
      <div>
        <h2>敏感词管理</h2>
        <p class="hint">数据库是唯一词库，新增/停用/删除后立即生效；命中范围覆盖商品发布、店铺信息、问答与聊天。</p>
      </div>
      <div class="actions">
        <el-button @click="testVisible = true">测试工具</el-button>
        <el-button @click="importVisible = true">批量导入</el-button>
        <el-button type="primary" @click="openCreate">新增敏感词</el-button>
      </div>
    </div>

    <el-card shadow="never">
      <div class="filters">
        <el-input v-model="query.keyword" placeholder="搜索敏感词" clearable style="width: 220px" @keyup.enter="query.page = 1; load()" />
        <el-select v-model="query.category" placeholder="全部分类" clearable style="width: 150px" @change="query.page = 1; load()">
          <el-option label="通用" value="GENERAL" />
          <el-option label="禁止发布" value="PROHIBITED" />
          <el-option label="限制推广" value="RESTRICTED" />
        </el-select>
        <el-select v-model="query.enabled" placeholder="全部状态" clearable style="width: 130px" @change="query.page = 1; load()">
          <el-option label="启用" value="1" />
          <el-option label="停用" value="0" />
        </el-select>
        <el-button type="primary" plain @click="query.page = 1; load()">查询</el-button>
        <span class="total">共 {{ total }} 条</span>
      </div>

      <el-table v-loading="loading" :data="rows" size="small" empty-text="暂无敏感词">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="word" label="敏感词" min-width="180" />
        <el-table-column label="分类" width="120">
          <template #default="{ row }">{{ categoryLabel(row.category) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="(Number(row.enabled) === 1 || row.enabled === true) ? 'success' : 'info'">
              {{ (Number(row.enabled) === 1 || row.enabled === true) ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="170" />
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link :type="(Number(row.enabled) === 1 || row.enabled === true) ? 'warning' : 'success'" @click="toggle(row)">
              {{ (Number(row.enabled) === 1 || row.enabled === true) ? '停用' : '启用' }}
            </el-button>
            <el-button link type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.size"
          :total="total"
          layout="prev, pager, next, sizes"
          @current-change="load"
          @size-change="query.page = 1; load()"
        />
      </div>
    </el-card>

    <el-dialog v-model="editVisible" :title="form.id ? '编辑敏感词' : '新增敏感词'" width="460px">
      <el-form label-width="80px">
        <el-form-item label="敏感词"><el-input v-model="form.word" maxlength="30" show-word-limit /></el-form-item>
        <el-form-item label="分类">
          <el-select v-model="form.category" style="width: 100%">
            <el-option label="通用" value="GENERAL" />
            <el-option label="禁止发布" value="PROHIBITED" />
            <el-option label="限制推广" value="RESTRICTED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="form.id" label="启用">
          <el-switch v-model="form.enabled" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存并立即生效</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="importVisible" title="批量导入敏感词" width="560px">
      <p class="hint">一行一个词，也支持逗号/顿号分隔；重复词自动跳过，不会覆盖已有词分类。</p>
      <el-select v-model="importForm.category" style="width: 180px; margin-bottom: 10px">
        <el-option label="通用" value="GENERAL" />
        <el-option label="禁止发布" value="PROHIBITED" />
        <el-option label="限制推广" value="RESTRICTED" />
      </el-select>
      <el-input v-model="importForm.content" type="textarea" :rows="10" placeholder="违禁词A&#10;违禁词B&#10;违禁词C" />
      <div v-if="importResult" class="import-result">
        共 {{ importResult.total }} 条，新增 {{ importResult.imported }}，跳过 {{ importResult.skipped }}
        <span v-if="importResult.errors?.length">；异常：{{ importResult.errors.join('；') }}</span>
      </div>
      <template #footer>
        <el-button @click="importVisible = false; importResult = null">关闭</el-button>
        <el-button type="primary" :loading="saving" @click="doImport">开始导入</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="testVisible" title="敏感词测试工具" width="520px">
      <p class="hint">输入一段文本，检测会命中哪个敏感词；不会保存或发布这段文本。</p>
      <el-input v-model="testText" type="textarea" :rows="5" placeholder="粘贴商品标题/描述/聊天内容" />
      <el-button type="primary" plain style="margin-top: 10px" @click="doTest">检测</el-button>
      <el-alert
        v-if="testResult"
        style="margin-top: 12px"
        :type="testResult.matched ? 'error' : 'success'"
        :title="testResult.matched ? `命中敏感词：${testResult.hit}` : '未命中任何敏感词'"
        :description="testResult.matched && testResult.word ? `分类：${categoryLabel(testResult.word.category)}` : ''"
        :closable="false"
      />
    </el-dialog>
  </div>
</template>

<style scoped>
.page { padding: 20px 24px 40px; }
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 14px; }
.head h2 { margin: 0 0 6px; font-size: 22px; }
.hint { margin: 0; color: var(--mm-text-3); font-size: 13px; line-height: 1.7; }
.actions { display: flex; gap: 8px; flex-shrink: 0; }
.filters { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; margin-bottom: 12px; }
.total { margin-left: auto; color: var(--mm-text-3); font-size: 13px; }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; }
.import-result { margin-top: 10px; font-size: 13px; color: var(--mm-text-secondary); }
</style>
