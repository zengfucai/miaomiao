<script setup>
import { computed } from 'vue'

const statusMap = {
  ACTIVE: ['success', '正常'],
  NORMAL: ['success', '正常'],
  APPROVED: ['success', '已通过'],
  COMPLETED: ['success', '已完成'],
  DELIVERED: ['success', '已签收'],
  PAID: ['primary', '已支付'],
  SHIPPED: ['info', '已发货'],
  PENDING: ['warning', '待处理'],
  PENDING_PAYMENT: ['warning', '待支付'],
  PENDING_TRANSFER: ['warning', '待转账'],
  PENDING_REVIEW: ['warning', '待审核'],
  WAITING_REVIEW: ['warning', '待审核'],
  WAITING: ['warning', '待处理'],
  PROCESSING: ['info', '处理中'],
  OPEN: ['success', '营业中'],
  DISABLED: ['danger', '已禁用'],
  BANNED: ['danger', '已禁用'],
  REJECTED: ['danger', '已驳回'],
  CLOSED: ['neutral', '已关闭'],
  CANCELLED: ['neutral', '已取消'],
  REFUNDED: ['info', '已退款'],
  OFF_SALE: ['neutral', '已下架'],
  SOLD_OUT: ['neutral', '已售罄'],
  DRAFT: ['neutral', '草稿'],
  BUYER: ['neutral', '买家'],
  MERCHANT: ['primary', '商家'],
  SUPER_ADMIN: ['danger', '超级管理员'],
  PLATFORM_OPERATOR: ['info', '平台运营'],
  PLATFORM_FINANCE: ['info', '平台财务']
}

const props = defineProps({
  value: { type: [String, Number], default: '' },
  label: { type: String, default: '' },
  tone: { type: String, default: '' },
  dot: { type: Boolean, default: true }
})

const mapped = computed(() => statusMap[String(props.value || '').toUpperCase()] || ['neutral', String(props.value || '')])
const text = computed(() => props.label || mapped.value[1])
const kind = computed(() => props.tone || mapped.value[0])
</script>

<template>
  <span class="mm-status" :class="`mm-status--${kind}`">
    <i v-if="dot" class="mm-status__dot" aria-hidden="true"></i>
    <span>{{ text }}</span>
  </span>
</template>

<style scoped>
.mm-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-height: 24px;
  padding: 2px 9px;
  border-radius: var(--mm-radius-pill);
  font-size: 12px;
  font-weight: 600;
  line-height: 1.4;
  white-space: nowrap;
  border: 1px solid transparent;
}
.mm-status__dot { width: 6px; height: 6px; border-radius: 50%; background: currentColor; flex-shrink: 0; }
.mm-status--success { color: #0f7b55; background: #eaf5ef; border-color: #cde8da; }
.mm-status--warning { color: #9a5b00; background: #fff4df; border-color: #ffe1ae; }
.mm-status--danger { color: #b42318; background: #fdecea; border-color: #f7c7c2; }
.mm-status--info { color: #1d4ed8; background: #edf3ff; border-color: #cddcfb; }
.mm-status--primary { color: #b43d00; background: #fff0e6; border-color: #ffd3ba; }
.mm-status--neutral { color: #555; background: #f2f2f2; border-color: #e3e3e3; }
</style>
