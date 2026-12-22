export const roleLabels = {
  BUYER: '买家',
  MERCHANT: '商家',
  SHOP_OWNER: '店铺负责人',
  SHOP_STAFF: '店铺员工',
  SUPER_ADMIN: '超级管理员',
  PLATFORM_OPERATOR: '平台运营',
  PLATFORM_FINANCE: '平台财务',
  PLATFORM_ADMIN: '平台管理员',
  OPERATOR: '运营人员',
  FINANCE: '财务人员',
  CS: '客服人员'
}

export const provinceLabels = {
  GUANGDONG: '广东',
  ZHEJIANG: '浙江',
  JIANGSU: '江苏',
  SHANGHAI: '上海',
  BEIJING: '北京',
  SICHUAN: '四川',
  HUBEI: '湖北',
  HUNAN: '湖南',
  FUJIAN: '福建',
  JIANGXI: '江西',
  OTHER: '其他地区'
}

export const actionLabels = {
  USER_STATUS_UPDATE: '修改用户状态',
  USER_ROLE_ASSIGN: '分配平台角色',
  ROLE_PERMISSION_UPDATE: '修改角色权限',
  MERCHANT_APPROVE: '审核通过商家',
  MERCHANT_REJECT: '驳回商家申请',
  SHOP_APPROVE: '审核通过店铺',
  SHOP_REJECT: '驳回店铺',
  SHOP_STATUS_UPDATE: '修改店铺状态',
  PRODUCT_APPROVE: '审核通过商品',
  PRODUCT_REJECT: '驳回商品',
  PRODUCT_OFF_SALE: '商品下架',
  FREIGHT_TEMPLATE_CREATE: '新建运费模板',
  FREIGHT_TEMPLATE_UPDATE: '修改运费模板',
  FREIGHT_TEMPLATE_DISABLE: '停用运费模板',
  WALLET_RECHARGE_APPROVE: '通过充值审核',
  WALLET_RECHARGE_REJECT: '驳回充值审核',
  AFTERSALE_PLATFORM_RESOLVE: '平台介入处理售后',
  RECHARGE_APPROVE: '通过充值审核',
  RECHARGE_REJECT: '驳回充值审核',
  WALLET_ADJUST: '人工调整喵币',
  USER_PASSWORD_RESET: '重置用户密码',
  ORDER_STATUS_UPDATE: '修改订单状态',
  ORDER_FORCE_REFUND: '订单强制退款'
}

export const resourceLabels = {
  USER: '用户',
  ROLE: '角色',
  MERCHANT: '商家',
  SHOP: '店铺',
  PRODUCT: '商品',
  FREIGHT_TEMPLATE: '运费模板',
  RECHARGE_ORDER: '充值单',
  AFTERSALE: '售后单',
  RECHARGE: '充值单',
  ORDER: '订单'
}

export function roleLabel (code) {
  return roleLabels[code] || code
}

export function formatTime (value) {
  if (!value) return '-'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return String(value).replace('T', ' ').slice(0, 19)
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}