/**
 * 上传前图片压缩：限制最长边 1600px，输出 WebP（不支持时回退 JPEG），
 * 在不明显损失清晰度的前提下减小体积；GIF 保留原始动画直接上传。
 */
const MAX_BYTES = 5 * 1024 * 1024

function loadImage (file) {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      URL.revokeObjectURL(url)
      resolve(img)
    }
    img.onerror = () => {
      URL.revokeObjectURL(url)
      reject(new Error('图片解析失败，请更换图片'))
    }
    img.src = url
  })
}

function canvasToBlob (canvas, type, quality) {
  return new Promise((resolve) => canvas.toBlob(resolve, type, quality))
}

export async function compressImage (file, { maxSize = 1600, quality = 0.85 } = {}) {
  if (!file) throw new Error('请选择图片')
  if (!/^image\/(jpeg|png|gif|webp)$/i.test(file.type || '')) {
    throw new Error('仅支持 JPG、PNG、GIF、WebP 图片')
  }
  if (file.type === 'image/gif') {
    if (file.size > MAX_BYTES) throw new Error('GIF 图片不能超过 5MB')
    return file
  }
  const img = await loadImage(file)
  const longest = Math.max(img.naturalWidth || img.width, img.naturalHeight || img.height)
  // 小图且体积不大时无需重编码
  if (file.size <= 500 * 1024 && longest <= maxSize) return file

  const scale = Math.min(1, maxSize / longest)
  const width = Math.max(1, Math.round((img.naturalWidth || img.width) * scale))
  const height = Math.max(1, Math.round((img.naturalHeight || img.height) * scale))
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  const ctx = canvas.getContext('2d')
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, width, height)
  ctx.drawImage(img, 0, 0, width, height)

  let blob = await canvasToBlob(canvas, 'image/webp', quality)
  if (!blob || blob.type !== 'image/webp') {
    blob = await canvasToBlob(canvas, 'image/jpeg', quality)
  }
  if (!blob) return file
  // 若压缩后反而更大且原图未超过 5MB，保留原图
  if (blob.size >= file.size && file.size <= MAX_BYTES) return file
  if (blob.size > MAX_BYTES) {
    const lower = await canvasToBlob(canvas, blob.type || 'image/jpeg', 0.6)
    if (lower && lower.size <= MAX_BYTES) blob = lower
  }
  if (blob.size > MAX_BYTES) throw new Error('图片过大，请压缩到 5MB 以内')
  const ext = blob.type === 'image/webp' ? 'webp' : 'jpg'
  const base = (file.name || 'image').replace(/\.[^.]+$/, '')
  return new File([blob], `${base}.${ext}`, { type: blob.type || 'image/jpeg', lastModified: Date.now() })
}