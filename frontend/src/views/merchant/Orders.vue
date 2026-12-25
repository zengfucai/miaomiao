<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ArrowLeft, Search, Van, Box, Download, Printer } from '@element-plus/icons-vue'
import { fulfillmentApi } from '../../api'

const props = defineProps({ id: { type: String, required: true } })
const shopId = computed(() => Number(props.id))
const router = useRouter()

const loading = ref(true)
const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(6)
const status = ref('')
const keyword = ref('')

const tabs = [
  { label: '全部订单', value: '' },
  { label: '待发货', value: 'PAID' },
  { label: '已发货', value: 'SHIPPED' },
  { label: '已完成', value: 'COMPLETED' },
  { label: '已退款', value: 'REFUNDED' }
]

const statusMeta = {
  PENDING_PAYMENT: { text: '待支付', type: 'info' },
  PAID: { text: '待发货', type: 'warning' },
  SHIPPED: { text: '已发货', type: 'primary' },
  COMPLETED: { text: '已完成', type: 'success' },
  REFUNDED: { text: '已退款', type: 'danger' },
  CANCELLED: { text: '已取消', type: 'info' }
}

const shipDialog = ref(false)
const shipSub = ref(null)
const shipping = ref(false)
const shipForm = reactive({ carrier: localStorage.getItem('mm:lastCarrier') || '顺丰速运', trackingNo: '', remark: '', items: [] })
const batchDialog = ref(false)
const batchSubs = ref([])
const batchShipping = ref(false)

const carriers = ['顺丰速运', '中通快递', '圆通速递', '韵达快递', '申通快递', '邮政EMS', '京东物流']

function specText (spec) {
  if (!spec || typeof spec !== 'object') return ''
  return Object.entries(spec).map(([k, v]) => `${k}：${v}`).join(' / ')
}

