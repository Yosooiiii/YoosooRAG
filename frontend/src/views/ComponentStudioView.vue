<template>
  <div class="comp-shell">
    <!-- 顶部栏 -->
    <header class="comp-topbar">
      <div class="comp-topbar-left">
        <t-button size="small" variant="text" :title="leftCollapsed ? '展开左侧原子面板' : '收起左侧原子面板'" @click="leftCollapsed = !leftCollapsed">◧</t-button>
        <t-button size="small" theme="primary" variant="outline" @click="manageVisible = true">
          📦 组件库 ({{ components.length }})
        </t-button>
        <t-select
          v-model="selectedCompId"
          size="small"
          filterable
          style="width: 224px"
          placeholder="选择已保存组件"
          @change="onSelectComponent"
        >
          <t-option
            v-for="c in components"
            :key="c.id"
            :value="c.id"
            :label="`${c.icon || '🧩'} ${c.name}${c.isBuiltin ? ' [示例]' : ''}`"
          />
        </t-select>
        <t-button size="small" variant="outline" @click="createBlankComponent">
          <template #icon><AddIcon /></template>
          新建
        </t-button>
        <t-dropdown :options="compMoreOptions" :min-column-width="180" :max-column-width="240" @click="onCompMoreClick">
          <t-button size="small" variant="outline">更多 ▾</t-button>
        </t-dropdown>
        <t-button size="small" variant="text" :disabled="undoStack.length === 0" title="撤销 (Ctrl+Z)" @click="undo">↶</t-button>
        <t-button size="small" variant="text" :disabled="redoStack.length === 0" title="重做 (Ctrl+Y)" @click="redo">↷</t-button>
      </div>

      <div class="comp-topbar-right">
        <t-select v-model="canvasZoom" size="small" style="width: 78px">
          <t-option value="auto" label="自适应" />
          <t-option :value="0.75" label="75%" />
          <t-option :value="0.9" label="90%" />
          <t-option :value="1" label="100%" />
        </t-select>
        <t-button size="small" variant="outline" :loading="exportingPdf" @click="exportCompPdf">导出PDF</t-button>
        <t-button size="small" variant="outline" @click="router.push('/contract-studio')">
          合同画板 →
        </t-button>
        <t-popconfirm v-if="compMeta.id" content="确认删除该自定义组件？" @confirm="deleteCurrent">
          <t-button size="small" theme="danger" variant="text">删除</t-button>
        </t-popconfirm>
        <t-button size="small" theme="primary" :loading="saving" @click="saveComponent">
          <template #icon><SaveIcon /></template>
          保存{{ isDirty ? '*' : '' }}
        </t-button>
        <t-button size="small" variant="text" :title="rightCollapsed ? '展开右侧属性面板' : '收起右侧属性面板'" @click="rightCollapsed = !rightCollapsed">◨</t-button>
      </div>
    </header>

    <div class="comp-body" :style="{ gridTemplateColumns: bodyGridCols }">
      <!-- 左侧：最细粒度底层原子面板 + 组件元信息 -->
      <aside v-show="!leftCollapsed" class="comp-left">
        <div class="comp-panel-title">最细粒度底层原子（拖拽或点击拼装）</div>
        <div class="comp-atom-list">
          <div
            v-for="a in atomPalette"
            :key="a.type"
            class="comp-atom-item"
            draggable="true"
            @dragstart="onPaletteDragStart($event, a.type)"
            @click="appendAtom(a.type)"
          >
            <span class="comp-atom-icon">{{ a.icon }}</span>
            <div class="comp-atom-info">
              <strong>{{ a.label }}</strong>
              <span>{{ a.desc }}</span>
            </div>
          </div>
        </div>

        <div class="comp-divider-title">组件属性与分类</div>
        <t-form label-align="top" size="small">
          <t-form-item label="组件名称">
            <t-input v-model="compMeta.name" placeholder="如：贸易双栏开户行签章表" @change="isDirty = true" />
          </t-form-item>
          <div class="comp-row-2">
            <t-form-item label="分类">
              <t-select v-model="compMeta.category" size="small" @change="isDirty = true">
                <t-option value="TRADE" label="大宗贸易" />
                <t-option value="SIGNATURE" label="签章落款" />
                <t-option value="HEADER" label="合同抬头" />
                <t-option value="FINANCE" label="财务价款" />
                <t-option value="LEGAL" label="法务条款" />
                <t-option value="CUSTOM" label="通用自定义" />
              </t-select>
            </t-form-item>
            <t-form-item label="图标">
              <t-select v-model="compMeta.icon" size="small" @change="isDirty = true">
                <t-option value="🧩" label="🧩 积木" />
                <t-option value="🏦" label="🏦 开户签章" />
                <t-option value="📦" label="📦 商品明细" />
                <t-option value="🧾" label="🧾 抬头单据" />
                <t-option value="⚖" label="⚖ 法务合规" />
                <t-option value="✍" label="✍ 手写签署" />
              </t-select>
            </t-form-item>
          </div>
          <t-form-item label="组件说明">
            <t-textarea v-model="compMeta.description" :autosize="{ minRows: 2, maxRows: 4 }" placeholder="说明该组件的适用场景与包含变量" @change="isDirty = true" />
          </t-form-item>
        </t-form>
      </aside>

      <!-- 中间：所见即所得组件画布（自动适配 A4 794px 宽度，零裁切） -->
      <main ref="canvasWrapRef" class="comp-canvas-wrap" @dragover.prevent @drop="onCanvasDrop">
        <div
          class="comp-canvas-stage"
          :style="{
            width: `${Math.ceil(794 * effectiveZoom)}px`,
            height: `${Math.ceil(cardNaturalHeight * effectiveZoom)}px`
          }"
        >
        <div
          ref="canvasCardRef"
          class="comp-canvas-card"
          :style="{
            transform: `scale(${effectiveZoom})`,
            transformOrigin: 'top left'
          }"
        >
          <div class="comp-canvas-banner">
            <div style="display: flex; align-items: center; gap: 6px; flex: 1; min-width: 0">
              <span>{{ compMeta.icon }}</span>
              <t-input
                v-model="compMeta.name"
                size="small"
                borderless
                placeholder="点击输入自定义组件名称"
                style="max-width: 340px; font-weight: 700"
                @change="isDirty = true"
              />
            </div>
            <t-tag size="small" variant="light" theme="default">保存后同步至合同画板左侧组件库</t-tag>
          </div>

          <div v-if="blocks.length === 0" class="comp-empty-drop">
            从左侧拖拽底层原子（多栏嵌套容器、合并单元格网格表、行内下划线流等）到这里，像做合同一样设计属于你的复用组件
          </div>

          <div
            v-for="(blk, idx) in blocks"
            :key="blk.id"
            class="comp-blk-wrap"
            :class="{ 'is-selected': selectedIdx === idx, 'is-drag-over': dragOverIdx === idx }"
            draggable="true"
            @dragstart="onBlockDragStart(idx)"
            @dragover.prevent="dragOverIdx = idx"
            @dragleave="dragOverIdx === idx && (dragOverIdx = -1)"
            @drop.stop="onBlockDrop(idx)"
            @click="selectedIdx = idx"
          >
            <div class="comp-blk-bar" @click.stop>
              <div class="comp-blk-tags">
                <span class="comp-tag">{{ atomLabel(blk.type) }}</span>
                <span v-if="blk.style?.keepTogether !== false" class="comp-keep-tag">防跨页截断</span>
              </div>
              <div class="comp-blk-btns">
                <button type="button" :disabled="idx === 0" @click="moveBlock(idx, -1)">↑</button>
                <button type="button" :disabled="idx === blocks.length - 1" @click="moveBlock(idx, 1)">↓</button>
                <button type="button" @click="duplicateBlock(idx)">复制</button>
                <button type="button" class="danger" @click="removeBlock(idx)">删除</button>
              </div>
            </div>

            <!-- 1. 多栏嵌套行容器 -->
            <div
              v-if="blk.type === 'row_container'"
              class="cb-row-container"
              :class="{ 'has-outer-border': blk.outerBorder, 'has-inner-divider': blk.innerDivider }"
              :style="{ gridTemplateColumns: blk.colWidths || '1fr 1fr' }"
            >
              <div v-for="(col, cIdx) in blk.nestedCols || []" :key="cIdx" class="cb-row-col">
                <div v-for="(ch, chIdx) in col.items || []" :key="chIdx">
                  <div v-if="ch.kind === 'title'" class="cb-na-title" :style="{ textAlign: ch.align || 'left' }">{{ ch.text }}</div>
                  <div v-else-if="ch.kind === 'kv'" class="cb-na-kv">
                    <span>{{ ch.label }}</span>
                    <span :class="{ 'cb-na-ul': ch.underline }">{{ ch.text }}</span>
                  </div>
                  <div v-else-if="ch.kind === 'text'">{{ ch.text }}</div>
                  <hr v-else-if="ch.kind === 'line'" class="cb-na-line" />
                </div>
              </div>
            </div>

            <!-- 2. 合并单元格网格表 -->
            <div v-else-if="blk.type === 'rich_grid_table'">
              <div v-if="blk.title" style="font-weight: 600; margin-bottom: 4px">{{ blk.title }}</div>
              <table class="cb-table">
                <tbody>
                  <tr v-for="(row, rIdx) in blk.gridRows || []" :key="rIdx">
                    <td
                      v-for="(c, cIdx) in row"
                      :key="cIdx"
                      :colspan="c.colspan || 1"
                      :style="{ textAlign: (c.align || 'left') as any, fontWeight: c.bold ? 700 : 400, backgroundColor: c.bg || undefined }"
                    >
                      {{ c.text }}
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>

            <!-- 3. 行内文字 + 下划线填空流 -->
            <div v-else-if="blk.type === 'inline_flow'" class="cb-inline-flow" :style="{ textAlign: (blk.style?.textAlign || 'left') as any }">
              <template v-for="(seg, sIdx) in blk.segments || []" :key="sIdx">
                <span v-if="seg.kind === 'text'" :style="{ fontWeight: seg.bold ? 700 : 400 }">{{ seg.text }}</span>
                <span v-else class="cb-inline-slot" :style="{ minWidth: `${seg.minWidth || 90}px` }">{{ seg.text }}</span>
              </template>
            </div>

            <!-- 4. 下划线填空条款 -->
            <div v-else-if="blk.type === 'underline_field'" class="cb-underline-row">
              <span class="cb-ul-label">{{ blk.title }}</span>
              <span class="cb-ul-val">{{ blk.content }}</span>
            </div>

            <!-- 5. 标题 / 段落 / 勾选框 / 分割线 / 留白 -->
            <h3 v-else-if="blk.type === 'heading'" style="margin: 4px 0">{{ blk.title }}</h3>
            <p v-else-if="blk.type === 'paragraph'" style="margin: 4px 0; white-space: pre-wrap">{{ blk.content }}</p>
            <div v-else-if="blk.type === 'checkbox_group'">
              <strong>{{ blk.title }}</strong>
              <div style="display: flex; flex-wrap: wrap; gap: 14px; margin-top: 4px">
                <span
                  v-for="(o, oi) in blk.checkOptions || []"
                  :key="oi"
                  style="cursor: pointer; user-select: none"
                  @click.stop="o.checked = !o.checked; isDirty = true"
                >{{ o.checked ? '☑' : '☐' }} {{ o.label }}</span>
              </div>
            </div>
            <hr v-else-if="blk.type === 'divider'" style="border: none; border-top: 1px solid #94a3b8" />
            <div v-else-if="blk.type === 'spacer'" :style="{ height: `${blk.spacerHeight || 24}px`, border: '1px dashed #cbd5e1', textAlign: 'center', fontSize: '11px', color: '#94a3b8' }">
              留白 ({{ blk.spacerHeight || 24 }}px)
            </div>
          </div>
        </div>
        </div>
      </main>

      <!-- 右侧：原子精细属性配置 -->
      <aside v-show="!rightCollapsed" class="comp-right">
        <div class="comp-panel-title">原子结构与排版属性</div>
        <div v-if="detectedVars.length > 0" class="comp-vars-strip">
          <span class="comp-vars-label">组件内含变量 ({{ detectedVars.length }})：</span>
          <code v-for="v in detectedVars" :key="v" class="comp-var-tag">&#123;&#123;{{ v }}&#125;&#125;</code>
        </div>
        <template v-if="selectedBlock">
          <t-form label-align="top" size="small">
            <template v-if="selectedBlock.type === 'row_container'">
              <t-form-item label="列宽比例（如 1fr 1fr / 60% 40%）">
                <t-input v-model="selectedBlock.colWidths" size="small" @change="isDirty = true" />
              </t-form-item>
              <div class="comp-row-2" style="margin-bottom: 8px">
                <t-checkbox v-model="selectedBlock.outerBorder">外边框</t-checkbox>
                <t-checkbox v-model="selectedBlock.innerDivider">栏间竖线</t-checkbox>
              </div>
              <div class="comp-rows-head">
                <span>分栏 ({{ selectedBlock.nestedCols?.length || 0 }})</span>
                <t-button size="small" variant="text" theme="primary" @click="addNestedCol(selectedBlock)">+ 加一栏</t-button>
              </div>
              <div v-for="(col, cIdx) in selectedBlock.nestedCols || []" :key="cIdx" class="comp-card-sub">
                <div class="comp-rows-head">
                  <span>第 {{ cIdx + 1 }} 栏</span>
                  <div>
                    <t-button size="small" variant="text" theme="primary" @click="col.items.push({ kind: 'kv', label: '字段：', text: '{{var}}', underline: false })">+键值</t-button>
                    <t-button size="small" variant="text" @click="col.items.push({ kind: 'title', text: '栏标题', align: 'center' })">+标题</t-button>
                    <t-button size="small" variant="text" theme="danger" :disabled="(selectedBlock.nestedCols?.length || 0) <= 1" @click="selectedBlock.nestedCols?.splice(cIdx, 1)">删栏</t-button>
                  </div>
                </div>
                <div v-for="(ch, chIdx) in col.items" :key="chIdx" class="comp-sub-atom">
                  <div class="comp-row-2">
                    <t-input v-if="ch.kind === 'kv'" v-model="ch.label" size="small" placeholder="标签" />
                    <t-input v-model="ch.text" size="small" placeholder="固定字或 {{变量}}" />
                  </div>
                  <div class="comp-rows-head" style="margin-top: 4px">
                    <t-checkbox v-if="ch.kind === 'kv'" v-model="ch.underline">下划线</t-checkbox>
                    <span v-else />
                    <t-button size="small" variant="text" theme="danger" @click="col.items.splice(chIdx, 1)">移除</t-button>
                  </div>
                </div>
              </div>
            </template>

            <template v-else-if="selectedBlock.type === 'rich_grid_table'">
              <t-form-item label="表格标题（可选）"><t-input v-model="selectedBlock.title" size="small" /></t-form-item>
              <div class="comp-rows-head">
                <span>表格行 ({{ selectedBlock.gridRows?.length || 0 }})</span>
                <t-button size="small" variant="text" theme="primary" @click="addGridTableRow(selectedBlock)">+ 加行</t-button>
              </div>
              <div v-for="(row, rIdx) in selectedBlock.gridRows || []" :key="rIdx" class="comp-card-sub">
                <div class="comp-rows-head">
                  <span>第 {{ rIdx + 1 }} 行</span>
                  <div>
                    <t-button size="small" variant="text" theme="primary" @click="row.push({ text: '', colspan: 1, align: 'center' })">+加格</t-button>
                    <t-button size="small" variant="text" theme="danger" @click="selectedBlock.gridRows?.splice(rIdx, 1)">删行</t-button>
                  </div>
                </div>
                <div v-for="(cell, cIdx) in row" :key="cIdx" class="comp-sub-atom">
                  <t-input v-model="cell.text" size="small" placeholder="文字或 {{变量}}" />
                  <div style="display: flex; align-items: center; gap: 5px; margin-top: 4px; flex-wrap: nowrap">
                    <span style="font-size: 11px; white-space: nowrap; flex-shrink: 0">跨列:</span>
                    <t-input-number v-model="cell.colspan" :min="1" :max="12" size="small" theme="normal" style="width: 52px" />
                    <t-checkbox v-model="cell.bold">粗</t-checkbox>
                    <t-select v-model="cell.align" size="small" style="width: 64px">
                      <t-option value="left" label="左" />
                      <t-option value="center" label="中" />
                      <t-option value="right" label="右" />
                    </t-select>
                    <t-button size="small" variant="text" theme="danger" :disabled="row.length <= 1" @click="row.splice(cIdx, 1)">×</t-button>
                  </div>
                </div>
              </div>
            </template>

            <template v-else-if="selectedBlock.type === 'inline_flow'">
              <t-form-item label="对齐">
                <t-radio-group :value="ensureStyle(selectedBlock).textAlign || 'left'" size="small" variant="default-filled" @change="(v: any) => (ensureStyle(selectedBlock).textAlign = String(v))">
                  <t-radio-button value="left">居左</t-radio-button>
                  <t-radio-button value="center">居中</t-radio-button>
                  <t-radio-button value="right">居右</t-radio-button>
                </t-radio-group>
              </t-form-item>
              <div class="comp-rows-head">
                <span>行内片段</span>
                <div>
                  <t-button size="small" variant="text" theme="primary" @click="selectedBlock.segments?.push({ kind: 'text', text: '固定文字' })">+文字</t-button>
                  <t-button size="small" variant="text" theme="warning" @click="selectedBlock.segments?.push({ kind: 'slot', text: '{{var}}', minWidth: 100 })">+下划线槽</t-button>
                </div>
              </div>
              <div v-for="(seg, sIdx) in selectedBlock.segments || []" :key="sIdx" class="comp-card-sub">
                <div class="comp-row-2">
                  <t-tag size="small" variant="light" :theme="seg.kind === 'slot' ? 'warning' : 'default'">{{ seg.kind === 'slot' ? '下划线槽' : '固定文字' }}</t-tag>
                  <t-input-number v-if="seg.kind === 'slot'" v-model="seg.minWidth" :min="40" :max="360" size="small" theme="normal" />
                </div>
                <t-input v-model="seg.text" size="small" style="margin-top: 4px" />
                <t-button size="small" variant="text" theme="danger" @click="selectedBlock.segments?.splice(sIdx, 1)">移除</t-button>
              </div>
            </template>

            <template v-else-if="selectedBlock.type === 'underline_field'">
              <t-form-item label="左侧标签"><t-input v-model="selectedBlock.title" size="small" /></t-form-item>
              <t-form-item label="下划线内容（支持 {{变量}}）"><t-textarea v-model="selectedBlock.content" :autosize="{ minRows: 3, maxRows: 6 }" /></t-form-item>
            </template>

            <template v-else-if="selectedBlock.type === 'heading'">
              <t-form-item label="标题文字"><t-input v-model="selectedBlock.title" size="small" /></t-form-item>
            </template>

            <template v-else-if="selectedBlock.type === 'paragraph'">
              <t-form-item label="段落文字"><t-textarea v-model="selectedBlock.content" :autosize="{ minRows: 3, maxRows: 7 }" /></t-form-item>
            </template>

            <template v-else-if="selectedBlock.type === 'checkbox_group'">
              <t-form-item label="标题"><t-input v-model="selectedBlock.title" size="small" @change="isDirty = true" /></t-form-item>
              <div class="comp-rows-head">
                <span>勾选项列表 ({{ selectedBlock.checkOptions?.length || 0 }})</span>
                <t-button
                  size="small"
                  variant="text"
                  theme="primary"
                  @click="addCheckOption(selectedBlock)"
                >+ 添加选项</t-button>
              </div>
              <div v-for="(opt, oIdx) in selectedBlock.checkOptions || []" :key="oIdx" class="comp-card-sub">
                <t-input v-model="opt.label" size="small" placeholder="输入选项名称（支持 {{变量}}）" @change="isDirty = true" />
                <div class="comp-rows-head" style="margin-top: 6px; margin-bottom: 0">
                  <t-checkbox v-model="opt.checked" @change="isDirty = true">默认勾选</t-checkbox>
                  <t-button size="small" variant="text" theme="danger" @click="selectedBlock.checkOptions?.splice(oIdx, 1); isDirty = true">删除</t-button>
                </div>
              </div>
            </template>

            <template v-else-if="selectedBlock.type === 'spacer'">
              <t-form-item label="留白高度 (px)"><t-input-number v-model="selectedBlock.spacerHeight" :min="8" :max="160" theme="normal" style="width: 100%" /></t-form-item>
            </template>

            <div class="comp-divider-title">打印分页保护</div>
            <t-checkbox
              :checked="ensureStyle(selectedBlock).keepTogether !== false"
              @change="(v: boolean) => { ensureStyle(selectedBlock).keepTogether = v; isDirty = true }"
            >
              防跨页截断（整块完整打印）
            </t-checkbox>
          </t-form>
        </template>
        <div v-else class="comp-empty-tip">点击中间画布任意原子元素即可编辑结构</div>
      </aside>
    </div>

    <footer class="comp-statusbar">
      <span>当前组件：<strong>{{ compMeta.name }}</strong></span>
      <span>底层原子：<strong>{{ blocks.length }}</strong></span>
      <span>识别变量：<strong>{{ detectedVars.length }}</strong></span>
      <span>快捷键：Ctrl+S 保存 · Ctrl+D 复制 · Ctrl+Z 撤销 · Delete 删除</span>
      <span v-if="isDirty" class="comp-dirty-dot">● 未保存修改</span>
      <span v-else class="comp-saved-dot">✓ 已同步</span>
    </footer>

    <input ref="compJsonInputRef" type="file" accept=".json" style="display: none" @change="onImportCompJson" />

    <!-- 组件库统一管理弹窗 -->
    <t-dialog v-model:visible="manageVisible" header="自定义组件库管理" width="840px" :footer="false">
      <div class="comp-lib-bar">
        <t-input v-model="libSearch" size="small" placeholder="搜索组件名称 / 编码..." style="width: 240px" clearable />
        <t-select v-model="libCat" size="small" clearable placeholder="全部分类" style="width: 140px">
          <t-option value="TRADE" label="大宗贸易" />
          <t-option value="SIGNATURE" label="签章落款" />
          <t-option value="HEADER" label="合同抬头" />
          <t-option value="FINANCE" label="财务价款" />
          <t-option value="LEGAL" label="法务条款" />
          <t-option value="CUSTOM" label="通用自定义" />
        </t-select>
        <t-button size="small" theme="primary" @click="manageVisible = false; createBlankComponent()">+ 新建空白组件</t-button>
      </div>
      <div class="comp-lib-grid">
        <div v-for="c in filteredComponents" :key="c.id" class="comp-lib-card" :class="{ active: c.id === compMeta.id }">
          <div class="comp-rows-head">
            <strong>{{ c.icon || '🧩' }} {{ c.name }}</strong>
            <t-tag size="small" variant="light" :theme="c.isBuiltin ? 'primary' : 'success'">{{ c.isBuiltin ? '内置示例' : '自定义' }}</t-tag>
          </div>
          <p class="comp-lib-desc">{{ c.description || '基于底层原子拼装的复用组件' }}</p>
          <div class="comp-lib-meta">
            <span>编码：<code>{{ c.componentCode }}</code></span>
            <span>被合同引用：{{ c.usageCount || 0 }} 次</span>
          </div>
          <div style="display: flex; gap: 8px; margin-top: 6px">
            <t-button size="small" theme="primary" @click="openFromLibrary(c)">打开编辑</t-button>
            <t-button size="small" variant="outline" @click="cloneById(c.id)">克隆</t-button>
            <t-popconfirm content="确认删除该自定义组件？" @confirm="deleteById(c.id)">
              <t-button size="small" theme="danger" variant="text">删除</t-button>
            </t-popconfirm>
          </div>
        </div>
      </div>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import { AddIcon, SaveIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { exportPaperToPdf } from '@/utils/pdfExporter'

interface ContractComponentRecord {
  id: number
  componentCode: string
  name: string
  category: string
  icon: string
  description?: string
  blocksJson: string
  isBuiltin?: boolean
  usageCount?: number
}

const route = useRoute()
const router = useRouter()

const atomPalette = [
  { type: 'row_container', label: '多栏嵌套行容器', desc: '自由列宽+外框+内嵌原子', icon: '◫' },
  { type: 'rich_grid_table', label: '合并单元格网格表', desc: '自由行列 + colspan 合并', icon: '⊞' },
  { type: 'inline_flow', label: '行内文字+下划线流', desc: '固定字与下划线槽混排', icon: 'A̲' },
  { type: 'underline_field', label: '下划线填空行', desc: '标签 + 自适应下划线', icon: 'U̲' },
  { type: 'heading', label: '独立标题', desc: '章节/子标题', icon: 'T' },
  { type: 'paragraph', label: '自由文本段落', desc: '固定字 + {{变量}}', icon: '¶' },
  { type: 'checkbox_group', label: '勾选框组', desc: '单选/多选勾选条', icon: '☑' },
  { type: 'divider', label: '分割横线', desc: '细线分隔', icon: '—' },
  { type: 'spacer', label: '空白间距', desc: '调节上下留白', icon: '↕' }
]

const components = ref<ContractComponentRecord[]>([])
const selectedCompId = ref<number | undefined>(undefined)
const blocks = ref<any[]>([])
const selectedIdx = ref<number>(-1)
const undoStack = ref<string[]>([])
const redoStack = ref<string[]>([])
const saving = ref(false)
const exportingPdf = ref(false)
const isDirty = ref(false)
const manageVisible = ref(false)
const libSearch = ref('')
const libCat = ref('')
const leftCollapsed = ref(false)
const rightCollapsed = ref(false)
const dragOverIdx = ref(-1)
const compJsonInputRef = ref<HTMLInputElement | null>(null)
const canvasZoom = ref<'auto' | number>('auto')
const canvasWrapRef = ref<HTMLElement | null>(null)
const canvasCardRef = ref<HTMLElement | null>(null)
const canvasWrapWidth = ref(840)
const cardNaturalHeight = ref(560)
let wrapResizeObserver: ResizeObserver | null = null
let cardResizeObserver: ResizeObserver | null = null

const bodyGridCols = computed(() => {
  const left = leftCollapsed.value ? '' : '232px '
  const right = rightCollapsed.value ? '' : ' 288px'
  return `${left}minmax(0, 1fr)${right}`
})

const effectiveZoom = computed(() => {
  if (canvasZoom.value !== 'auto') return Number(canvasZoom.value) || 1
  const avail = Math.max(320, canvasWrapWidth.value - 32)
  return Math.max(0.45, Math.min(1, avail / 794))
})

const compMeta = reactive({
  id: null as number | null,
  componentCode: '',
  name: '新建自定义复用组件',
  category: 'CUSTOM',
  icon: '🧩',
  description: ''
})

let dragAtomType: string | null = null
let dragBlkIdx: number | null = null

const selectedBlock = computed(() =>
  selectedIdx.value >= 0 && selectedIdx.value < blocks.value.length ? blocks.value[selectedIdx.value] : null
)

const compMoreOptions = computed(() => [
  ...(compMeta.id ? [{ content: '📄 克隆当前组件副本', value: 'clone' }] : []),
  { content: '📦 导出组件 JSON 备份', value: 'export_json' },
  { content: '📂 导入组件 JSON 备份', value: 'import_json' }
])

function onCompMoreClick(item: any) {
  if (item?.value === 'clone') cloneCurrent()
  else if (item?.value === 'export_json') exportCompJson()
  else if (item?.value === 'import_json') compJsonInputRef.value?.click()
}

const detectedVars = computed(() => {
  const raw = JSON.stringify(blocks.value)
  const set = new Set<string>()
  const re = /\{\{([a-zA-Z0-9_]+)\}\}/g
  let m: RegExpExecArray | null
  while ((m = re.exec(raw)) !== null) set.add(m[1])
  return Array.from(set)
})

const filteredComponents = computed(() =>
  components.value.filter((c) => {
    if (libCat.value && c.category !== libCat.value) return false
    if (libSearch.value.trim()) {
      const kw = libSearch.value.trim().toLowerCase()
      return (c.name || '').toLowerCase().includes(kw) || (c.componentCode || '').toLowerCase().includes(kw)
    }
    return true
  })
)

function atomLabel(type: string): string {
  return atomPalette.find((a) => a.type === type)?.label || type
}

function ensureStyle(blk: any) {
  if (!blk.style) blk.style = { keepTogether: true }
  return blk.style
}

function pushUndo() {
  undoStack.value.push(JSON.stringify(blocks.value))
  if (undoStack.value.length > 25) undoStack.value.shift()
  redoStack.value = []
  isDirty.value = true
}

function undo() {
  if (undoStack.value.length === 0) return
  redoStack.value.push(JSON.stringify(blocks.value))
  blocks.value = JSON.parse(undoStack.value.pop()!)
  isDirty.value = true
}

function redo() {
  if (redoStack.value.length === 0) return
  undoStack.value.push(JSON.stringify(blocks.value))
  blocks.value = JSON.parse(redoStack.value.pop()!)
  isDirty.value = true
}

function buildAtom(type: string): any {
  const id = `atom_${Date.now()}_${Math.floor(Math.random() * 1000)}`
  switch (type) {
    case 'row_container':
      return {
        id, type, colWidths: '1fr 1fr', outerBorder: true, innerDivider: true, style: { keepTogether: true },
        nestedCols: [
          { items: [{ kind: 'title', text: '左栏标题', align: 'center' }, { kind: 'kv', label: '名称：', text: '{{sellerName}}' }, { kind: 'kv', label: '开户行：', text: '{{sellerBank}}' }] },
          { items: [{ kind: 'title', text: '右栏标题', align: 'center' }, { kind: 'kv', label: '名称：', text: '{{buyerName}}' }, { kind: 'kv', label: '开户行：', text: '{{buyerBank}}' }] }
        ]
      }
    case 'rich_grid_table':
      return {
        id, type, title: '自由合并网格表', style: { keepTogether: true },
        gridRows: [
          [{ text: '品名', colspan: 1, align: 'center', bold: true, bg: '#f8fafc' }, { text: '数量', colspan: 1, align: 'center', bold: true, bg: '#f8fafc' }, { text: '含税金额', colspan: 1, align: 'center', bold: true, bg: '#f8fafc' }],
          [{ text: '{{productName}}', colspan: 1, align: 'center' }, { text: '{{quantity}}', colspan: 1, align: 'center' }, { text: '￥{{totalAmount}}', colspan: 1, align: 'center' }],
          [{ text: '总金额', colspan: 1, align: 'center', bold: true }, { text: '￥{{totalAmount}}', colspan: 2, align: 'center', bold: true }]
        ]
      }
    case 'inline_flow':
      return {
        id, type, style: { keepTogether: true, textAlign: 'right' },
        segments: [
          { kind: 'text', text: '合同有效期限 ' },
          { kind: 'slot', text: '{{validFrom}}', minWidth: 120 },
          { kind: 'text', text: ' 至 ' },
          { kind: 'slot', text: '{{validTo}}', minWidth: 120 }
        ]
      }
    case 'underline_field':
      return { id, type, title: '质量技术标准：', content: '按照 {{qualityStandard}} 国家标准执行。', style: { keepTogether: true } }
    case 'heading':
      return { id, type, title: '章节标题', style: { keepTogether: true } }
    case 'paragraph':
      return { id, type, content: '自定义固定文字与 {{变量}} 段落内容。', style: { keepTogether: true } }
    case 'checkbox_group':
      return { id, type, title: '选择方式：', checkOptions: [{ label: '选项一', checked: true }, { label: '选项二', checked: false }], style: { keepTogether: true } }
    case 'spacer':
      return { id, type, spacerHeight: 24 }
    default:
      return { id, type }
  }
}

function appendAtom(type: string) {
  pushUndo()
  blocks.value.push(buildAtom(type))
  selectedIdx.value = blocks.value.length - 1
}

function onPaletteDragStart(e: DragEvent, type: string) {
  dragAtomType = type
  dragBlkIdx = null
  e.dataTransfer?.setData('text/plain', type)
}

function onBlockDragStart(idx: number) {
  dragBlkIdx = idx
  dragAtomType = null
}

function onCanvasDrop() {
  dragOverIdx.value = -1
  if (dragAtomType) { appendAtom(dragAtomType); dragAtomType = null }
}

function onBlockDrop(targetIdx: number) {
  dragOverIdx.value = -1
  if (dragAtomType) {
    pushUndo()
    blocks.value.splice(targetIdx, 0, buildAtom(dragAtomType))
    selectedIdx.value = targetIdx
    dragAtomType = null
    return
  }
  if (dragBlkIdx !== null && dragBlkIdx !== targetIdx) {
    pushUndo()
    const [moved] = blocks.value.splice(dragBlkIdx, 1)
    blocks.value.splice(targetIdx, 0, moved)
    selectedIdx.value = targetIdx
    dragBlkIdx = null
  }
}

function moveBlock(idx: number, delta: number) {
  const target = idx + delta
  if (target < 0 || target >= blocks.value.length) return
  pushUndo()
  const [item] = blocks.value.splice(idx, 1)
  blocks.value.splice(target, 0, item)
  selectedIdx.value = target
}

function duplicateBlock(idx: number) {
  pushUndo()
  const copy = JSON.parse(JSON.stringify(blocks.value[idx]))
  copy.id = `atom_${Date.now()}_${Math.floor(Math.random() * 1000)}`
  blocks.value.splice(idx + 1, 0, copy)
  selectedIdx.value = idx + 1
}

function removeBlock(idx: number) {
  pushUndo()
  blocks.value.splice(idx, 1)
  if (selectedIdx.value >= blocks.value.length) selectedIdx.value = blocks.value.length - 1
}

function addGridTableRow(blk: any) {
  pushUndo()
  if (!blk.gridRows) blk.gridRows = []
  const colCount = blk.gridRows.length > 0
    ? blk.gridRows[0].reduce((sum: number, c: any) => sum + Math.max(1, Number(c.colspan) || 1), 0)
    : 3
  blk.gridRows.push(
    Array.from({ length: colCount }, (_, i) => ({ text: i === 0 ? '新行' : '', colspan: 1, align: 'center' }))
  )
}

function addCheckOption(blk: any) {
  if (!blk.checkOptions) blk.checkOptions = []
  blk.checkOptions.push({ label: `选项${blk.checkOptions.length + 1}`, checked: false })
  isDirty.value = true
}

function addNestedCol(blk: any) {
  pushUndo()
  if (!blk.nestedCols) blk.nestedCols = []
  blk.nestedCols.push({ items: [{ kind: 'kv', label: '字段：', text: '{{var}}' }] })
  blk.colWidths = blk.nestedCols.map(() => '1fr').join(' ')
}

function applyComponent(c: ContractComponentRecord) {
  compMeta.id = c.id
  compMeta.componentCode = c.componentCode
  compMeta.name = c.name
  compMeta.category = c.category || 'CUSTOM'
  compMeta.icon = c.icon || '🧩'
  compMeta.description = c.description || ''
  try { blocks.value = JSON.parse(c.blocksJson) } catch { blocks.value = [] }
  selectedIdx.value = blocks.value.length > 0 ? 0 : -1
  undoStack.value = []
  redoStack.value = []
  isDirty.value = false
}

function onSelectComponent(val: any) {
  const found = components.value.find((c) => c.id === val)
  if (found) applyComponent(found)
}

function openFromLibrary(c: ContractComponentRecord) {
  selectedCompId.value = c.id
  applyComponent(c)
  manageVisible.value = false
}

function createBlankComponent() {
  selectedCompId.value = undefined
  compMeta.id = null
  compMeta.componentCode = ''
  compMeta.name = '未命名自定义组件'
  compMeta.category = 'CUSTOM'
  compMeta.icon = '🧩'
  compMeta.description = ''
  blocks.value = []
  selectedIdx.value = -1
  undoStack.value = []
  redoStack.value = []
  isDirty.value = false
}

async function exportCompPdf() {
  if (blocks.value.length === 0) {
    MessagePlugin.warning('当前画布为空，请先添加原子组件再导出 PDF')
    return
  }
  if (!canvasCardRef.value) return
  exportingPdf.value = true
  try {
    await exportPaperToPdf(canvasCardRef.value, { filename: compMeta.name || 'component', orientation: 'portrait' })
    MessagePlugin.success(`已导出 PDF：${compMeta.name || 'component'}.pdf`)
  } catch (err: any) {
    MessagePlugin.error(`PDF 导出失败：${err?.message || '请稍后重试'}`)
  } finally {
    exportingPdf.value = false
  }
}

function exportCompJson() {
  const payload = JSON.stringify({ meta: compMeta, blocks: blocks.value }, null, 2)
  const blob = new Blob([payload], { type: 'application/json;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `${compMeta.name || 'component'}.json`
  a.click()
  URL.revokeObjectURL(url)
}

async function onImportCompJson(ev: Event) {
  const input = ev.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  try {
    const parsed = JSON.parse(await file.text())
    if (Array.isArray(parsed.blocks)) {
      pushUndo()
      blocks.value = parsed.blocks
      if (parsed.meta?.name) compMeta.name = parsed.meta.name
      if (parsed.meta?.category) compMeta.category = parsed.meta.category
      selectedIdx.value = blocks.value.length > 0 ? 0 : -1
      MessagePlugin.success('已导入组件 JSON')
    }
  } catch {
    MessagePlugin.error('JSON 格式无效')
  } finally {
    input.value = ''
  }
}

async function loadAll() {
  const { data } = await request.get<ApiResult<ContractComponentRecord[]>>('/doc-studio/components')
  components.value = data.data || []
  const qId = Number(route.query.id)
  if (!Number.isNaN(qId) && qId > 0) {
    const target = components.value.find((c) => c.id === qId)
    if (target) {
      selectedCompId.value = target.id
      applyComponent(target)
      return
    }
  }
  if (!compMeta.id && blocks.value.length === 0) {
    createBlankComponent()
  }
}

async function saveComponent() {
  if (!compMeta.name.trim() || blocks.value.length === 0) {
    MessagePlugin.warning('请填写组件名称并至少放置 1 个底层原子')
    return
  }
  saving.value = true
  try {
    const payload = {
      componentCode: compMeta.componentCode || undefined,
      name: compMeta.name.trim(),
      category: compMeta.category,
      icon: compMeta.icon,
      description: compMeta.description,
      blocksJson: JSON.stringify(blocks.value)
    }
    const res = compMeta.id
      ? await request.put<ApiResult<ContractComponentRecord>>(`/doc-studio/components/${compMeta.id}`, payload)
      : await request.post<ApiResult<ContractComponentRecord>>('/doc-studio/components', payload)
    MessagePlugin.success('自定义组件已入库，现在可在「可视化合同画板」左侧直接拖拽复用！')
    isDirty.value = false
    await loadAll()
    if (res.data.data) {
      selectedCompId.value = res.data.data.id
      applyComponent(res.data.data)
    }
  } finally { saving.value = false }
}

async function cloneCurrent() {
  if (compMeta.id) await cloneById(compMeta.id)
}

async function cloneById(id: number) {
  const { data } = await request.post<ApiResult<ContractComponentRecord>>(`/doc-studio/components/${id}/clone`)
  MessagePlugin.success('已克隆组件副本')
  await loadAll()
  if (data.data) { selectedCompId.value = data.data.id; applyComponent(data.data); manageVisible.value = false }
}

async function deleteCurrent() {
  if (compMeta.id) await deleteById(compMeta.id)
}

async function deleteById(id: number) {
  await request.delete(`/doc-studio/components/${id}`)
  MessagePlugin.success('组件已删除')
  if (compMeta.id === id) { compMeta.id = null; selectedCompId.value = undefined }
  await loadAll()
}

function handleKeydown(e: KeyboardEvent) {
  const tag = (e.target as HTMLElement | null)?.tagName
  const isEditingInput = tag === 'INPUT' || tag === 'TEXTAREA' || (e.target as HTMLElement | null)?.isContentEditable
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') { e.preventDefault(); saveComponent(); return }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z' && !isEditingInput) { e.preventDefault(); undo(); return }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'y' && !isEditingInput) { e.preventDefault(); redo(); return }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'd' && !isEditingInput && selectedIdx.value >= 0) {
    e.preventDefault(); duplicateBlock(selectedIdx.value); return
  }
  if ((e.key === 'Delete' || e.key === 'Backspace') && !isEditingInput && selectedIdx.value >= 0) {
    e.preventDefault(); removeBlock(selectedIdx.value)
  }
}

