<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { addressApi } from '../api'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  address: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue', 'saved'])

const provinces = [
  { name: '广东省', code: 'GUANGDONG' },
  { name: '广西壮族自治区', code: 'GUANGXI' },
  { name: '浙江省', code: 'ZHEJIANG' },
  { name: '江苏省', code: 'JIANGSU' },
  { name: '上海市', code: 'SHANGHAI' },
  { name: '北京市', code: 'BEIJING' },
  { name: '其他地区', code: 'OTHER' }
]

const formRef = ref()
const saving = ref(false)
const form = reactive({
  receiverName: '',
  phone: '',
  provinceCode: 'GUANGDONG',
  city: '',
  district: '',
  detail: '',
  isDefault: false
})

const isEdit = computed(() => !!props.address?.id)
const title = computed(() => (isEdit.value ? '编辑收货地址' : '新增收货地址'))

const rules = {
  receiverName: [{ required: true, message: '请填写收货人姓名', trigger: 'blur' }, { min: 2, max: 40, message: '2~40 个字符', trigger: 'blur' }],
  phone: [{ required: true, message: '请填写手机号', trigger: 'blur' }, { pattern: /^1[3-9]\d{9}$/, message: '请填写正确的 11 位手机号', trigger: 'blur' }],
  provinceCode: [{ required: true, message: '请选择省份', trigger: 'change' }],
  city: [{ required: true, message: '请填写城市', trigger: 'blur' }],
  detail: [{ required: true, message: '请填写详细地址', trigger: 'blur' }, { min: 5, max: 200, message: '详细地址需为 5~200 个字符', trigger: 'blur' }]
}

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    const a = props.address
    form.receiverName = a?.receiverName || ''
    form.phone = a?.phone || ''
    form.provinceCode = a?.provinceCode || 'GUANGDONG'
    form.city = a?.city || ''
    form.district = a?.district || ''
    form.detail = a?.detail || ''
    form.isDefault = !!a?.isDefault
    setTimeout(() => formRef.value?.clearValidate(), 0)
  }
)

function close () {
  emit('update:modelValue', false)
}

async function submit () {
  if (saving.value) return
  await formRef.value.validate()
  const province = provinces.find((p) => p.code === form.provinceCode)?.name || '其他地区'
  const payload = {
    receiverName: form.receiverName.trim(),
    phone: form.phone.trim(),
    provinceCode: form.provinceCode,
    province,
    city: form.city.trim(),
    district: form.district.trim(),
    detail: form.detail.trim(),
    isDefault: form.isDefault
  }
  saving.value = true
  try {
    const saved = isEdit.value
      ? await addressApi.update(props.address.id, payload)
      : await addressApi.create(payload)
    ElMessage.success(isEdit.value ? '地址已更新' : '地址已添加')
    emit('saved', saved)
    emit('update:modelValue', false)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog :model-value="modelValue" :title="title" width="520px" append-to-body @close="close">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="84px">
      <el-form-item label="收货人" prop="receiverName">
        <el-input v-model="form.receiverName" maxlength="40" placeholder="请输入收货人姓名" />
      </el-form-item>
      <el-form-item label="手机号" prop="phone">
        <el-input v-model="form.phone" maxlength="11" placeholder="请输入 11 位手机号" />
      </el-form-item>
      <el-form-item label="所在地区" prop="provinceCode">
        <el-select v-model="form.provinceCode" style="width: 100%">
          <el-option v-for="p in provinces" :key="p.code" :label="p.name" :value="p.code" />
        </el-select>
      </el-form-item>
      <el-form-item label="城市" prop="city">
        <div class="city-row">
          <el-input v-model="form.city" maxlength="40" placeholder="如：惠州市" />
          <el-input v-model="form.district" maxlength="40" placeholder="区/县（选填）" />
        </div>
      </el-form-item>
      <el-form-item label="详细地址" prop="detail">
        <el-input v-model="form.detail" type="textarea" :rows="3" maxlength="200" show-word-limit
                  placeholder="街道、门牌号、小区、楼栋等" />
      </el-form-item>
      <el-form-item label="默认地址">
        <el-switch v-model="form.isDefault" />
        <span class="mm-muted" style="margin-left: 10px">结算时优先选中该地址</span>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">保存地址</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.city-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  width: 100%;
}

.city-row .el-input {
  flex: 1 1 130px;
  min-width: 0;
}
</style>