async function load () {
  loading.value = true
  try {
    const res = await fulfillmentApi.subOrders(shopId.value, {
      status: status.value || undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value
    })
    list.value = res.list || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function changeTab (val) {
  status.value = val
  page.value = 1
  load()
}

function doSearch () {
  page.value = 1
  load()
}

function detectCarrier (no) {
  const n = String(no || '').trim().toUpperCase()
  const map = [
    [/^SF/, '顺丰速运'], [/^ZTO/, '中通快递'], [/^YT/, '圆通速递'], [/^YD/, '韵达快递'],
    [/^STO/, '申通快递'], [/^EMS/, '邮政EMS'], [/^JD/, '京东物流']
  ]
  const hit = map.find(([re]) => re.test(n))
  if (hit) shipForm.carrier = hit[1]
}

watch(() => shipForm.trackingNo, (v) => { if (v) detectCarrier(v) })

function openShip (sub) {
  shipSub.value = sub
  shipForm.carrier = localStorage.getItem('mm:lastCarrier') || '顺丰速运'
  shipForm.trackingNo = ''
  shipForm.remark = ''
  shipForm.items = sub.items
    .filter((it) => it.productType === 'PHYSICAL' && it.remainingShippable > 0)
    .map((it) => ({ orderItemId: it.id, spuName: it.spuName, spec: it.spec, remainingShippable: it.remainingShippable, quantity: it.remainingShippable }))
  shipDialog.value = true
}

async function submitShip () {
  if (!shipForm.carrier.trim()) return ElMessage.warning('请填写物流公司')
  if (shipForm.trackingNo.trim().length < 4) return ElMessage.warning('请填写至少 4 位物流单号')
  const items = shipForm.items.filter((it) => Number(it.quantity) > 0)
  if (!items.length) return ElMessage.warning('请至少填写一件商品的发货数量')
  for (const it of items) {
    if (Number(it.quantity) > it.remainingShippable) return ElMessage.warning(`「${it.spuName}」最多可发 ${it.remainingShippable} 件`)
  }
  shipping.value = true
  try {
    await fulfillmentApi.ship(shopId.value, shipSub.value.id, {
      carrier: shipForm.carrier.trim(),
      trackingNo: shipForm.trackingNo.trim(),
      remark: shipForm.remark.trim() || undefined,
      items: items.map((it) => ({ orderItemId: it.orderItemId, quantity: Number(it.quantity) }))
    })
    localStorage.setItem('mm:lastCarrier', shipForm.carrier.trim())
    ElMessage.success('发货成功，物流轨迹已生成')
    shipDialog.value = false
    await load()
  } finally {
    shipping.value = false
  }
}

function openBatch () {
  batchSubs.value = list.value.filter((s) => s.canShip).map((s) => ({ ...s, trackingNo: '', checked: true }))
  if (!batchSubs.value.length) return ElMessage.warning('当前页没有待发货订单')
  batchDialog.value = true
}

async function submitBatch () {
  const rows = batchSubs.value.filter((s) => s.checked)
  if (!rows.length) return ElMessage.warning('请选择要发货的订单')
  for (const r of rows) {
    if (!r.trackingNo || r.trackingNo.trim().length < 4) return ElMessage.warning(`订单 ${r.subOrderNo} 请填写至少 4 位单号`)
  }
  batchShipping.value = true
  let ok = 0
  try {
    for (const r of rows) {
      const items = r.items
        .filter((it) => it.productType === 'PHYSICAL' && it.remainingShippable > 0)
        .map((it) => ({ orderItemId: it.id, quantity: it.remainingShippable }))
      await fulfillmentApi.ship(shopId.value, r.id, {
        carrier: shipForm.carrier || '顺丰速运',
        trackingNo: r.trackingNo.trim(),
        items
      })
      ok++
    }
    ElMessage.success(`批量发货成功 ${ok} 单`)
    batchDialog.value = false
    await load()
  } finally {
    batchShipping.value = false
  }
}

function exportOrders () {
  if (!list.value.length) { ElMessage.warning('当前列表暂无可导出的订单'); return }
  const head = ['子订单号', '订单状态', '收件人', '手机号', '收货地址', '商品', '实付金额', '物流公司', '物流单号', '下单时间']
  const rows = []
  for (const sub of list.value) {
    const items = (sub.items || []).map((it) => `${it.spuName}×${it.quantity}`).join(' / ')
    const delivery = (sub.deliveries || [])[0] || {}
    rows.push([sub.subOrderNo, sub.status, sub.receiver?.name || '', sub.receiver?.phone || '',
      sub.receiver?.fullAddress || '', items, sub.payableAmount ?? sub.totalAmount ?? '',
      delivery.carrier || '', delivery.trackingNo || '', sub.createdAt || ''])
  }
  const csv = '\ufeff' + [head, ...rows]
    .map((r) => r.map((v) => `"${String(v ?? '').replace(/"/g, '""')}"`).join(','))
    .join('\r\n')
  const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = `店铺${shopId.value}-订单-${new Date().toISOString().slice(0, 10)}.csv`
  a.click()
  URL.revokeObjectURL(a.href)
  ElMessage.success('订单已导出为 CSV')
}

function printWaybill (sub) {
  const delivery = (sub.deliveries || [])[0] || {}
  const items = (sub.items || []).map((it) => `${it.spuName} × ${it.quantity}`).join('<br>')
  const html = `<!doctype html><html><head><meta charset="utf-8"><title>电子面单 ${sub.subOrderNo}</title>
  <style>body{font-family:Arial,"Microsoft YaHei";padding:24px;max-width:420px}h2{font-size:18px;margin:0 0 12px}
  .row{margin:6px 0;font-size:13px}.label{color:#666}.big{font-size:22px;font-weight:700;letter-spacing:1px}
  hr{border:none;border-top:1px dashed #999;margin:12px 0}</style></head><body>
  <h2>喵喵购物 · 电子面单</h2>
  <div class="row"><span class="label">物流公司：</span>${delivery.carrier || '待填写'}</div>
  <div class="row"><span class="label">物流单号：</span><span class="big">${delivery.trackingNo || '待填写'}</span></div>
  <hr>
  <div class="row"><span class="label">收件人：</span>${sub.receiver?.name || ''} ${sub.receiver?.phone || ''}</div>
  <div class="row"><span class="label">地址：</span>${sub.receiver?.fullAddress || ''}</div>
  <hr>
  <div class="row"><span class="label">商品：</span><br>${items}</div>
  <div class="row"><span class="label">子订单：</span>${sub.subOrderNo}</div>
  </body></html>`
  const win = window.open('', '_blank', 'width=520,height=720')
  if (!win) { ElMessage.warning('浏览器拦截了打印窗口，请允许弹窗后重试'); return }
  win.document.write(html)
  win.document.close()
  win.focus()
  setTimeout(() => win.print(), 300)
}

watch(page, load)
onMounted(load)
</script>

<template>
  <div class="mm-page fulfill-page">
    <div class="page-head">
      <div>
        <el-button text :icon="ArrowLeft" @click="router.push(`/merchant/shops/${shopId}`)">返回店铺管理</el-button>
        <h1 class="page-title" style="margin-top: 6px"> 订单履约</h1>
        <el-button type="success" plain style="margin-top: 8px" @click="openBatch">批量发货</el-button>
        <div class="mm-muted">按店铺查看子订单，支持一单多包裹、分批发货并自动生成物流轨迹</div>
      </div>
      <div class="head-actions">
        <el-button @click="router.push(`/merchant/shops/${shopId}/aftersales`)">售后处理</el-button>
        <el-button :icon="Download" @click="exportOrders">导出订单</el-button>
        <el-input v-model="keyword" placeholder="搜索子订单号/收货人/商品" clearable style="width: 240px" @keyup.enter="doSearch" @clear="doSearch">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button type="primary" @click="doSearch">搜索</el-button>
      </div>
    </div>

    <div class="mm-card tab-card">
      <div class="status-tabs">
        <button
          v-for="t in tabs"
          :key="t.value"
          class="status-tab"
          :class="{ active: status === t.value }"
          @click="changeTab(t.value)"
        >{{ t.label }}</button>
      </div>
    </div>

    <div v-if="loading" class="mm-card" style="min-height: 220px" v-loading="true"></div>

    <div v-else-if="!list.length" class="mm-card empty-box">
      <div class="empty-emoji"></div>
      <div class="empty-title">暂无订单</div>
      <div class="mm-muted">有新订单时会出现在这里，记得及时发货哦</div>
    </div>

    <template v-else>
      <div v-for="sub in list" :key="sub.id" class="mm-card sub-card">
        <div class="sub-top">
          <div>
            <div class="sub-no">
              子订单号 <b>{{ sub.subOrderNo }}</b>
              <span class="mm-muted">总单 {{ sub.orderNo }}</span>
            </div>
            <div class="sub-time">{{ sub.createdAt?.replace('T', ' ') }}</div>
          </div>
          <div class="sub-top-right">
            <el-tag :type="statusMeta[sub.status]?.type || 'info'" effect="light" round>{{ statusMeta[sub.status]?.text || sub.statusText }}</el-tag>
            <el-button
              v-if="sub.canShip"
              type="primary"
              round
              :icon="Van"
              @click="openShip(sub)"
            >{{ sub.deliveries?.length ? '继续发货' : '发货' }}</el-button>
            <el-button
              v-if="sub.deliveries?.length"
              size="small"
              plain
              :icon="Printer"
              @click="printWaybill(sub)"
            >打印面单</el-button>
          </div>
        </div>

        <div class="receiver-bar">
          <div class="receiver-main">
            <span class="r-name"> {{ sub.receiver.name }}</span>
            <span class="mm-muted">{{ sub.receiver.phone }}</span>
            <el-tag v-if="sub.receiverMasked && sub.status === 'PENDING_PAYMENT'" size="small" type="info" effect="plain">待支付 · 收货信息已脱敏</el-tag>
          </div>
          <div class="r-addr"> {{ sub.receiver.fullAddress }}</div>
          <div v-if="sub.buyerRemark" class="buyer-remark"> 买家留言：{{ sub.buyerRemark }}</div>
        </div>

        <div class="items-box">
          <div v-for="it in sub.items" :key="it.id" class="item-row">
            <div class="item-img">
              <img v-if="it.imageUrl" :src="resolveFileUrl(it.imageUrl)" :alt="it.spuName" />
              <span v-else>🐱</span>
            </div>
            <div class="item-main">
              <div class="item-name">{{ it.spuName }}</div>
              <div class="item-spec">
                <span v-if="specText(it.spec)">{{ specText(it.spec) }}</span>
                <span v-else class="mm-muted">默认规格</span>
                <span v-if="it.productType === 'VIRTUAL'" class="virtual-chip">虚拟商品</span>
              </div>
              <div class="ship-progress">
                <span>购买 {{ it.quantity }} 件</span>
                <span class="ok">已发 {{ it.shippedQuantity }} 件</span>
                <span v-if="it.refundedQuantity > 0" class="danger">已退 {{ it.refundedQuantity }} 件</span>
                <span v-if="it.productType === 'PHYSICAL' && it.remainingShippable > 0" class="warn">待发 {{ it.remainingShippable }} 件</span>
              </div>
            </div>
            <div class="item-price">¥{{ Number(it.unitPrice).toFixed(2) }} × {{ it.quantity }}</div>
          </div>
        </div>

        <div v-if="sub.deliveries && sub.deliveries.length" class="deliveries-box">
          <div class="deliveries-title"><el-icon><Box /></el-icon> 发货包裹（{{ sub.deliveries.length }} 个）</div>
          <div v-for="(d, idx) in sub.deliveries" :key="d.id" class="delivery-item">
            <div class="delivery-head">
              <div>
                <b>包裹 {{ idx + 1 }}</b>
                <span class="carrier">{{ d.carrier }}</span>
                <code class="tracking">{{ d.trackingNo }}</code>
              </div>
              <el-tag size="small" :type="d.status === 'DELIVERED' ? 'success' : 'primary'" effect="plain">{{ d.statusText }}</el-tag>
            </div>
            <div class="delivery-goods">
              <span v-for="g in d.items" :key="g.orderItemId" class="dg-chip">{{ g.spuName }} × {{ g.quantity }}</span>
            </div>
            <div v-if="d.remark" class="mm-muted" style="font-size: 12px">备注：{{ d.remark }}</div>
            <div class="traces">
              <div v-for="(t, i) in d.traces" :key="t.id" class="trace" :class="{ latest: i === d.traces.length - 1 }">
                <span class="trace-dot"></span>
                <span class="trace-desc">{{ t.description }}</span>
                <span class="trace-time">{{ t.traceTime?.replace('T', ' ') }}</span>
              </div>
            </div>
          </div>
        </div>

        <div class="sub-foot">
          <span>货款 ¥{{ Number(sub.goodsAmount).toFixed(2) }} · 运费 ¥{{ Number(sub.freightAmount).toFixed(2) }}</span>
          <span>实付 <b>¥{{ Number(sub.payableAmount).toFixed(2) }}</b></span>
          <span v-if="Number(sub.refundedAmount) > 0" class="danger">已退款 ¥{{ Number(sub.refundedAmount).toFixed(2) }}</span>
        </div>
      </div>

      <div class="pager">
        <el-pagination
          v-model:current-page="page"
          :page-size="size"
          :total="total"
          layout="prev, pager, next, total"
          background
        />
      </div>
    </template>

    <el-dialog v-model="batchDialog" title="批量发货（多单同一物流）" width="760px" append-to-body>
      <div class="form-row">
        <el-form-item label="物流公司" required style="flex: 1">
          <el-select v-model="shipForm.carrier" filterable allow-create default-first-option style="width: 100%">
            <el-option v-for="c in carriers" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
      </div>
      <el-table :data="batchSubs" size="small" border>
        <el-table-column width="50">
          <template #default="{ row }"><el-checkbox v-model="row.checked" /></template>
        </el-table-column>
        <el-table-column prop="subOrderNo" label="子订单" width="160" />
        <el-table-column prop="receiverName" label="收件人" width="100" />
        <el-table-column prop="receiverAddress" label="地址" min-width="220" show-overflow-tooltip />
        <el-table-column label="物流单号" width="200">
          <template #default="{ row }"><el-input v-model="row.trackingNo" size="small" placeholder="填写单号" @input="detectCarrier" /></template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="batchDialog = false">取消</el-button>
        <el-button type="primary" :loading="batchShipping" @click="submitBatch">批量确认发货</el-button>
      </template>
    </el-dialog>

    <!-- 发货弹窗 -->
    <el-dialog v-model="shipDialog" :title="` 发货 · ${shipSub?.subOrderNo || ''}`" width="600px" append-to-body>
      <div v-if="shipSub?.receiver" class="ship-receiver">
        <div class="ship-receiver-main">
          <b>{{ shipSub.receiver.name }}</b>
          <span>{{ shipSub.receiver.phone }}</span>
        </div>
        <div class="ship-receiver-addr">{{ shipSub.receiver.fullAddress }}</div>
        <div class="ship-receiver-tip">修改地址后请以这里显示的收货信息为准，打印面单同步使用该地址</div>
      </div>
      <el-form label-position="top">
        <div class="form-row">
          <el-form-item label="物流公司" required style="flex: 1">
            <el-select v-model="shipForm.carrier" filterable allow-create default-first-option placeholder="选择或输入物流公司" style="width: 100%">
              <el-option v-for="c in carriers" :key="c" :label="c" :value="c" />
            </el-select>
          </el-form-item>
          <el-form-item label="物流单号" required style="flex: 1.2">
            <el-input v-model="shipForm.trackingNo" maxlength="80" placeholder="例如 SF1234567890" />
          </el-form-item>
        </div>
        <el-form-item label="本次发出商品及数量（可分批多次发货）" required>
          <div class="ship-items">
            <div v-for="it in shipForm.items" :key="it.orderItemId" class="ship-item">
              <div class="ship-item-info">
                <div class="si-name">{{ it.spuName }}</div>
                <div class="mm-muted" style="font-size: 12px">{{ specText(it.spec) || '默认规格' }} · 待发 {{ it.remainingShippable }} 件</div>
              </div>
              <el-input-number v-model="it.quantity" :min="0" :max="it.remainingShippable" size="small" />
              <span class="mm-muted">件</span>
            </div>
          </div>
        </el-form-item>
        <el-form-item label="发货备注（选填）">
          <el-input v-model="shipForm.remark" maxlength="200" placeholder="如：分两件包裹发出、易碎品轻放等" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shipDialog = false">取消</el-button>
        <el-button type="primary" :loading="shipping" @click="submitShip">确认发货</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head { display: flex; justify-content: space-between; align-items: flex-end; gap: 14px; flex-wrap: wrap; margin-bottom: 14px; }
.head-actions { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
.tab-card { padding: 8px 14px; margin-bottom: 14px; }
.status-tabs { display: flex; gap: 6px; flex-wrap: wrap; }
.status-tab { border: none; background: transparent; padding: 8px 16px; border-radius: 999px; cursor: pointer; font-size: 14px; color: var(--mm-text-secondary); transition: all .15s; }
.status-tab:hover { color: var(--mm-primary); background: var(--mm-primary-soft); }
.status-tab.active { background: var(--mm-gradient-primary); color: #fff; font-weight: 600; box-shadow: 0 3px 8px rgba(var(--mm-color-primary-rgb), 0.22); }
.sub-card { margin-bottom: 14px; padding: 18px; }
.sub-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.sub-no { font-size: 14px; }
.sub-no span { margin-left: 10px; font-size: 12px; }
.sub-time { font-size: 12px; color: var(--mm-text-secondary); margin-top: 4px; }
.sub-top-right { display: flex; align-items: center; gap: 10px; }
.ship-receiver { margin-bottom: 14px; padding: 10px 12px; border: 1px solid var(--mm-border); border-radius: var(--mm-radius-md); background: var(--mm-bg-page); font-size: 13px; }
.ship-receiver-main { display: flex; gap: 10px; align-items: center; }
.ship-receiver-addr { margin-top: 4px; color: var(--mm-text-secondary); }
.ship-receiver-tip { margin-top: 4px; font-size: 12px; color: var(--mm-text-3); }
.receiver-bar { margin-top: 12px; padding: 10px 14px; background: var(--mm-bg-page); border-radius: var(--mm-radius-md); font-size: 13px; display: flex; flex-direction: column; gap: 4px; }
.receiver-main { display: flex; gap: 10px; align-items: center; }
.r-name { font-weight: 600; }
.r-addr { color: var(--mm-text-secondary); }
.buyer-remark { color: #b26a00; }
.items-box { margin-top: 12px; border: 1px solid var(--mm-border); border-radius: var(--mm-radius-md); overflow: hidden; }
.item-row { display: flex; align-items: center; gap: 12px; padding: 10px 12px; border-bottom: 1px solid var(--mm-border); }
.item-row:last-child { border-bottom: none; }
.item-img { width: 52px; height: 52px; border-radius: var(--mm-radius-sm); background: var(--mm-bg-page); display: flex; align-items: center; justify-content: center; overflow: hidden; flex-shrink: 0; font-size: 22px; }
.item-img img { width: 100%; height: 100%; object-fit: cover; }
.item-main { flex: 1; min-width: 0; }
.item-name { font-weight: 600; font-size: 14px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.item-spec { font-size: 12px; color: var(--mm-text-secondary); margin-top: 2px; }
.virtual-chip { margin-left: 6px; background: #eef4ff; color: #3b6fd8; padding: 1px 6px; border-radius: 4px; font-size: 11px; }
.ship-progress { margin-top: 5px; display: flex; gap: 10px; flex-wrap: wrap; font-size: 12px; color: var(--mm-text-secondary); }
.ship-progress .ok { color: #2c9c62; }
.ship-progress .warn { color: #d18b00; }
.ship-progress .danger, .danger { color: #d94b4b; }
.item-price { font-size: 13px; color: var(--mm-text-secondary); white-space: nowrap; }
.deliveries-box { margin-top: 12px; background: var(--mm-color-success-soft); border: 1px solid transparent; border-radius: var(--mm-radius-md); padding: 12px 14px; }
.deliveries-title { font-weight: 600; font-size: 13px; display: flex; align-items: center; gap: 6px; margin-bottom: 8px; }
.delivery-item { background: #fff; border-radius: 8px; padding: 10px 12px; margin-top: 8px; border: 1px solid #edf3ef; }
.delivery-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 13px; }
.delivery-head .carrier { margin-left: 8px; font-weight: 600; }
.delivery-head .tracking { margin-left: 6px; background: #f2f3f5; padding: 1px 6px; border-radius: 4px; font-size: 12px; }
.delivery-goods { margin-top: 6px; display: flex; gap: 6px; flex-wrap: wrap; }
.dg-chip { font-size: 12px; background: #f5f7fa; padding: 2px 8px; border-radius: 999px; color: var(--mm-text-secondary); }
.traces { margin-top: 8px; border-left: 2px solid #e3f0e9; margin-left: 4px; padding-left: 12px; display: flex; flex-direction: column; gap: 6px; }
.trace { display: flex; gap: 8px; align-items: baseline; font-size: 12px; color: var(--mm-text-secondary); flex-wrap: wrap; }
.trace-dot { width: 7px; height: 7px; border-radius: 50%; background: #c9d3ce; margin-left: -17px; flex-shrink: 0; }
.trace.latest { color: #1f8a55; font-weight: 600; }
.trace.latest .trace-dot { background: #1f8a55; }
.trace-time { margin-left: auto; opacity: .8; }
.sub-foot { margin-top: 12px; display: flex; gap: 16px; justify-content: flex-end; flex-wrap: wrap; font-size: 13px; color: var(--mm-text-secondary); }
.sub-foot b { color: var(--mm-text); font-size: 15px; }
.empty-box { text-align: center; padding: 48px 20px; }
.empty-emoji { font-size: 44px; }
.empty-title { font-size: 16px; font-weight: 600; margin: 8px 0 4px; }
.pager { display: flex; justify-content: center; margin-top: 16px; }
.form-row { display: flex; gap: 12px; flex-wrap: wrap; }
.ship-items { width: 100%; border: 1px solid var(--mm-border); border-radius: 10px; padding: 8px 12px; }
.ship-item { display: flex; align-items: center; gap: 10px; padding: 8px 0; border-bottom: 1px dashed var(--mm-border); }
.ship-item:last-child { border-bottom: none; }
.ship-item-info { flex: 1; min-width: 0; }
.si-name { font-size: 14px; font-weight: 600; }
@media (max-width: 768px) {
  .head-actions { width: 100%; }
  .head-actions .el-input { flex: 1; width: auto !important; }
  .sub-card { padding: 14px; }
  .item-price { font-size: 12px; }
  .trace-time { margin-left: 0; width: 100%; padding-left: 15px; }
}
</style>