function handleBeforeUnload(e: BeforeUnloadEvent) {
  if (isDirty.value && blocks.value.length > 0) {
    e.preventDefault()
    e.returnValue = ''
  }
}

onBeforeRouteLeave(() => {
  if (isDirty.value && blocks.value.length > 0) {
    return window.confirm('当前自定义组件有未保存的修改，确定要离开吗？')
  }
  return true
})

onMounted(() => {
  window.addEventListener('keydown', handleKeydown)
  window.addEventListener('beforeunload', handleBeforeUnload)
  loadAll()
  if (typeof ResizeObserver !== 'undefined') {
    wrapResizeObserver = new ResizeObserver((entries) => {
      requestAnimationFrame(() => {
        for (const e of entries) {
          if (e.contentRect.width > 0) canvasWrapWidth.value = e.contentRect.width
        }
      })
    })
    if (canvasWrapRef.value) wrapResizeObserver.observe(canvasWrapRef.value)
    cardResizeObserver = new ResizeObserver((entries) => {
      requestAnimationFrame(() => {
        for (const e of entries) {
          if (e.contentRect.height > 0) cardNaturalHeight.value = Math.max(520, Math.ceil(e.contentRect.height))
        }
      })
    })
    if (canvasCardRef.value) cardResizeObserver.observe(canvasCardRef.value)
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleKeydown)
  window.removeEventListener('beforeunload', handleBeforeUnload)
  wrapResizeObserver?.disconnect()
  cardResizeObserver?.disconnect()
})
</script>

