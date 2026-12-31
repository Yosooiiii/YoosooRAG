import html2canvas from 'html2canvas'
import { jsPDF } from 'jspdf'

export interface PdfExportOptions {
  filename: string
  orientation?: 'portrait' | 'landscape'
}

/**
 * 所见即所得高清晰度 A4 PDF 直接导出引擎
 * - 克隆目标纸张节点到离屏 1:1 容器（不受画布自适应缩放影响）
 * - 自动剥离设计态工具条、选中框与分页辅助虚线
 * - 强制纯黑 #000000 文字与 2x Retina 清晰度渲染，完整保留中文字体、表格、下划线、红章与手写签名
 * - 按 A4 标准尺寸自动分页并直接触发 .pdf 文件下载
 */
export async function exportPaperToPdf(sourceEl: HTMLElement, options: PdfExportOptions): Promise<void> {
  const orientation = options.orientation === 'landscape' ? 'landscape' : 'portrait'
  const paperWidthPx = orientation === 'landscape' ? 1080 : 794

  const host = document.createElement('div')
  host.style.cssText = `position:fixed;left:-10000px;top:0;width:${paperWidthPx}px;background:#ffffff;z-index:-1;`

  const clone = sourceEl.cloneNode(true) as HTMLElement
  clone.style.transform = 'none'
  clone.style.boxShadow = 'none'
  clone.style.width = `${paperWidthPx}px`
  clone.style.minWidth = `${paperWidthPx}px`
  clone.style.minHeight = 'auto'
  clone.style.color = '#000000'
  clone.style.background = '#ffffff'

  // 移除所有设计态辅助元素（块工具条、分页虚线、空态提示等）
  clone.querySelectorAll('.cs-block-toolbar, .cs-page-guide, .cs-empty-paper, .comp-blk-bar, .comp-canvas-banner').forEach((n) => n.remove())
  // 清除设计态选中边框与底色
  clone.querySelectorAll<HTMLElement>('.cs-block-wrap, .comp-blk-wrap').forEach((n) => {
    n.classList.remove('is-selected', 'is-design', 'is-drag-over', 'is-straddling')
    if (!n.classList.contains('border-solid') && !n.classList.contains('border-dashed') && !n.classList.contains('border-left')) {
      n.style.borderColor = 'transparent'
    }
    if (!n.style.backgroundColor || n.style.backgroundColor.includes('rgba(239, 246, 255')) {
      n.style.backgroundColor = 'transparent'
    }
  })

  host.appendChild(clone)
  document.body.appendChild(host)

  try {
    const canvas = await html2canvas(clone, {
      scale: 2,
      useCORS: true,
      allowTaint: true,
      backgroundColor: '#ffffff',
      width: paperWidthPx,
      windowWidth: paperWidthPx
    })

    const pdf = new jsPDF({
      orientation,
      unit: 'mm',
      format: 'a4',
      compress: true
    })

    const pageWidthMm = pdf.internal.pageSize.getWidth()
    const pageHeightMm = pdf.internal.pageSize.getHeight()
    const imgWidthMm = pageWidthMm
    const imgHeightMm = (canvas.height * imgWidthMm) / canvas.width

    const pageCanvasHeightPx = Math.floor((canvas.width * pageHeightMm) / pageWidthMm)
    const totalPages = Math.max(1, Math.ceil(canvas.height / pageCanvasHeightPx))

    for (let page = 0; page < totalPages; page++) {
      if (page > 0) {
        pdf.addPage('a4', orientation)
      }
      const sliceY = page * pageCanvasHeightPx
      const sliceHeight = Math.min(pageCanvasHeightPx, canvas.height - sliceY)

      const pageCanvas = document.createElement('canvas')
      pageCanvas.width = canvas.width
      pageCanvas.height = sliceHeight
      const ctx = pageCanvas.getContext('2d')
      if (ctx) {
        ctx.fillStyle = '#ffffff'
        ctx.fillRect(0, 0, pageCanvas.width, pageCanvas.height)
        ctx.drawImage(canvas, 0, sliceY, canvas.width, sliceHeight, 0, 0, canvas.width, sliceHeight)
      }
      const pageImgData = pageCanvas.toDataURL('image/jpeg', 0.96)
      const sliceHeightMm = (sliceHeight * imgWidthMm) / canvas.width
      pdf.addImage(pageImgData, 'JPEG', 0, 0, imgWidthMm, Math.min(sliceHeightMm, imgHeightMm))
    }

    const safeName = (options.filename || 'contract').replace(/[\\/:*?"<>|]/g, '_')
    pdf.save(`${safeName}.pdf`)
  } finally {
    document.body.removeChild(host)
  }
}
