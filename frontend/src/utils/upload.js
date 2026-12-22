import { fileApi } from '../api'

export function extractUploadUrl(res) {
  const u = typeof res === 'string' ? res : (res?.url || res?.data?.url || res?.path || '')
  return typeof u === 'string' ? u.trim() : ''
}

export function validateImageFile(file, maxMb = 5) {
  if (!file) throw new Error('请选择图片文件')
  if (!String(file.type || '').startsWith('image/')) throw new Error('仅支持 JPG / PNG / WEBP 等图片格式')
  if (file.size > maxMb * 1024 * 1024) throw new Error(`图片不能超过 ${maxMb}MB`)
  return true
}

export async function uploadImageFile(file, options = {}) {
  validateImageFile(file, options.maxMb || 5)
  const res = await fileApi.uploadImage(file)
  const url = extractUploadUrl(res)
  if (!url || url.includes('[object')) throw new Error('图片上传返回异常，请重新上传')
  return url
}