<style scoped>
.comp-shell { display: flex; flex-direction: column; height: 100%; overflow: hidden; background: #e2e8f0; }
.comp-topbar { display: flex; justify-content: space-between; align-items: center; padding: 6px 12px; min-height: 46px; background: #fff; border-bottom: 1px solid #cbd5e1; gap: 8px; flex-wrap: nowrap; flex-shrink: 0; overflow-x: auto; }
.comp-topbar-left, .comp-topbar-right { display: flex; align-items: center; gap: 6px; flex-wrap: nowrap; flex-shrink: 0; }
.comp-body { flex: 1; min-height: 0; display: grid; grid-template-columns: 232px minmax(0, 1fr) 288px; overflow: hidden; }
.comp-left, .comp-right { background: #fff; padding: 10px 12px; overflow-y: auto; overflow-x: hidden; min-width: 0; box-sizing: border-box; }
.comp-left { border-right: 1px solid #cbd5e1; }
.comp-right { border-left: 1px solid #cbd5e1; }
.comp-panel-title { font-size: 13px; font-weight: 700; color: #000000; margin-bottom: 10px; }
.comp-divider-title { font-size: 12px; font-weight: 600; color: #000000; margin: 14px 0 8px; padding-top: 10px; border-top: 1px dashed #e2e8f0; }
.comp-atom-list { display: flex; flex-direction: column; gap: 6px; }
.comp-atom-item { display: flex; align-items: center; gap: 9px; padding: 7px 9px; border: 1px solid #e2e8f0; border-radius: 7px; background: #f8fafc; cursor: grab; transition: all 0.15s; }
.comp-atom-item:hover { border-color: #0052d9; background: #eff6ff; }
.comp-atom-icon { width: 26px; height: 26px; border-radius: 6px; background: #f1f5f9; color: #000000; display: flex; align-items: center; justify-content: center; font-size: 12px; font-weight: 700; flex-shrink: 0; }
.comp-atom-info { display: flex; flex-direction: column; }
.comp-atom-info strong { font-size: 12px; color: #000000; }
.comp-atom-info span { font-size: 10.5px; color: #475569; }
.comp-canvas-wrap { display: block; overflow: auto; padding: 16px; min-width: 0; min-height: 0; }
.comp-canvas-stage { margin: 0 auto; position: relative; }
.comp-canvas-card { width: 794px; min-width: 794px; min-height: 520px; box-sizing: border-box; background: #ffffff; box-shadow: 0 10px 28px rgba(0, 0, 0, 0.12); padding: 28px 36px; border-radius: 8px; font-family: 'Microsoft YaHei', 'PingFang SC', 'Hiragino Sans GB', sans-serif; color: #000000; -webkit-font-smoothing: grayscale; text-rendering: optimizeLegibility; }
.comp-canvas-card h1, .comp-canvas-card h2, .comp-canvas-card h3, .comp-canvas-card h4, .comp-canvas-card p, .comp-canvas-card td, .comp-canvas-card th, .comp-canvas-card strong { color: #000000 !important; }
.comp-canvas-banner { display: flex; justify-content: space-between; align-items: center; padding-bottom: 12px; margin-bottom: 16px; border-bottom: 1px dashed #cbd5e1; font-family: system-ui, sans-serif; font-size: 13px; color: #000000; }
.comp-empty-drop { border: 2px dashed #cbd5e1; border-radius: 10px; padding: 60px 20px; text-align: center; color: #475569; font-family: system-ui, sans-serif; font-size: 13px; }
.comp-blk-wrap { padding: 8px 10px; margin-bottom: 10px; border: 1px solid transparent; border-radius: 6px; transition: all 0.15s; color: #000000; }
.comp-blk-wrap:hover { border-color: #93c5fd; background: rgba(239, 246, 255, 0.35); }
.comp-blk-wrap.is-selected { border-color: #0052d9; background: rgba(239, 246, 255, 0.55); }
.comp-blk-wrap.is-drag-over { border-top: 3px solid #0052d9 !important; }
.comp-vars-strip { display: flex; flex-wrap: wrap; gap: 4px; align-items: center; padding: 6px 8px; margin-bottom: 10px; background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 6px; font-size: 11px; }
.comp-vars-label { color: #475569; font-weight: 600; }
.comp-var-tag { background: #eff6ff; color: #000000; padding: 1px 5px; border-radius: 4px; font-size: 11px; }
.comp-statusbar { display: flex; align-items: center; gap: 16px; padding: 5px 14px; background: #0f172a; color: #cbd5e1; font-size: 11.5px; flex-shrink: 0; white-space: nowrap; overflow: hidden; }
.comp-dirty-dot { color: #fbbf24; margin-left: auto; }
.comp-saved-dot { color: #4ade80; margin-left: auto; }
.comp-blk-bar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; font-family: system-ui, sans-serif; }
.comp-blk-tags { display: flex; gap: 6px; }
.comp-tag { font-size: 11px; background: #f1f5f9; color: #000000; padding: 1px 6px; border-radius: 4px; }
.comp-keep-tag { font-size: 10px; background: #f1f5f9; color: #000000; padding: 1px 5px; border-radius: 4px; }
.comp-blk-btns { display: flex; gap: 4px; }
.comp-blk-btns button { border: 1px solid #cbd5e1; background: #fff; color: #000000; font-size: 11px; padding: 1px 6px; border-radius: 4px; cursor: pointer; }
.comp-blk-btns button.danger { color: #dc2626; }
.cb-row-container { display: grid; color: #000000; }
.cb-row-container.has-outer-border { border: 1px solid #000000; }
.cb-row-col { padding: 8px 10px; display: flex; flex-direction: column; gap: 4px; }
.cb-row-container.has-inner-divider .cb-row-col + .cb-row-col { border-left: 1px solid #000000; }
.cb-na-title { font-weight: 700; margin-bottom: 4px; font-size: 14px; color: #000000; }
.cb-na-kv { display: flex; align-items: baseline; gap: 4px; line-height: 1.85; font-size: 13px; color: #000000; }
.cb-na-ul { flex: 1; border-bottom: 1px solid #000000; padding: 0 6px; min-height: 20px; }
.cb-na-line { border: none; border-top: 1px solid #cbd5e1; margin: 4px 0; }
.cb-table { width: 100%; border-collapse: collapse; font-size: 13px; color: #000000; }
.cb-table td { border: 1px solid #000000; padding: 6px 8px; color: #000000; }
.cb-inline-flow { line-height: 2; font-size: 13.5px; color: #000000; }
.cb-inline-slot { display: inline-block; border-bottom: 1px solid #000000; text-align: center; padding: 0 6px; margin: 0 3px; color: #000000; }
.cb-underline-row { display: flex; align-items: baseline; gap: 8px; line-height: 1.9; font-size: 13.5px; color: #000000; }
.cb-ul-label { white-space: nowrap; color: #000000; }
.cb-ul-val { flex: 1; border-bottom: 1px solid #000000; padding: 0 6px; min-height: 22px; color: #000000; }
.comp-row-2 { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 6px; }
.comp-row-2 > * { min-width: 0; box-sizing: border-box; }
.comp-rows-head { display: flex; justify-content: space-between; align-items: center; font-size: 12px; font-weight: 600; margin-bottom: 6px; }
.comp-card-sub { border: 1px solid #e2e8f0; border-radius: 6px; padding: 8px; background: #f8fafc; margin-bottom: 8px; }
.comp-sub-atom { border: 1px dashed #cbd5e1; border-radius: 5px; padding: 6px; background: #fff; margin-top: 5px; }
.comp-empty-tip { text-align: center; color: #94a3b8; font-size: 12px; padding: 36px 8px; }
.comp-lib-bar { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; }
.comp-lib-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; max-height: 60vh; overflow-y: auto; }
.comp-lib-card { border: 1px solid #e2e8f0; border-radius: 10px; padding: 14px; background: #f8fafc; }
.comp-lib-card.active { border-color: #0052d9; background: #eff6ff; }
.comp-lib-desc { margin: 6px 0; font-size: 12px; color: #475569; min-height: 32px; }
.comp-lib-meta { display: flex; gap: 14px; font-size: 11.5px; color: #64748b; }
</style>
