<template>
  <div class="cs-shell" :class="{ 'is-immersive': immersivePreview }">
    <!-- 顶部主工具栏（单行紧凑防折行） -->
    <header class="cs-topbar">
      <div class="cs-topbar-left">
        <t-button size="small" variant="outline" @click="router.push('/contracts')">← 管理</t-button>
        <t-button v-show="!immersivePreview" size="small" variant="text" :title="leftCollapsed ? '展开左侧组件库' : '收起左侧组件库'" @click="leftCollapsed = !leftCollapsed">◧</t-button>
        <t-select
          v-model="selectedId"
          size="small"
          filterable
          style="width: 196px"
          placeholder="切换合同模板"
          @change="onSelectTemplate"
        >
          <t-option v-for="t in templates" :key="t.id" :value="t.id" :label="`${t.name}${t.isBuiltin ? ' [内置]' : ''}`" />
        </t-select>
        <t-button size="small" variant="outline" @click="createBlankTemplate">
          <template #icon><AddIcon /></template>
          新建
        </t-button>
        <t-dropdown :options="toolsDropdownOptions" :min-column-width="210" :max-column-width="280" @click="onToolsClick">
          <t-button size="small" variant="outline">工具 ▾</t-button>
        </t-dropdown>
        <t-button size="small" variant="text" class="cs-undo-btn" :disabled="undoStack.length === 0" title="撤销 (Ctrl+Z)" @click="undo">↶</t-button>
        <t-button size="small" variant="text" class="cs-undo-btn" :disabled="redoStack.length === 0" title="重做 (Ctrl+Y)" @click="redo">↷</t-button>
        <t-button
          v-if="unfilledVars.length > 0"
          size="small"
          theme="warning"
          variant="light"
          @click="quickFillVisible = true"
        >
          ⚠ {{ unfilledVars.length }}待填
        </t-button>
      </div>

      <div class="cs-topbar-right">
        <t-radio-group v-model="viewMode" variant="default-filled" size="small">
          <t-radio-button value="design">设计</t-radio-button>
          <t-radio-button value="preview">预览</t-radio-button>
        </t-radio-group>
        <t-select v-model="canvasZoom" size="small" style="width: 78px">
          <t-option value="auto" label="自适应" />
          <t-option :value="0.75" label="75%" />
          <t-option :value="0.9" label="90%" />
          <t-option :value="1" label="100%" />
          <t-option :value="1.15" label="115%" />
        </t-select>
        <t-button size="small" theme="warning" variant="outline" :loading="reviewing" @click="runAiRiskReview">🛡️ 体检</t-button>
        <t-dropdown :options="exportOptions" :min-column-width="210" :max-column-width="280" @click="onExportClick">
          <t-button size="small" variant="outline" :loading="exportingPdf">
            <template #icon><PrintIcon /></template>
            导出PDF
          </t-button>
        </t-dropdown>
        <t-button size="small" variant="outline" @click="sendToOaApproval">审批</t-button>
        <t-button size="small" theme="primary" :loading="saving" @click="saveTemplate">
          <template #icon><SaveIcon /></template>
          保存{{ isDirty ? '*' : '' }}
        </t-button>
        <t-button v-show="!immersivePreview" size="small" variant="text" :title="rightCollapsed ? '展开右侧属性面板' : '收起右侧属性面板'" @click="rightCollapsed = !rightCollapsed">◨</t-button>
      </div>
    </header>

    <div class="cs-body" :style="{ gridTemplateColumns: bodyGridCols }">
      <!-- 左侧：29 类原子/贸易/业务组件 + 条款库 + 大纲 -->
      <aside v-show="!immersivePreview && !leftCollapsed" class="cs-palette">
        <div class="cs-seg-tabs">
          <button type="button" :class="{ active: leftTab === 'blocks' }" @click="leftTab = 'blocks'">组件</button>
          <button type="button" :class="{ active: leftTab === 'snippets' }" @click="leftTab = 'snippets'">条款</button>
          <button type="button" :class="{ active: leftTab === 'outline' }" @click="leftTab = 'outline'">大纲({{ blocks.length }})</button>
        </div>

        <div v-if="leftTab === 'blocks'" class="cs-left-body">
          <div class="cs-group-label">原子排版组件（高自由度拆解）</div>
          <div class="cs-block-palette">
            <div
              v-for="item in atomicPalette"
              :key="item.type"
              class="cs-palette-item"
              draggable="true"
              @dragstart="onPaletteDragStart($event, item.type)"
              @click="appendBlock(item.type)"
            >
              <span class="cs-palette-icon is-atomic">{{ item.icon }}</span>
              <div class="cs-palette-info">
                <strong>{{ item.label }}</strong>
                <span>{{ item.desc }}</span>
              </div>
            </div>
          </div>

          <div v-if="customComponents.length > 0" class="cs-group-label" style="margin-top: 12px">
            🧩 自定义组件库 ({{ customComponents.length }})
          </div>
          <div v-if="customComponents.length > 0" class="cs-block-palette">
            <div
              v-for="cc in customComponents"
              :key="cc.id"
              class="cs-palette-item"
              @click="insertCustomComponent(cc)"
            >
              <span class="cs-palette-icon is-custom">{{ cc.icon || '🧩' }}</span>
              <div class="cs-palette-info" style="flex: 1">
                <strong>{{ cc.name }}</strong>
                <span>包含 {{ cc.blocks.length }} 个原子块 · 点击插入</span>
              </div>
            </div>
          </div>

          <div class="cs-group-label" style="margin-top: 12px">大宗贸易专属组件（工业品/现货点价）</div>
          <div class="cs-block-palette">
            <div
              v-for="item in tradePalette"
              :key="item.type"
              class="cs-palette-item"
              draggable="true"
              @dragstart="onPaletteDragStart($event, item.type)"
              @click="appendBlock(item.type)"
            >
              <span class="cs-palette-icon is-trade">{{ item.icon }}</span>
              <div class="cs-palette-info">
                <strong>{{ item.label }}</strong>
                <span>{{ item.desc }}</span>
              </div>
            </div>
          </div>

          <div class="cs-group-label" style="margin-top: 12px">企业合同业务积木</div>
          <div class="cs-block-palette">
            <div
              v-for="item in businessPalette"
              :key="item.type"
              class="cs-palette-item"
              draggable="true"
              @dragstart="onPaletteDragStart($event, item.type)"
              @click="appendBlock(item.type)"
            >
              <span class="cs-palette-icon">{{ item.icon }}</span>
              <div class="cs-palette-info">
                <strong>{{ item.label }}</strong>
                <span>{{ item.desc }}</span>
              </div>
            </div>
          </div>

          <div class="cs-divider-title">模板基础信息</div>
          <t-form label-align="top" size="small">
            <t-form-item label="模板名称"><t-input v-model="tplMeta.name" @change="markDirty" /></t-form-item>
            <t-form-item label="合同分类">
              <t-select v-model="tplMeta.category" @change="markDirty">
                <t-option value="TECH_DEV" label="技术开发" />
                <t-option value="PURCHASE" label="物资采购" />
                <t-option value="SERVICE" label="专业服务" />
                <t-option value="NDA" label="保密协议" />
                <t-option value="LABOR" label="人事劳务" />
              </t-select>
            </t-form-item>
            <t-popconfirm content="确认清空画布所有组件？" @confirm="clearCanvas">
              <t-button size="small" theme="danger" variant="text" block>清空画布</t-button>
            </t-popconfirm>
          </t-form>
        </div>

        <div v-else-if="leftTab === 'snippets'" class="cs-left-body">
          <div class="cs-tip-small">点击一键插入企业标准法务条款</div>
          <div v-for="(sn, sIdx) in legalSnippets" :key="sIdx" class="cs-snippet-card" @click="insertSnippet(sn)">
            <strong>{{ sn.title }}</strong>
            <p>{{ sn.preview }}</p>
          </div>
        </div>

        <div v-else class="cs-left-body">
          <div class="cs-tip-small">点击定位对应组件（🔒 表示法务已锁定）</div>
          <div
            v-for="(blk, idx) in blocks"
            :key="blk.id"
            class="cs-outline-item"
            :class="{ active: selectedIdx === idx }"
            @click="focusBlock(idx)"
          >
            <span class="cs-outline-num">{{ idx + 1 }}</span>
            <span class="cs-outline-text">{{ blk.locked ? '🔒 ' : '' }}{{ blk.title || blockLabel(blk.type) }}</span>
            <span class="cs-outline-type">{{ blockLabel(blk.type) }}</span>
          </div>
        </div>
      </aside>

      <!-- 中间：A4 仿真纸张拖拽画布（794px 真实比例 + 自适应缩放零裁切） -->
      <main ref="canvasAreaRef" class="cs-canvas-area" @dragover.prevent @drop="onCanvasDrop">
        <component :is="'style'" v-if="pageSettings.globalCustomCss">{{ pageSettings.globalCustomCss }}</component>
        <div
          class="cs-paper-stage"
          :style="{
            width: `${Math.ceil(paperNaturalWidth * effectiveZoom)}px`,
            height: `${Math.ceil(paperNaturalHeight * effectiveZoom)}px`
          }"
        >
        <div
          ref="paperRef"
          class="cs-paper"
          :class="{ 'is-landscape': pageSettings.orientation === 'landscape' }"
          :style="{
            padding: `${pageSettings.padding || 48}px`,
            fontSize: `${pageSettings.fontSize || 14}px`,
            fontFamily: effectiveFontFamily,
            lineHeight: pageSettings.lineHeight || 1.8,
            transform: `scale(${effectiveZoom})`,
            transformOrigin: 'top left'
          }"
        >
          <!-- A4 分页参考虚线 -->
          <div v-if="pageSettings.showPageGuides && !immersivePreview" class="cs-page-guide" style="top: 1080px">
            <span>— 第 1 页参考底线 / 第 2 页起始 —</span>
          </div>
          <div v-if="pageSettings.showPageGuides && !immersivePreview" class="cs-page-guide" style="top: 2160px">
            <span>— 第 2 页参考底线 / 第 3 页起始 —</span>
          </div>

          <div v-if="pageSettings.headerText" class="cs-page-header">{{ renderText(pageSettings.headerText) }}</div>

          <!-- 单水印 / 全页平铺水印 -->
          <div
            v-if="pageSettings.watermark && !pageSettings.tileWatermark"
            class="cs-watermark"
            :style="{ opacity: (pageSettings.watermarkOpacity ?? 5) / 100 }"
          >
            {{ pageSettings.watermark }}
          </div>
          <div
            v-else-if="pageSettings.watermark && pageSettings.tileWatermark"
            class="cs-watermark-tiled"
            :style="{ opacity: (pageSettings.watermarkOpacity ?? 5) / 100 }"
          >
            <span v-for="n in 12" :key="n">{{ pageSettings.watermark }}</span>
          </div>

          <div v-if="blocks.length === 0" class="cs-empty-paper">
            <div style="font-size: 14px; font-weight: 600; color: #000000; margin-bottom: 8px">当前为空白合同画布</div>
            <div style="margin-bottom: 14px">从左侧点击或拖拽任意原子组件、自定义组件或业务积木到这里自由搭建</div>
            <div style="display: flex; justify-content: center; gap: 10px; flex-wrap: wrap">
              <t-button size="small" theme="primary" @click="openAiImportDialog">✨ 上传 PDF / Word，AI 自动拼装合同</t-button>
              <t-button size="small" variant="outline" @click="libraryVisible = true">📋 从模板库套用已有范本</t-button>
              <t-button v-if="hasLocalDraft" size="small" variant="outline" @click="restoreLocalDraft">♻ 恢复上次未保存草稿</t-button>
            </div>
          </div>

          <template v-for="(blk, idx) in blocks" :key="blk.id">
            <div
              v-if="viewMode === 'design' || evaluateShowWhen(blk.style?.showWhen)"
              :id="`cb-${blk.id}`"
              class="cs-block-wrap"
              :class="[
                {
                  'is-selected': viewMode === 'design' && !immersivePreview && selectedIdx === idx,
                  'is-design': viewMode === 'design' && !immersivePreview,
                  'is-locked': blk.locked,
                  'is-drag-over': dragOverIdx === idx,
                  'is-keep-together': blk.style?.keepTogether !== false,
                  'is-page-break-before': Boolean(blk.style?.pageBreakBefore),
                  'is-straddling': straddlingBlockIds.has(blk.id)
                },
                blk.style?.borderMode ? `border-${blk.style.borderMode}` : '',
                { 'is-cond-hidden': viewMode === 'design' && blk.style?.showWhen && !evaluateShowWhen(blk.style?.showWhen) }
              ]"
              :style="blockInlineStyle(blk)"
              :draggable="viewMode === 'design' && !immersivePreview && !blk.locked"
              @dragstart="onBlockDragStart(idx)"
              @dragover.prevent="dragOverIdx = idx"
              @dragleave="dragOverIdx === idx && (dragOverIdx = -1)"
              @drop.stop="onBlockDrop(idx)"
              @click="viewMode === 'design' && !immersivePreview && (selectedIdx = idx)"
              @dblclick="onBlockDblClick(idx)"
            >
              <div v-if="viewMode === 'design' && !immersivePreview" class="cs-block-toolbar" @click.stop>
                <div class="cs-block-tags">
                  <span class="cs-block-tag">{{ blk.locked ? '🔒 ' : '' }}{{ blockLabel(blk.type) }}</span>
                  <span v-if="blk.style?.keepTogether !== false" class="cs-keep-badge" title="打印时整体保持在同一页，绝不半截截断">防截断</span>
                  <span v-if="blk.style?.pageBreakBefore" class="cs-cond-badge">前换页</span>
                  <span v-if="straddlingBlockIds.has(blk.id)" class="cs-warn-badge">⚠ 跨页线：打印将整体顺延下页</span>
                  <span v-if="blk.style?.showWhen" class="cs-cond-badge">条件: {{ blk.style.showWhen }}</span>
                </div>
                <div class="cs-block-btns">
                  <button type="button" title="将此块一键保存为可复用自定义组件" @click="saveBlockAsComponent(blk)">存为组件</button>
                  <button type="button" :title="blk.locked ? '解锁' : '法务锁定防误改'" @click="blk.locked = !blk.locked; markDirty()">{{ blk.locked ? '🔓' : '🔒' }}</button>
                  <button type="button" :disabled="idx === 0 || blk.locked" @click="moveBlock(idx, -1)">↑</button>
                  <button type="button" :disabled="idx === blocks.length - 1 || blk.locked" @click="moveBlock(idx, 1)">↓</button>
                  <button type="button" @click="duplicateBlock(idx)">复制</button>
                  <button type="button" class="danger" :disabled="blk.locked" @click="removeBlock(idx)">删除</button>
                </div>
              </div>

              <!-- 超细原子 1: 自由多栏嵌套行容器（可自由拼装任何双栏/三栏抬头、开户行签章表等） -->
              <div
                v-if="blk.type === 'row_container'"
                class="cb-row-container"
                :class="{ 'has-outer-border': blk.outerBorder, 'has-inner-divider': blk.innerDivider }"
                :style="{ gridTemplateColumns: blk.colWidths || '1fr 1fr' }"
              >
                <div v-for="(col, cIdx) in blk.nestedCols || []" :key="cIdx" class="cb-row-col">
                  <div v-for="(child, chIdx) in col.items || []" :key="chIdx" class="cb-nested-atom">
                    <div v-if="child.kind === 'title'" class="cb-na-title" :style="{ textAlign: child.align || 'left' }" v-html="renderRichHtml(child.text)" />
                    <div v-else-if="child.kind === 'kv'" class="cb-na-kv">
                      <span class="cb-na-k" v-html="renderRichHtml(child.label)" />
                      <span class="cb-na-v" :class="{ 'is-underline': child.underline }" v-html="renderRichHtml(child.text)" />
                    </div>
                    <div v-else-if="child.kind === 'text'" class="cb-na-text" v-html="renderRichHtml(child.text)" />
                    <hr v-else-if="child.kind === 'line'" class="cb-na-line" />
                  </div>
                </div>
              </div>

              <!-- 超细原子 2: 支持单元格合并 (colspan) 的真·自由网格表 -->
              <div v-else-if="blk.type === 'rich_grid_table'" class="cb-table-block">
                <div v-if="blk.title" style="font-weight: 600; margin-bottom: 5px" v-html="renderRichHtml(blk.title)" />
                <table class="cb-table cb-rich-grid-tbl">
                  <tbody>
                    <tr v-for="(row, rIdx) in blk.gridRows || []" :key="rIdx">
                      <td
                        v-for="(cell, cIdx) in row"
                        :key="cIdx"
                        :colspan="cell.colspan || 1"
                        :style="{
                          textAlign: (cell.align || 'left') as any,
                          fontWeight: cell.bold ? 700 : 400,
                          backgroundColor: cell.bg || undefined
                        }"
                        v-html="renderRichHtml(cell.text)"
                      />
                    </tr>
                  </tbody>
                </table>
              </div>

              <!-- 超细原子 3: 行内混排流（固定文字 + 下划线填空槽 + 变量，任意组合） -->
              <div v-else-if="blk.type === 'inline_flow'" class="cb-inline-flow">
                <template v-for="(seg, sIdx) in blk.segments || []" :key="sIdx">
                  <span v-if="seg.kind === 'text'" :style="{ fontWeight: seg.bold ? 700 : 400 }" v-html="renderRichHtml(seg.text)" />
                  <span
                    v-else
                    class="cb-inline-slot"
                    :style="{ minWidth: `${seg.minWidth || 90}px` }"
                    v-html="renderRichHtml(seg.text)"
                  />
                </template>
              </div>

              <!-- 贸易 1: 无边框买卖方抬头 -->
              <div v-else-if="blk.type === 'trade_meta'" class="cb-trade-meta">
                <div class="cb-tm-left">
                  <div><strong>{{ renderText(blk.partyALabel || '卖方') }}：</strong><span v-html="renderRichHtml(blk.partyAName)" /></div>
                  <div style="margin-top: 14px"><strong>{{ renderText(blk.partyBLabel || '买方') }}：</strong><span v-html="renderRichHtml(blk.partyBName)" /></div>
                </div>
                <div class="cb-tm-right">
                  <div><strong>合同编号：</strong><span v-html="renderRichHtml(blk.contractNo)" /></div>
                  <div><strong>签订地点：</strong><span v-html="renderRichHtml(blk.signCity)" /></div>
                  <div><strong>签订时间：</strong><span v-html="renderRichHtml(blk.signDate)" /></div>
                </div>
              </div>

              <!-- 贸易 2: 大宗商品明细表（含合并合计行 colspan） -->
              <div v-else-if="blk.type === 'trade_table'" class="cb-table-block">
                <div v-if="blk.title" style="font-weight: 600; margin-bottom: 5px" v-html="renderRichHtml(blk.title)" />
                <table class="cb-table cb-trade-tbl">
                  <thead>
                    <tr><th v-for="(col, cIdx) in blk.tableHeaders || []" :key="cIdx" v-html="renderRichHtml(col)" /></tr>
                  </thead>
                  <tbody>
                    <tr v-for="(row, rIdx) in blk.tableCells || []" :key="rIdx">
                      <td v-for="(cell, cIdx) in row" :key="cIdx" v-html="renderRichHtml(cell)" />
                    </tr>
                    <tr v-if="blk.totalAmount">
                      <td style="font-weight: 600">总金额（人民币）</td>
                      <td :colspan="Math.max(1, (blk.tableHeaders?.length || 2) - 1)" style="text-align: center; font-weight: 700">
                        ￥<span v-html="renderRichHtml(blk.totalAmount)" />
                        <span v-if="rmbUpperFor(blk.totalAmount)" class="cb-rmb-upper">（{{ rmbUpperFor(blk.totalAmount) }}）</span>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>

              <!-- 贸易 3: 下划线填空条款行 -->
              <div v-else-if="blk.type === 'underline_field'" class="cb-underline-row">
                <span class="cb-ul-label" v-html="renderRichHtml(blk.title)" />
                <span class="cb-ul-val" v-html="renderRichHtml(blk.content)" />
              </div>

              <!-- 贸易 4: 多级子条款（点价/结算规则） -->
              <div v-else-if="blk.type === 'nested_clause'" class="cb-nested-clause">
                <div class="cb-nested-title" v-html="renderRichHtml(blk.title)" />
                <div v-for="(sub, sIdx) in blk.subItems || []" :key="sIdx" class="cb-nested-item" v-html="renderRichHtml(sub)" />
              </div>

              <!-- 贸易 5: 双栏开户行完整签章表 + 合同有效期限 -->
              <div v-else-if="blk.type === 'trade_signature'" class="cb-trade-sig-wrap">
                <table class="cb-table cb-trade-sig-tbl">
                  <tbody>
                    <tr><th style="width: 50%; text-align: center">卖　　　方</th><th style="width: 50%; text-align: center">买　　　方</th></tr>
                    <tr>
                      <td>
                        <div>卖方（章）：<span v-html="renderRichHtml(blk.sellerName)" /></div>
                        <div>住所：<span v-html="renderRichHtml(blk.sellerAddress)" /></div>
                        <div>法定代表人：</div>
                        <div>业务联系人：</div>
                        <div>电话：</div>
                        <div>开户银行：<span v-html="renderRichHtml(blk.sellerBank)" /></div>
                        <div>账号：<span v-html="renderRichHtml(blk.sellerAccount)" /></div>
                        <div>邮政编码：</div>
                      </td>
                      <td>
                        <div>买方（章）：<span v-html="renderRichHtml(blk.buyerName)" /></div>
                        <div>住所：<span v-html="renderRichHtml(blk.buyerAddress)" /></div>
                        <div>法定代表人：</div>
                        <div>业务联系人：</div>
                        <div>电话：</div>
                        <div>开户银行：<span v-html="renderRichHtml(blk.buyerBank)" /></div>
                        <div>账号：<span v-html="renderRichHtml(blk.buyerAccount)" /></div>
                        <div>邮政编码：</div>
                      </td>
                    </tr>
                  </tbody>
                </table>
                <div class="cb-valid-bar">
                  合同有效期限
                  <span class="cb-valid-line" v-html="renderRichHtml(blk.validFrom)" />
                  至
                  <span class="cb-valid-line" v-html="renderRichHtml(blk.validTo)" />
                </div>
              </div>

              <!-- 原子: 自动目录 (TOC) -->
              <div v-else-if="blk.type === 'toc'" class="cb-toc">
                <h4>{{ renderText(blk.title || '合同条款目录') }}</h4>
                <div v-for="(h, hIdx) in computedTocItems" :key="hIdx" class="cb-toc-row">
                  <span>{{ hIdx + 1 }}. {{ h }}</span>
                  <span class="cb-toc-dots" />
                </div>
              </div>

              <!-- 原子: 自由多栏容器 (2栏/3栏) -->
              <div
                v-else-if="blk.type === 'multi_col'"
                class="cb-multicol"
                :style="{ gridTemplateColumns: `repeat(${blk.columns || 2}, minmax(0, 1fr))` }"
              >
                <div v-for="(col, cIdx) in blk.colBoxes || []" :key="cIdx" class="cb-multicol-box">
                  <strong v-if="col.title" v-html="renderRichHtml(col.title)" />
                  <p v-html="renderRichHtml(col.content)" />
                </div>
              </div>

              <!-- 原子: 防伪验真码 / 二维码卡片 -->
              <div v-else-if="blk.type === 'qrcode'" class="cb-qr-card">
                <svg class="cb-qr-svg" viewBox="0 0 64 64">
                  <rect width="64" height="64" fill="#fff" stroke="#0f172a" stroke-width="2" />
                  <rect x="6" y="6" width="16" height="16" fill="#0f172a" />
                  <rect x="9" y="9" width="10" height="10" fill="#fff" />
                  <rect x="12" y="12" width="4" height="4" fill="#0f172a" />
                  <rect x="42" y="6" width="16" height="16" fill="#0f172a" />
                  <rect x="45" y="9" width="10" height="10" fill="#fff" />
                  <rect x="48" y="12" width="4" height="4" fill="#0f172a" />
                  <rect x="6" y="42" width="16" height="16" fill="#0f172a" />
                  <rect x="9" y="45" width="10" height="10" fill="#fff" />
                  <rect x="12" y="48" width="4" height="4" fill="#0f172a" />
                  <rect x="28" y="28" width="8" height="8" fill="#0f172a" />
                  <rect x="42" y="30" width="6" height="6" fill="#0f172a" />
                  <rect x="30" y="44" width="10" height="6" fill="#0f172a" />
                  <rect x="46" y="44" width="10" height="10" fill="#0f172a" />
                </svg>
                <div class="cb-qr-meta">
                  <strong v-html="renderRichHtml(blk.title || '电子合同防伪验真码')" />
                  <div>合同编号：<span v-html="renderRichHtml(blk.subtitle || '{{contractNo}}')" /></div>
                  <div class="cb-qr-tip">扫码或凭编号在 YoosooRAG 审计中心核验原文哈希</div>
                </div>
              </div>

              <!-- 原子: 独立标题 -->
              <div v-else-if="blk.type === 'heading'" class="cb-atomic-heading" :class="`lvl-${blk.level || 'h2'}`">
                <span v-html="renderRichHtml(blk.title || '独立标题')" />
              </div>

              <!-- 原子: 自由文本段落 -->
              <div
                v-else-if="blk.type === 'paragraph'"
                class="cb-atomic-para"
                :class="{ 'is-indent': blk.indent !== false, 'is-bold': blk.bold, 'is-italic': blk.italic }"
                v-html="renderRichHtml(blk.content)"
              />

              <!-- 原子: 自由键值栅格 -->
              <div
                v-else-if="blk.type === 'kv_grid'"
                class="cb-kv-grid"
                :style="{ gridTemplateColumns: `repeat(${blk.columns || 2}, minmax(0, 1fr))` }"
              >
                <div v-for="(item, kIdx) in blk.kvItems || []" :key="kIdx" class="cb-kv-cell">
                  <span class="cb-kv-label" v-html="renderRichHtml(item.label)" />
                  <span class="cb-kv-val" v-html="renderRichHtml(item.value)" />
                </div>
              </div>

              <!-- 原子: 自由动态表格 -->
              <div v-else-if="blk.type === 'custom_table'" class="cb-table-block">
                <h3 v-if="blk.title" v-html="renderRichHtml(blk.title)" />
                <table class="cb-table">
                  <thead>
                    <tr>
                      <th v-for="(col, cIdx) in blk.tableHeaders || []" :key="cIdx" v-html="renderRichHtml(col)" />
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="(row, rIdx) in blk.tableCells || []" :key="rIdx">
                      <td v-for="(cell, cIdx) in row" :key="cIdx" v-html="renderRichHtml(cell)" />
                    </tr>
                  </tbody>
                </table>
              </div>

              <!-- 原子: 勾选框 -->
              <div v-else-if="blk.type === 'checkbox_group'" class="cb-checkbox-group">
                <strong v-if="blk.title" v-html="renderRichHtml(blk.title)" />
                <div class="cb-checks-row">
                  <label
                    v-for="(opt, oIdx) in blk.checkOptions || []"
                    :key="oIdx"
                    class="cb-check-item"
                    @click.stop="opt.checked = !opt.checked; markDirty()"
                  >
                    <span class="cb-check-box">{{ opt.checked ? '☑' : '☐' }}</span>
                    <span v-html="renderRichHtml(opt.label)" />
                  </label>
                </div>
              </div>

              <!-- 原子: 手写签名 / 印章图 -->
              <div v-else-if="blk.type === 'hand_sign'" class="cb-handsign-block">
                <div class="cb-handsign-label" v-html="renderRichHtml(blk.title || '电子手写签名 / 印章区')" />
                <img v-if="blk.imageDataUrl" :src="blk.imageDataUrl" alt="签名或印章" class="cb-handsign-img" />
                <div v-else class="cb-handsign-empty">点击右侧「打开手写签名板」或「上传印章/Logo」嵌入图片</div>
              </div>

              <!-- 原子: 留白 / 分页 -->
              <div v-else-if="blk.type === 'spacer'" class="cb-spacer" :style="{ height: `${blk.spacerHeight || 28}px` }">
                <span v-if="viewMode === 'design' && !immersivePreview">空白间距 ({{ blk.spacerHeight || 28 }}px)</span>
              </div>
              <div v-else-if="blk.type === 'page_break'" class="cb-page-break">
                <span v-if="viewMode === 'design' && !immersivePreview">✂ 强制分页符（打印 / 导出 PDF 时在此换页）</span>
              </div>

              <!-- 业务组件 -->
              <div v-else-if="blk.type === 'header'" class="cb-header" :style="{ textAlign: blk.align || 'center' }">
                <h1 v-html="renderRichHtml(blk.title)" />
                <p v-if="blk.subtitle" v-html="renderRichHtml(blk.subtitle)" />
              </div>

              <div v-else-if="blk.type === 'parties'" class="cb-parties">
                <div class="cb-party-box">
                  <div class="cb-party-label" v-html="renderRichHtml(blk.partyALabel || '甲方')" />
                  <div class="cb-party-name" v-html="renderRichHtml(blk.partyAName)" />
                  <div class="cb-party-sub" v-html="renderRichHtml(blk.partyAContact)" />
                </div>
                <div class="cb-party-box">
                  <div class="cb-party-label" v-html="renderRichHtml(blk.partyBLabel || '乙方')" />
                  <div class="cb-party-name" v-html="renderRichHtml(blk.partyBName)" />
                  <div class="cb-party-sub" v-html="renderRichHtml(blk.partyBContact)" />
                </div>
              </div>

              <div v-else-if="blk.type === 'clause' || blk.type === 'nda_ip' || blk.type === 'dispute'" class="cb-clause">
                <h3 v-html="renderRichHtml(blk.title)" />
                <p v-html="renderRichHtml(blk.content)" />
              </div>

              <div v-else-if="blk.type === 'amount_table' || blk.type === 'attachment_list'" class="cb-table-block">
                <h3 v-html="renderRichHtml(blk.title)" />
                <div v-if="blk.type === 'amount_table' && blk.totalAmount" class="cb-total-line">
                  合同总金额（含税）：<strong>¥ <span v-html="renderRichHtml(blk.totalAmount)" /></strong>
                  <span v-if="rmbUpperFor(blk.totalAmount)" class="cb-rmb-upper">（人民币大写：{{ rmbUpperFor(blk.totalAmount) }}）</span>
                  <span v-if="amountTableSum(blk) > 0" class="cb-sum-check">
                    · 明细数值合计 ¥{{ amountTableSum(blk).toLocaleString('zh-CN', { minimumFractionDigits: 2 }) }}
                  </span>
                </div>
                <table class="cb-table">
                  <thead>
                    <tr v-if="blk.type === 'amount_table'">
                      <th>项目 / 付款阶段</th><th>比例 / 数量</th><th>触发条件 / 规格说明</th><th>结算金额</th>
                    </tr>
                    <tr v-else>
                      <th>附件名称</th><th>要求</th><th>效力说明</th><th>备注</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="(r, rIdx) in blk.rows || []" :key="rIdx">
                      <td v-html="renderRichHtml(r.stage)" />
                      <td v-html="renderRichHtml(r.ratio)" />
                      <td v-html="renderRichHtml(r.condition)" />
                      <td v-html="renderRichHtml(r.amount)" />
                    </tr>
                  </tbody>
                </table>
              </div>

              <div v-else-if="blk.type === 'callout'" class="cb-callout">
                <strong v-html="renderRichHtml(blk.title || '法务合规提示')" />
                <p v-html="renderRichHtml(blk.content)" />
              </div>

              <hr v-else-if="blk.type === 'divider'" class="cb-divider" />

              <div v-else-if="blk.type === 'signature'" class="cb-signature">
                <div class="cb-sig-col">
                  <div class="cb-sig-title" v-html="renderRichHtml(blk.partyALabel || '甲方（盖章）')" />
                  <div class="cb-sig-line">授权代表签字：__________________</div>
                  <div class="cb-sig-line">日期：<span v-html="renderRichHtml(blk.signDate || '待填写日期')" /></div>
                  <!-- 自定义文字的环绕公司红章 SVG -->
                  <svg v-if="pageSettings.showSeal" class="cb-seal-svg" viewBox="0 0 140 140">
                    <defs>
                      <path id="sealArc" d="M 22,70 A 48,48 0 1,1 118,70" />
                    </defs>
                    <circle cx="70" cy="70" r="64" fill="none" stroke="#dc2626" stroke-width="3.2" opacity="0.82" />
                    <circle cx="70" cy="70" r="58" fill="none" stroke="#dc2626" stroke-width="1" opacity="0.65" />
                    <text fill="#dc2626" font-size="11.5" font-weight="700" opacity="0.88">
                      <textPath href="#sealArc" startOffset="50%" text-anchor="middle">
                        {{ sealCompanyName }}
                      </textPath>
                    </text>
                    <text x="70" y="74" text-anchor="middle" fill="#dc2626" font-size="24" opacity="0.82">★</text>
                    <text x="70" y="106" text-anchor="middle" fill="#dc2626" font-size="11" font-weight="700" opacity="0.88">
                      {{ pageSettings.sealSubText || '合同专用章' }}
                    </text>
                  </svg>
                </div>
                <div class="cb-sig-col">
                  <div class="cb-sig-title" v-html="renderRichHtml(blk.partyBLabel || '乙方（盖章）')" />
                  <div class="cb-sig-line">授权代表签字：__________________</div>
                  <div class="cb-sig-line">日期：<span v-html="renderRichHtml(blk.signDate || '待填写日期')" /></div>
                </div>
              </div>
            </div>
          </template>

          <div v-if="pageSettings.footerText" class="cs-page-footer">{{ renderText(pageSettings.footerText) }}</div>
        </div>
        </div>
      </main>

      <!-- 右侧属性 & 数据源 & 自定义字体面板 -->
      <aside v-show="!immersivePreview && !rightCollapsed" class="cs-inspector">
        <div class="cs-seg-tabs">
          <button type="button" :class="{ active: rightTab === 'block' }" @click="rightTab = 'block'">属性</button>
          <button type="button" :class="{ active: rightTab === 'vars' }" @click="rightTab = 'vars'">变量({{ variables.length }})</button>
          <button type="button" :class="{ active: rightTab === 'data' }" @click="rightTab = 'data'">数据排版</button>
        </div>

        <!-- Tab 1: 区块属性 + 独立块级样式/字体/调色 -->
        <div v-if="rightTab === 'block'" class="cs-inspector-body">
          <template v-if="selectedBlock">
            <t-form label-align="top" size="small">
              <t-form-item v-if="!['parties', 'divider', 'signature', 'paragraph', 'kv_grid', 'spacer', 'page_break', 'multi_col'].includes(selectedBlock.type)" label="区块标题">
                <t-input v-model="selectedBlock.title" @change="markDirty" />
              </t-form-item>

              <template v-if="selectedBlock.type === 'row_container'">
                <t-form-item label="列宽比例（CSS Grid，如 1fr 1fr / 60% 40% / 1fr 1fr 1fr）">
                  <t-input v-model="selectedBlock.colWidths" size="small" @change="markDirty" />
                </t-form-item>
                <div class="cs-row-2" style="margin-bottom: 8px">
                  <t-checkbox v-model="selectedBlock.outerBorder">显示外边框</t-checkbox>
                  <t-checkbox v-model="selectedBlock.innerDivider">显示栏间竖线</t-checkbox>
                </div>
                <div class="cs-rows-head">
                  <span>分栏配置 ({{ selectedBlock.nestedCols?.length || 0 }} 栏)</span>
                  <t-button size="small" variant="text" theme="primary" @click="addNestedCol(selectedBlock)">+ 加一栏</t-button>
                </div>
                <div v-for="(col, cIdx) in selectedBlock.nestedCols || []" :key="cIdx" class="cs-row-card">
                  <div class="cs-rows-head">
                    <span>第 {{ cIdx + 1 }} 栏子元素</span>
                    <div>
                      <t-button size="small" variant="text" theme="primary" @click="col.items.push({ kind: 'kv', label: '字段：', text: '{{var}}', underline: false })">+ 键值行</t-button>
                      <t-button size="small" variant="text" @click="col.items.push({ kind: 'title', text: '栏标题', align: 'center' })">+ 标题</t-button>
                      <t-button size="small" variant="text" theme="danger" :disabled="(selectedBlock.nestedCols?.length || 0) <= 1" @click="selectedBlock.nestedCols?.splice(cIdx, 1)">删栏</t-button>
                    </div>
                  </div>
                  <div v-for="(ch, chIdx) in col.items" :key="chIdx" class="cs-sub-atom-edit">
                    <div class="cs-row-2">
                      <t-input v-if="ch.kind === 'kv'" v-model="ch.label" size="small" placeholder="标签" />
                      <t-input v-model="ch.text" size="small" placeholder="固定字或 {{变量}}" />
                    </div>
                    <div class="cs-sub-atom-ops">
                      <t-checkbox v-if="ch.kind === 'kv'" v-model="ch.underline">下划线</t-checkbox>
                      <t-button size="small" variant="text" theme="danger" @click="col.items.splice(chIdx, 1)">移除</t-button>
                    </div>
                  </div>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'rich_grid_table'">
                <div class="cs-rows-head">
                  <span>自由合并网格行 ({{ selectedBlock.gridRows?.length || 0 }} 行)</span>
                  <t-button size="small" variant="text" theme="primary" @click="selectedBlock.gridRows?.push([{ text: '新单元格', colspan: 1, align: 'left' }, { text: '', colspan: 1, align: 'left' }])">+ 加一行</t-button>
                </div>
                <div v-for="(row, rIdx) in selectedBlock.gridRows || []" :key="rIdx" class="cs-row-card">
                  <div class="cs-rows-head">
                    <span>第 {{ rIdx + 1 }} 行 ({{ row.length }} 格)</span>
                    <div>
                      <t-button size="small" variant="text" theme="primary" @click="row.push({ text: '', colspan: 1, align: 'left' })">+ 加格</t-button>
                      <t-button size="small" variant="text" theme="danger" @click="selectedBlock.gridRows?.splice(rIdx, 1)">删行</t-button>
                    </div>
                  </div>
                  <div v-for="(cell, cIdx) in row" :key="cIdx" class="cs-sub-atom-edit">
                    <t-input v-model="cell.text" size="small" placeholder="文本或 {{变量}}" />
                    <div class="cs-row-3" style="margin-top: 4px; align-items: center">
                      <span style="font-size: 11px">跨列:</span>
                      <t-input-number v-model="cell.colspan" :min="1" :max="12" size="small" theme="normal" style="width: 64px" />
                      <t-checkbox v-model="cell.bold">加粗</t-checkbox>
                      <t-select v-model="cell.align" size="small" style="width: 72px">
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
                <div class="cs-rows-head">
                  <span>行内片段 ({{ selectedBlock.segments?.length || 0 }})</span>
                  <div>
                    <t-button size="small" variant="text" theme="primary" @click="selectedBlock.segments?.push({ kind: 'text', text: '固定文字' })">+ 固定字</t-button>
                    <t-button size="small" variant="text" theme="warning" @click="selectedBlock.segments?.push({ kind: 'slot', text: '{{var}}', minWidth: 100 })">+ 下划线槽</t-button>
                  </div>
                </div>
                <div v-for="(seg, sIdx) in selectedBlock.segments || []" :key="sIdx" class="cs-row-card">
                  <div class="cs-row-2">
                    <t-tag size="small" variant="light" :theme="seg.kind === 'slot' ? 'warning' : 'default'">
                      {{ seg.kind === 'slot' ? '下划线填空槽' : '固定文字' }}
                    </t-tag>
                    <t-input-number v-if="seg.kind === 'slot'" v-model="seg.minWidth" :min="40" :max="400" size="small" theme="normal" placeholder="最小宽度" />
                    <t-checkbox v-else v-model="seg.bold">加粗</t-checkbox>
                  </div>
                  <t-input v-model="seg.text" size="small" placeholder="内容或 {{变量}}" />
                  <t-button size="small" variant="text" theme="danger" @click="selectedBlock.segments?.splice(sIdx, 1)">移除</t-button>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'trade_meta'">
                <t-form-item label="卖方称谓"><t-input v-model="selectedBlock.partyALabel" /></t-form-item>
                <t-form-item label="卖方全称"><t-input v-model="selectedBlock.partyAName" /></t-form-item>
                <t-form-item label="买方称谓"><t-input v-model="selectedBlock.partyBLabel" /></t-form-item>
                <t-form-item label="买方全称"><t-input v-model="selectedBlock.partyBName" /></t-form-item>
                <t-form-item label="合同编号"><t-input v-model="selectedBlock.contractNo" /></t-form-item>
                <t-form-item label="签订地点"><t-input v-model="selectedBlock.signCity" /></t-form-item>
                <t-form-item label="签订时间"><t-input v-model="selectedBlock.signDate" /></t-form-item>
              </template>

              <template v-else-if="selectedBlock.type === 'trade_table'">
                <t-form-item label="总金额（合并行）"><t-input v-model="selectedBlock.totalAmount" /></t-form-item>
                <div class="cs-rows-head">
                  <span>列定义 ({{ selectedBlock.tableHeaders?.length || 0 }} 列)</span>
                  <t-button size="small" variant="text" theme="primary" @click="addCustomTableColumn(selectedBlock)">+ 加列</t-button>
                </div>
                <div class="cs-col-chips">
                  <div v-for="(_h, cIdx) in selectedBlock.tableHeaders || []" :key="cIdx" class="cs-col-edit">
                    <t-input v-model="selectedBlock.tableHeaders![cIdx]" size="small" />
                    <t-button size="small" variant="text" theme="danger" :disabled="(selectedBlock.tableHeaders?.length || 0) <= 1" @click="removeCustomTableColumn(selectedBlock, cIdx)">×</t-button>
                  </div>
                </div>
                <div class="cs-rows-head" style="margin-top: 8px">
                  <span>商品行 ({{ selectedBlock.tableCells?.length || 0 }} 行)</span>
                  <t-button size="small" variant="text" theme="primary" @click="addCustomTableRow(selectedBlock)">+ 加行</t-button>
                </div>
                <div v-for="(row, rIdx) in selectedBlock.tableCells || []" :key="rIdx" class="cs-row-card">
                  <div v-for="(_cell, cIdx) in row" :key="cIdx">
                    <t-input v-model="row[cIdx]" size="small" :placeholder="selectedBlock.tableHeaders?.[cIdx] || `列${cIdx + 1}`" />
                  </div>
                  <t-button size="small" variant="text" theme="danger" @click="selectedBlock.tableCells?.splice(rIdx, 1)">删行</t-button>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'underline_field'">
                <t-form-item label="下划线填空内容（支持 {{变量}}）">
                  <t-textarea v-model="selectedBlock.content" :autosize="{ minRows: 3, maxRows: 7 }" @change="markDirty" />
                </t-form-item>
              </template>

              <template v-else-if="selectedBlock.type === 'nested_clause'">
                <div class="cs-rows-head">
                  <span>子条款条目 ({{ selectedBlock.subItems?.length || 0 }})</span>
                  <t-button size="small" variant="text" theme="primary" @click="selectedBlock.subItems?.push('新子条款内容...')">+ 新增子条</t-button>
                </div>
                <div v-for="(_sub, sIdx) in selectedBlock.subItems || []" :key="sIdx" class="cs-row-card">
                  <t-textarea v-model="selectedBlock.subItems![sIdx]" :autosize="{ minRows: 2, maxRows: 5 }" />
                  <t-button size="small" variant="text" theme="danger" @click="selectedBlock.subItems?.splice(sIdx, 1)">删除</t-button>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'trade_signature'">
                <t-form-item label="卖方名称"><t-input v-model="selectedBlock.sellerName" /></t-form-item>
                <t-form-item label="卖方住所"><t-input v-model="selectedBlock.sellerAddress" /></t-form-item>
                <t-form-item label="卖方开户行"><t-input v-model="selectedBlock.sellerBank" /></t-form-item>
                <t-form-item label="卖方账号"><t-input v-model="selectedBlock.sellerAccount" /></t-form-item>
                <t-form-item label="买方名称"><t-input v-model="selectedBlock.buyerName" /></t-form-item>
                <t-form-item label="买方住所"><t-input v-model="selectedBlock.buyerAddress" /></t-form-item>
                <t-form-item label="买方开户行"><t-input v-model="selectedBlock.buyerBank" /></t-form-item>
                <t-form-item label="买方账号"><t-input v-model="selectedBlock.buyerAccount" /></t-form-item>
                <div class="cs-row-2">
                  <t-form-item label="有效起期"><t-input v-model="selectedBlock.validFrom" /></t-form-item>
                  <t-form-item label="有效止期"><t-input v-model="selectedBlock.validTo" /></t-form-item>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'multi_col'">
                <t-form-item label="分栏数量">
                  <t-radio-group v-model="selectedBlock.columns" variant="default-filled" size="small" @change="syncMultiColBoxes(selectedBlock)">
                    <t-radio-button :value="2">2 栏</t-radio-button>
                    <t-radio-button :value="3">3 栏</t-radio-button>
                  </t-radio-group>
                </t-form-item>
                <div v-for="(box, bIdx) in selectedBlock.colBoxes || []" :key="bIdx" class="cs-row-card">
                  <t-input v-model="box.title" size="small" :placeholder="`第 ${bIdx + 1} 栏标题`" />
                  <t-textarea v-model="box.content" :autosize="{ minRows: 2, maxRows: 5 }" :placeholder="`第 ${bIdx + 1} 栏内容（支持 {{变量}}）`" />
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'qrcode'">
                <t-form-item label="绑定合同编号变量"><t-input v-model="selectedBlock.subtitle" /></t-form-item>
              </template>

              <template v-else-if="selectedBlock.type === 'heading'">
                <t-form-item label="标题级别">
                  <t-radio-group v-model="selectedBlock.level" variant="default-filled" size="small">
                    <t-radio-button value="h1">H1 主标题</t-radio-button>
                    <t-radio-button value="h2">H2 章节</t-radio-button>
                    <t-radio-button value="h3">H3 子标题</t-radio-button>
                  </t-radio-group>
                </t-form-item>
              </template>

              <template v-else-if="selectedBlock.type === 'paragraph'">
                <t-form-item label="正文内容（固定文字 + {{变量}} 混排）">
                  <t-textarea v-model="selectedBlock.content" :autosize="{ minRows: 4, maxRows: 8 }" @change="markDirty" />
                </t-form-item>
                <div class="cs-row-3">
                  <t-checkbox v-model="selectedBlock.indent">首行缩进</t-checkbox>
                  <t-checkbox v-model="selectedBlock.bold">加粗</t-checkbox>
                  <t-checkbox v-model="selectedBlock.italic">斜体</t-checkbox>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'kv_grid'">
                <t-form-item label="列数">
                  <t-radio-group v-model="selectedBlock.columns" variant="default-filled" size="small">
                    <t-radio-button :value="1">1列</t-radio-button>
                    <t-radio-button :value="2">2列</t-radio-button>
                    <t-radio-button :value="3">3列</t-radio-button>
                  </t-radio-group>
                </t-form-item>
                <div class="cs-rows-head">
                  <span>键值项 ({{ selectedBlock.kvItems?.length || 0 }})</span>
                  <t-button size="small" variant="text" theme="primary" @click="selectedBlock.kvItems?.push({ label: '新字段', value: '{{var}}' })">+ 新增</t-button>
                </div>
                <div v-for="(kv, kIdx) in selectedBlock.kvItems || []" :key="kIdx" class="cs-row-card">
                  <div class="cs-row-2">
                    <t-input v-model="kv.label" size="small" placeholder="字段名" />
                    <t-input v-model="kv.value" size="small" placeholder="值或{{变量}}" />
                  </div>
                  <t-button size="small" variant="text" theme="danger" @click="selectedBlock.kvItems?.splice(kIdx, 1)">删除</t-button>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'custom_table'">
                <div class="cs-rows-head">
                  <span>列定义 ({{ selectedBlock.tableHeaders?.length || 0 }} 列)</span>
                  <t-button size="small" variant="text" theme="primary" @click="addCustomTableColumn(selectedBlock)">+ 加一列</t-button>
                </div>
                <div class="cs-col-chips">
                  <div v-for="(_h, cIdx) in selectedBlock.tableHeaders || []" :key="cIdx" class="cs-col-edit">
                    <t-input v-model="selectedBlock.tableHeaders![cIdx]" size="small" />
                    <t-button size="small" variant="text" theme="danger" :disabled="(selectedBlock.tableHeaders?.length || 0) <= 1" @click="removeCustomTableColumn(selectedBlock, cIdx)">×</t-button>
                  </div>
                </div>
                <div class="cs-rows-head" style="margin-top: 8px">
                  <span>数据行 ({{ selectedBlock.tableCells?.length || 0 }} 行)</span>
                  <t-button size="small" variant="text" theme="primary" @click="addCustomTableRow(selectedBlock)">+ 加一行</t-button>
                </div>
                <div v-for="(row, rIdx) in selectedBlock.tableCells || []" :key="rIdx" class="cs-row-card">
                  <div v-for="(_cell, cIdx) in row" :key="cIdx">
                    <t-input v-model="row[cIdx]" size="small" :placeholder="selectedBlock.tableHeaders?.[cIdx] || `列${cIdx + 1}`" />
                  </div>
                  <t-button size="small" variant="text" theme="danger" @click="selectedBlock.tableCells?.splice(rIdx, 1)">删行</t-button>
                </div>
                <t-button v-if="lastDatasetRows.length > 0" size="small" theme="success" variant="outline" block @click="fillCustomTableFromDataset(selectedBlock)">
                  ⚡ 将 SQL/API 多行数据 ({{ lastDatasetRows.length }}行) 一键灌入此表
                </t-button>
              </template>

              <template v-else-if="selectedBlock.type === 'checkbox_group'">
                <div class="cs-rows-head">
                  <span>勾选项</span>
                  <t-button size="small" variant="text" theme="primary" @click="selectedBlock.checkOptions?.push({ label: '新选项', checked: false })">+ 新增</t-button>
                </div>
                <div v-for="(opt, oIdx) in selectedBlock.checkOptions || []" :key="oIdx" class="cs-row-card">
                  <div class="cs-row-2">
                    <t-input v-model="opt.label" size="small" />
                    <t-checkbox v-model="opt.checked">默认勾选</t-checkbox>
                  </div>
                  <t-button size="small" variant="text" theme="danger" @click="selectedBlock.checkOptions?.splice(oIdx, 1)">删除</t-button>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'hand_sign'">
                <div class="cs-polish-btns" style="margin-bottom: 10px">
                  <t-button size="small" theme="primary" @click="openSignPad">✍ 手写签名板</t-button>
                  <t-button size="small" variant="outline" @click="triggerSignImgUpload">🖼 上传印章/Logo</t-button>
                  <t-button v-if="selectedBlock.imageDataUrl" size="small" theme="danger" variant="text" @click="selectedBlock.imageDataUrl = ''">清除</t-button>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'spacer'">
                <t-form-item label="留白高度 (px)">
                  <t-input-number v-model="selectedBlock.spacerHeight" :min="8" :max="200" theme="normal" style="width: 100%" />
                </t-form-item>
              </template>

              <template v-else-if="selectedBlock.type === 'header'">
                <t-form-item label="副标题"><t-input v-model="selectedBlock.subtitle" @change="markDirty" /></t-form-item>
                <t-form-item label="对齐">
                  <t-radio-group v-model="selectedBlock.align" variant="default-filled" size="small">
                    <t-radio-button value="left">居左</t-radio-button>
                    <t-radio-button value="center">居中</t-radio-button>
                  </t-radio-group>
                </t-form-item>
              </template>

              <template v-else-if="selectedBlock.type === 'parties'">
                <t-form-item label="甲方称谓"><t-input v-model="selectedBlock.partyALabel" /></t-form-item>
                <t-form-item label="甲方名称"><t-input v-model="selectedBlock.partyAName" /></t-form-item>
                <t-form-item label="甲方代表"><t-input v-model="selectedBlock.partyAContact" /></t-form-item>
                <t-form-item label="乙方称谓"><t-input v-model="selectedBlock.partyBLabel" /></t-form-item>
                <t-form-item label="乙方名称"><t-input v-model="selectedBlock.partyBName" /></t-form-item>
                <t-form-item label="乙方代表"><t-input v-model="selectedBlock.partyBContact" /></t-form-item>
              </template>

              <template v-else-if="['clause', 'nda_ip', 'dispute', 'callout'].includes(selectedBlock.type)">
                <t-form-item label="条款正文（固定文字 + {{变量}}）">
                  <t-textarea v-model="selectedBlock.content" :autosize="{ minRows: 5, maxRows: 9 }" @change="markDirty" />
                </t-form-item>
                <div class="cs-ai-polish-box">
                  <div class="cs-mini-label">✨ AI 法务润色</div>
                  <div class="cs-polish-btns">
                    <t-button size="small" variant="outline" :loading="polishingMode === 'RIGOROUS'" @click="polishSelectedBlock('RIGOROUS')">法务严谨化</t-button>
                    <t-button size="small" variant="outline" :loading="polishingMode === 'PROTECT_A'" @click="polishSelectedBlock('PROTECT_A')">甲方风控</t-button>
                    <t-button size="small" variant="outline" :loading="polishingMode === 'CONCISE'" @click="polishSelectedBlock('CONCISE')">精简</t-button>
                    <t-button size="small" variant="outline" :loading="polishingMode === 'GENERATE'" @click="polishSelectedBlock('GENERATE')">AI生成</t-button>
                  </div>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'amount_table' || selectedBlock.type === 'attachment_list'">
                <t-form-item v-if="selectedBlock.type === 'amount_table'" label="总金额表达式">
                  <t-input v-model="selectedBlock.totalAmount" />
                </t-form-item>
                <div class="cs-rows-head">
                  <span>明细行 ({{ selectedBlock.rows?.length || 0 }})</span>
                  <t-button size="small" variant="text" theme="primary" @click="addTableRow(selectedBlock)">+ 新增行</t-button>
                </div>
                <div v-for="(r, rIdx) in selectedBlock.rows || []" :key="rIdx" class="cs-row-card">
                  <t-input v-model="r.stage" size="small" placeholder="阶段/品名" />
                  <div class="cs-row-2">
                    <t-input v-model="r.ratio" size="small" placeholder="比例/数量" />
                    <t-input v-model="r.amount" size="small" placeholder="金额/备注" />
                  </div>
                  <t-input v-model="r.condition" size="small" placeholder="说明" />
                  <t-button size="small" variant="text" theme="danger" @click="selectedBlock.rows?.splice(rIdx, 1)">删除</t-button>
                </div>
              </template>

              <template v-else-if="selectedBlock.type === 'signature'">
                <t-form-item label="左侧签章标题"><t-input v-model="selectedBlock.partyALabel" /></t-form-item>
                <t-form-item label="右侧签章标题"><t-input v-model="selectedBlock.partyBLabel" /></t-form-item>
                <t-form-item label="签订日期表达式"><t-input v-model="selectedBlock.signDate" /></t-form-item>
              </template>

              <div v-if="['paragraph', 'clause', 'nda_ip', 'dispute', 'callout'].includes(selectedBlock.type) && variables.length > 0" class="cs-var-chips-box">
                <div class="cs-mini-label">点击插入变量占位符：</div>
                <div class="cs-var-chips">
                  <button v-for="v in variables" :key="v.key" type="button" class="cs-var-chip" @click="appendVarToSelectedContent(v.key)">
                    + {{ v.label || v.key }}
                  </button>
                </div>
              </div>

              <!-- 块级独立排版、字体与配色 -->
              <div class="cs-divider-title">🎨 块级独立字体、配色 & 条件显隐</div>
              <t-form-item label="块级独立字体（留空继承全局）">
                <t-select :value="ensureStyle(selectedBlock).fontFamily || ''" size="small" clearable @change="(v: any) => (ensureStyle(selectedBlock).fontFamily = String(v || ''))">
                  <t-option v-for="f in fontOptions" :key="f.value" :value="f.value" :label="f.label" />
                </t-select>
              </t-form-item>
              <div class="cs-row-2">
                <t-form-item label="对齐">
                  <t-select :value="ensureStyle(selectedBlock).textAlign || ''" size="small" @change="(v: any) => (ensureStyle(selectedBlock).textAlign = String(v || ''))">
                    <t-option value="" label="默认" />
                    <t-option value="left" label="左对齐" />
                    <t-option value="center" label="居中" />
                    <t-option value="right" label="右对齐" />
                    <t-option value="justify" label="两端对齐" />
                  </t-select>
                </t-form-item>
                <t-form-item label="边框风格">
                  <t-select :value="ensureStyle(selectedBlock).borderMode || 'none'" size="small" @change="(v: any) => (ensureStyle(selectedBlock).borderMode = String(v || 'none'))">
                    <t-option value="none" label="无边框" />
                    <t-option value="solid" label="实线框" />
                    <t-option value="dashed" label="虚线框" />
                    <t-option value="left" label="左竖线强调" />
                  </t-select>
                </t-form-item>
              </div>
              <div class="cs-row-2">
                <t-form-item label="文字颜色">
                  <input type="color" class="cs-color-picker" :value="ensureStyle(selectedBlock).color || '#000000'" @input="(e: any) => (ensureStyle(selectedBlock).color = e.target.value)" />
                </t-form-item>
                <t-form-item label="背景底色">
                  <input type="color" class="cs-color-picker" :value="ensureStyle(selectedBlock).backgroundColor || '#ffffff'" @input="(e: any) => (ensureStyle(selectedBlock).backgroundColor = e.target.value)" />
                </t-form-item>
              </div>
              <div class="cs-row-2">
                <t-form-item label="上边距 (px)">
                  <t-input-number :value="ensureStyle(selectedBlock).marginTop ?? 0" :min="0" :max="60" theme="normal" size="small" style="width: 100%" @change="(v: any) => (ensureStyle(selectedBlock).marginTop = Number(v))" />
                </t-form-item>
                <t-form-item label="下边距 (px)">
                  <t-input-number :value="ensureStyle(selectedBlock).marginBottom ?? 8" :min="0" :max="60" theme="normal" size="small" style="width: 100%" @change="(v: any) => (ensureStyle(selectedBlock).marginBottom = Number(v))" />
                </t-form-item>
              </div>
              <t-form-item label="条件显隐表达式（如 totalAmount > 50000）">
                <t-input :value="ensureStyle(selectedBlock).showWhen || ''" size="small" placeholder="留空表示始终显示" @change="(v: any) => (ensureStyle(selectedBlock).showWhen = String(v))" />
              </t-form-item>
              <div class="cs-row-2" style="margin-bottom: 8px">
                <t-checkbox
                  :checked="ensureStyle(selectedBlock).keepTogether !== false"
                  @change="(v: boolean) => { ensureStyle(selectedBlock).keepTogether = v; markDirty() }"
                >
                  防跨页截断 (整块打印)
                </t-checkbox>
                <t-checkbox
                  :checked="Boolean(ensureStyle(selectedBlock).pageBreakBefore)"
                  @change="(v: boolean) => { ensureStyle(selectedBlock).pageBreakBefore = v; markDirty() }"
                >
                  此组件前强制换页
                </t-checkbox>
              </div>
              <t-form-item label="块级自定义 CSS（高级自由样式，分号分隔）">
                <t-textarea
                  :value="ensureStyle(selectedBlock).customCss || ''"
                  :autosize="{ minRows: 2, maxRows: 4 }"
                  placeholder="如：letter-spacing: 1px; padding: 12px; border-radius: 6px;"
                  style="font-family: monospace; font-size: 11.5px"
                  @change="(v: any) => { ensureStyle(selectedBlock).customCss = String(v || ''); markDirty() }"
                />
              </t-form-item>
              <t-button size="small" variant="outline" block @click="openBlockJsonEditor">
                🔧 编辑当前块原始 JSON Schema（100% 深度定制）
              </t-button>
            </t-form>
          </template>
          <div v-else class="cs-empty-tip">点击或双击画布中任意组件即可编辑内容与独立样式</div>
        </div>

        <!-- Tab 2: 动态变量（5态：含 FORMULA 公式引擎） -->
        <div v-else-if="rightTab === 'vars'" class="cs-inspector-body">
          <div class="cs-vars-tip">
            支持 5 种变量来源：<strong>手工输入</strong> / <strong>固定常量</strong> / <strong>SQL联动</strong> / <strong>HTTP接口</strong> / <strong>公式计算</strong>。
          </div>
          <div v-for="(v, vIdx) in variables" :key="vIdx" class="cs-var-card" :class="{ 'is-missing': v.sourceType !== 'FORMULA' && !v.defaultValue && countVarUsage(v.key) > 0 }">
            <div class="cs-var-card-head">
              <t-tag size="small" variant="light" :theme="v.sourceType === 'SQL' ? 'success' : v.sourceType === 'API' ? 'warning' : v.sourceType === 'FORMULA' ? 'danger' : v.sourceType === 'FIXED' ? 'default' : 'primary'">
                {{ v.sourceType === 'SQL' ? 'SQL联动' : v.sourceType === 'API' ? 'HTTP接口' : v.sourceType === 'FORMULA' ? '公式计算' : v.sourceType === 'FIXED' ? '固定文字' : '手工输入' }}
              </t-tag>
              <span class="cs-var-ref">引用 {{ countVarUsage(v.key) }} 次</span>
              <t-button size="small" variant="text" theme="danger" @click="variables.splice(vIdx, 1)">移除</t-button>
            </div>
            <div class="cs-row-2">
              <t-input v-model="v.key" size="small" placeholder="key" @change="markDirty" />
              <t-input v-model="v.label" size="small" placeholder="中文标签" @change="markDirty" />
            </div>
            <t-select v-model="v.sourceType" size="small" @change="markDirty">
              <t-option value="MANUAL" label="手工输入（表单可编辑）" />
              <t-option value="FIXED" label="固定文字（企业常量锁定）" />
              <t-option value="SQL" label="SQL 数据库实时查询" />
              <t-option value="API" label="HTTP REST 接口实时拉取" />
              <t-option value="FORMULA" label="公式自动计算（四则 / RMB_UPPER）" />
            </t-select>
            <template v-if="v.sourceType === 'FORMULA'">
              <t-input v-model="v.formula" size="small" placeholder="如：quantity * unitPrice 或 RMB_UPPER(totalAmount)" style="font-family: monospace" @change="markDirty" />
              <div class="cs-formula-preview">实时结果：<strong>{{ resolvedVarMap[v.key] || '(待输入依赖变量)' }}</strong></div>
            </template>
            <template v-else-if="v.sourceType === 'API' || v.sourceType === 'SQL'">
              <div class="cs-row-2">
                <t-select v-model="v.datasetId" size="small" clearable placeholder="绑定共享数据集" @change="markDirty">
                  <t-option
                    v-for="ds in pageSettings.datasets"
                    :key="ds.id"
                    :value="ds.id"
                    :label="`[${ds.type}] ${ds.name}`"
                  />
                </t-select>
                <t-input v-model="v.fieldPath" size="small" placeholder="字段路径(留空按key)" @change="markDirty" />
              </div>
              <t-input v-model="v.defaultValue" size="small" placeholder="当前拉取值 / 默认值" @change="markDirty" />
            </template>
            <t-input v-else v-model="v.defaultValue" size="small" :readonly="v.sourceType === 'FIXED'" placeholder="当前值 / 默认值" @change="markDirty" />
          </div>
          <t-button size="small" variant="outline" block @click="addVariable">+ 添加自定义变量</t-button>
        </div>

        <!-- Tab 3: 多数据集 + SQL + HTTP 接口 + 自定义字体 + A4 排版 -->
        <div v-else class="cs-inspector-body">
          <div class="cs-sql-box">
            <div class="cs-rows-head">
              <span class="cs-mini-label" style="margin: 0">📦 共享数据集池（1 接口供 N 变量复用）</span>
              <div style="display: flex; gap: 4px">
                <t-button size="small" variant="text" theme="primary" @click="addDataSet('API')">+API</t-button>
                <t-button size="small" variant="text" theme="primary" @click="addDataSet('SQL')">+SQL</t-button>
              </div>
            </div>
            <div v-if="pageSettings.datasets.length === 0" style="font-size: 11px; color: #64748b; margin-bottom: 6px">
              添加命名数据集后，可在「变量」页将多个变量绑定到同一接口/SQL，刷新或业务预览时每个接口<strong>仅请求 1 次</strong>。
            </div>
            <div v-for="(ds, dIdx) in pageSettings.datasets" :key="ds.id" class="cs-ds-card">
              <div class="cs-rows-head" style="margin-bottom: 4px">
                <div style="display: flex; align-items: center; gap: 6px">
                  <t-tag size="small" variant="light" :theme="ds.type === 'API' ? 'warning' : 'primary'">{{ ds.type }}</t-tag>
                  <span style="font-size: 11px; color: #475569">绑定 {{ countVarsByDataset(ds.id) }} 变量</span>
                </div>
                <t-button size="small" variant="text" theme="danger" @click="pageSettings.datasets.splice(dIdx, 1); markDirty()">删除</t-button>
              </div>
              <t-input v-model="ds.name" size="small" placeholder="数据集名称" style="margin-bottom: 4px" @change="markDirty" />
              <template v-if="ds.type === 'API'">
                <div class="cs-row-2" style="grid-template-columns: 70px 1fr; margin-bottom: 4px">
                  <t-select v-model="ds.method" size="small" @change="markDirty">
                    <t-option value="GET" label="GET" />
                    <t-option value="POST" label="POST" />
                  </t-select>
                  <t-input v-model="ds.url" size="small" placeholder="https://api/order/{{orderId}}" @change="markDirty" />
                </div>
                <t-input v-model="ds.headersJson" size="small" placeholder='可选请求头 JSON' style="font-family: monospace; font-size: 11px" @change="markDirty" />
              </template>
              <template v-else>
                <t-textarea v-model="ds.sql" :autosize="{ minRows: 2, maxRows: 4 }" placeholder="SELECT ... FROM oa_approval_order LIMIT 1" style="font-family: monospace; font-size: 11px" @change="markDirty" />
              </template>
              <div class="cs-rows-head" style="margin-top: 4px; margin-bottom: 0; font-size: 10.5px; font-weight: 400">
                <span v-if="ds.lastError" style="color: #dc2626">失败: {{ ds.lastError }}</span>
                <span v-else-if="ds.lastFieldCount !== undefined" style="color: #000000">✓ {{ ds.lastFieldCount }} 字段 · {{ ds.lastCostMs }}ms</span>
                <span v-else style="color: #64748b">ID: {{ ds.id }}</span>
                <t-button size="small" variant="text" theme="primary" :loading="runningDatasets" @click="executeDataSets([ds])">单测</t-button>
              </div>
            </div>
            <t-button
              v-if="pageSettings.datasets.length > 0"
              theme="primary"
              size="small"
              block
              :loading="runningDatasets"
              style="margin-top: 6px"
              @click="executeDataSets(pageSettings.datasets)"
            >
              ⚡ 并发刷新全部数据集（仅发 {{ pageSettings.datasets.length }} 次请求）
            </t-button>
            <div v-if="datasetBatchMsg" class="cs-sql-msg">{{ datasetBatchMsg }}</div>
          </div>

          <div class="cs-sql-box">
            <div class="cs-mini-label">🗄️ 1. 数据库记录 / 只读 SQL 联动</div>
            <t-select v-model="selectedOrderId" size="small" clearable placeholder="选一条 OA 审批单自动填充" @change="applyOaOrderToVars">
              <t-option v-for="o in dbOrders" :key="o.id" :value="o.id" :label="`${o.order_no} · ${o.title} (¥${o.amount})`" />
            </t-select>
            <t-select size="small" placeholder="套用预设只读 SQL" style="margin-top: 6px" @change="(val: any) => (customSql = String(val))">
              <t-option v-for="(p, idx) in sqlPresets" :key="idx" :value="p.sql" :label="p.label" />
              <t-option value="SELECT order_no, title, biz_type, amount, applicant_name FROM oa_approval_order ORDER BY id DESC LIMIT 5" label="拉取最近 5 条审批单（动态表格灌表）" />
            </t-select>
            <t-textarea v-model="customSql" :autosize="{ minRows: 3, maxRows: 5 }" placeholder="只读 SELECT" style="margin-top: 6px; font-family: monospace; font-size: 11.5px" />
            <t-button theme="primary" size="small" block :loading="runningSql" style="margin-top: 6px" @click="runSqlBind">执行只读 SQL 填充</t-button>
            <div v-if="sqlResultMsg" class="cs-sql-msg">{{ sqlResultMsg }}</div>
          </div>

          <div class="cs-sql-box">
            <div class="cs-mini-label">🌐 2. HTTP REST 接口实时联动</div>
            <div class="cs-row-2" style="grid-template-columns: 78px 1fr; margin-bottom: 6px">
              <t-select v-model="apiMethod" size="small">
                <t-option value="GET" label="GET" />
                <t-option value="POST" label="POST" />
              </t-select>
              <t-input v-model="apiUrl" size="small" placeholder="https://api.example.com/contract/1" />
            </div>
            <t-textarea v-model="apiHeadersJson" :autosize="{ minRows: 2, maxRows: 3 }" placeholder='可选请求头 JSON' style="font-family: monospace; font-size: 11.5px" />
            <t-textarea v-if="apiMethod === 'POST'" v-model="apiBodyJson" :autosize="{ minRows: 2, maxRows: 3 }" placeholder='POST JSON 请求体' style="margin-top: 6px; font-family: monospace; font-size: 11.5px" />
            <t-button theme="warning" size="small" block :loading="runningApi" style="margin-top: 6px" @click="runApiBind">调用 HTTP 接口映射填充</t-button>
            <div v-if="apiResultMsg" class="cs-sql-msg">{{ apiResultMsg }}</div>
            <t-button v-if="lastDatasetRows.length > 0" size="small" variant="text" block @click="datasetPreviewVisible = true">
              查看原始返回数据集 ({{ lastDatasetRows.length }} 行)
            </t-button>
          </div>

          <div class="cs-divider-title">🔤 3. 自定义字体引擎</div>
          <t-form label-align="top" size="small">
            <t-form-item label="预设中英文字体">
              <t-select v-model="pageSettings.fontFamily" size="small" @change="markDirty">
                <t-option v-for="f in fontOptions" :key="f.value" :value="f.value" :label="f.label" />
              </t-select>
            </t-form-item>
            <t-form-item label="自定义字体名称（支持本机已装或上传字体）">
              <t-input v-model="pageSettings.customFontName" size="small" placeholder="如 方正小标宋简体 / Source Han Serif CN" @change="markDirty" />
            </t-form-item>
            <t-button size="small" variant="outline" block style="margin-bottom: 10px" @click="triggerFontUpload">
              ⬆ 上传本地字体文件 (.ttf / .otf / .woff2)
            </t-button>
          </t-form>

          <div class="cs-divider-title">📐 4. A4 纸张、水印与印章排版</div>
          <t-form label-align="top" size="small">
            <div class="cs-row-2">
              <t-form-item label="纸张方向">
                <t-select v-model="pageSettings.orientation" size="small">
                  <t-option value="portrait" label="A4 纵向" />
                  <t-option value="landscape" label="A4 横向" />
                </t-select>
              </t-form-item>
              <t-form-item label="页边距">
                <t-select v-model="pageSettings.padding" size="small">
                  <t-option :value="28" label="紧凑 (28px)" />
                  <t-option :value="48" label="标准 (48px)" />
                  <t-option :value="64" label="公文宽 (64px)" />
                </t-select>
              </t-form-item>
            </div>
            <div class="cs-row-2">
              <t-form-item label="字号 (px)">
                <t-input-number v-model="pageSettings.fontSize" :min="12" :max="18" theme="normal" style="width: 100%" />
              </t-form-item>
              <t-form-item label="行距">
                <t-input-number v-model="pageSettings.lineHeight" :min="1.4" :max="2.4" :step="0.1" theme="normal" style="width: 100%" />
              </t-form-item>
            </div>
            <t-form-item label="页眉"><t-input v-model="pageSettings.headerText" size="small" /></t-form-item>
            <t-form-item label="页脚"><t-input v-model="pageSettings.footerText" size="small" /></t-form-item>
            <div class="cs-row-2">
              <t-form-item label="水印文字"><t-input v-model="pageSettings.watermark" size="small" /></t-form-item>
              <t-form-item label="水印透明度(%)">
                <t-input-number v-model="pageSettings.watermarkOpacity" :min="2" :max="25" theme="normal" style="width: 100%" />
              </t-form-item>
            </div>
            <div class="cs-row-2" style="margin-bottom: 8px">
              <t-checkbox v-model="pageSettings.tileWatermark">全页平铺水印</t-checkbox>
              <t-checkbox v-model="pageSettings.showPageGuides">A4 分页虚线</t-checkbox>
            </div>
            <div class="cs-row-2">
              <t-form-item label="模拟红章"><t-switch v-model="pageSettings.showSeal" /></t-form-item>
              <t-form-item label="印章底字"><t-input v-model="pageSettings.sealSubText" size="small" placeholder="合同专用章" /></t-form-item>
            </div>
            <t-form-item label="全局自定义 CSS（同时生效于画布与打印 PDF）">
              <t-textarea
                v-model="pageSettings.globalCustomCss"
                :autosize="{ minRows: 2, maxRows: 5 }"
                placeholder="如：.cs-paper table td { padding: 4px 6px; }"
                style="font-family: monospace; font-size: 11.5px"
                @change="markDirty"
              />
            </t-form-item>
          </t-form>
        </div>
      </aside>
    </div>

    <footer class="cs-statusbar">
      <span>当前模板：<strong>{{ tplMeta.name }}</strong></span>
      <span>组件：<strong>{{ blocks.length }}</strong></span>
      <span>字数：<strong>{{ totalCharCount }}</strong></span>
      <span>变量：<strong>{{ variables.length }}</strong>（SQL {{ sqlVarCount }} / API {{ apiVarCount }} / 固定 {{ fixedVarCount }}）</span>
      <span v-if="isDirty" class="cs-dirty-dot">● 有未保存修改 (Ctrl+S)</span>
      <span v-else class="cs-saved-dot">✓ 已保存</span>
    </footer>

    <!-- 合同模板管理库弹窗 -->
    <t-dialog v-model:visible="libraryVisible" header="合同模板管理库（全部已保存与内置范本）" width="900px" :footer="false">
      <div class="cs-lib-bar">
        <t-input v-model="libSearch" size="small" placeholder="搜索模板名称 / 编码 / 说明..." style="width: 260px" clearable />
        <t-select v-model="libCategory" size="small" clearable placeholder="全部分类" style="width: 140px">
          <t-option value="TECH_DEV" label="技术开发" />
          <t-option value="PURCHASE" label="物资采购" />
          <t-option value="SERVICE" label="专业服务" />
          <t-option value="NDA" label="保密协议" />
          <t-option value="LABOR" label="人事劳务" />
        </t-select>
        <t-button size="small" theme="primary" @click="libraryVisible = false; createBlankTemplate()">+ 新建空白模板</t-button>
      </div>
      <div class="cs-lib-grid">
        <div
          v-for="t in filteredLibraryTemplates"
          :key="t.id"
          class="cs-lib-card"
          :class="{ active: t.id === tplMeta.id }"
        >
          <div class="cs-lib-card-head">
            <strong>{{ t.name }}</strong>
            <t-tag size="small" variant="light" :theme="t.isBuiltin ? 'primary' : 'success'">
              {{ t.isBuiltin ? '系统内置' : '自定义' }}
            </t-tag>
          </div>
          <p class="cs-lib-desc">{{ t.description || '可视化拖拽合同模板' }}</p>
          <div class="cs-lib-meta">
            <span>分类：{{ categoryLabel(t.category) }}</span>
            <span>使用：{{ t.usageCount || 0 }} 次</span>
            <span>创建：{{ t.createdBy || 'system' }}</span>
          </div>
          <div class="cs-lib-actions">
            <t-button size="small" theme="primary" @click="openFromLibrary(t)">打开编辑</t-button>
            <t-button size="small" variant="outline" @click="cloneById(t.id)">克隆副本</t-button>
            <t-popconfirm content="确认永久删除该合同模板？" @confirm="deleteById(t.id)">
              <t-button size="small" theme="danger" variant="text">删除</t-button>
            </t-popconfirm>
          </div>
        </div>
      </div>
    </t-dialog>

    <!-- 业务员「一键快速填数」弹窗 -->
    <t-dialog v-model:visible="quickFillVisible" header="一键填写合同变量（自动同步到全部条款与表格）" width="560px" @confirm="quickFillVisible = false; viewMode = 'preview'">
      <t-form label-align="top" size="small">
        <t-form-item
          v-for="v in variables"
          :key="v.key"
          :label="`${v.label || v.key} (${v.key})`"
        >
          <t-input
            v-model="v.defaultValue"
            :readonly="v.sourceType === 'FIXED'"
            :placeholder="v.sourceType === 'FIXED' ? '企业固定常量已锁定' : '请输入具体数值'"
            @change="markDirty"
          />
        </t-form-item>
      </t-form>
    </t-dialog>

    <!-- 全局查找替换弹窗 -->
    <t-dialog v-model:visible="findReplaceVisible" header="全局查找与替换（跨所有组件正文与表格）" width="460px" @confirm="executeFindReplace">
      <t-form label-align="top" size="small">
        <t-form-item label="查找文本"><t-input v-model="findText" placeholder="例如：甲方 或 旧公司名称" /></t-form-item>
        <t-form-item label="替换为"><t-input v-model="replaceText" placeholder="例如：采购方 或 新公司名称" /></t-form-item>
      </t-form>
    </t-dialog>

    <!-- 版本快照历史弹窗 -->
    <t-dialog v-model:visible="snapshotVisible" header="本地版本快照历史（随时一键回滚）" width="520px" :footer="false">
      <div style="margin-bottom: 10px">
        <t-button size="small" theme="primary" @click="takeSnapshot('手动保存快照')">+ 立即记录当前版本快照</t-button>
      </div>
      <div v-if="snapshots.length === 0" class="cs-empty-tip">暂无快照，保存模板或点击上方按钮自动留存版本</div>
      <div v-for="(s, idx) in snapshots" :key="idx" class="cs-finding-item" style="margin-bottom: 8px; background: #f8fafc; border-color: #e2e8f0">
        <div>
          <strong style="color: #0f172a">{{ s.label }}</strong>
          <p style="color: #64748b">{{ s.time }} · {{ s.blockCount }} 个组件</p>
        </div>
        <t-button size="small" variant="outline" @click="restoreSnapshot(s)">恢复此版本</t-button>
      </div>
    </t-dialog>

    <!-- 原始 SQL / API 数据集预览弹窗 -->
    <t-dialog v-model:visible="datasetPreviewVisible" header="SQL / HTTP 接口返回原始数据预览" width="760px" :footer="false">
      <pre class="cs-json-pre">{{ JSON.stringify(lastDatasetRows, null, 2) }}</pre>
    </t-dialog>

    <!-- AI 合同体检弹窗 -->
    <t-dialog v-model:visible="reviewDialogVisible" header="AI 合同结构与法务风险体检报告" width="640px" :footer="false">
      <div v-if="reviewReport" class="cs-review-wrap">
        <div class="cs-review-score-row">
          <div class="cs-score-circle" :class="reviewReport.riskLevel">
            <strong>{{ reviewReport.score }}</strong>
            <span>合规分</span>
          </div>
          <div class="cs-review-sum">
            <t-tag :theme="reviewReport.riskLevel === 'LOW' ? 'success' : reviewReport.riskLevel === 'MEDIUM' ? 'warning' : 'danger'">
              {{ reviewReport.riskLevel === 'LOW' ? '低风险 · 可签署' : reviewReport.riskLevel === 'MEDIUM' ? '中风险 · 建议补全' : '高风险 · 缺少必备条款' }}
            </t-tag>
            <p>{{ reviewReport.summary }}</p>
          </div>
        </div>
        <div v-if="reviewReport.findings?.length" class="cs-findings-list">
          <div v-for="(f, idx) in reviewReport.findings" :key="idx" class="cs-finding-item">
            <div>
              <strong>{{ f.title }}</strong>
              <p>{{ f.detail }}</p>
            </div>
            <t-button v-if="f.fixBlockType" size="small" theme="primary" variant="outline" @click="fixMissingBlock(f.fixBlockType)">一键补全</t-button>
          </div>
        </div>
        <div v-if="reviewReport.matchedPolicies?.length" class="cs-policy-box">
          <div class="cs-mini-label">📚 关联企业知识库制度参考</div>
          <div v-for="(p, idx) in reviewReport.matchedPolicies" :key="idx" class="cs-policy-row">
            <strong>《{{ p.title }}》</strong>：{{ p.snippet }}
          </div>
        </div>
      </div>
    </t-dialog>

    <!-- 原子组件工坊：用最细粒度原子从零设计并保存全新的自定义组件 -->
    <t-dialog v-model:visible="composeModalVisible" header="🧩 原子组件工坊（用最细粒度原子从零创造全新组件）" width="760px" @confirm="saveStudioComponent">
      <div class="cs-studio-intro">
        如果系统内置组件不满足你的版式，可在这里直接用 <strong>自由多栏嵌套容器 / 合并单元格网格表 / 行内下划线混排流</strong> 从零搭建，保存后立即出现在左侧组件库，随时拖入任意合同！
      </div>
      <div class="cs-studio-bar">
        <t-input v-model="composeName" size="small" placeholder="给你的新组件起个名字，如：贸易双栏开户行签章表" style="flex: 1" />
        <t-button size="small" variant="outline" @click="loadTradeSigAtomPreset">示例：用原子搭建「贸易开户行签章表」</t-button>
        <t-button size="small" variant="outline" @click="loadCurrentCanvasIntoStudio">导入当前选中块</t-button>
      </div>
      <div class="cs-studio-atoms-bar">
        <span>添加底层原子：</span>
        <t-button size="small" variant="outline" @click="studioDraftBlocks.push(createBlock('row_container'))">+ 多栏嵌套容器</t-button>
        <t-button size="small" variant="outline" @click="studioDraftBlocks.push(createBlock('rich_grid_table'))">+ 合并单元格网格表</t-button>
        <t-button size="small" variant="outline" @click="studioDraftBlocks.push(createBlock('inline_flow'))">+ 行内文字与下划线流</t-button>
        <t-button size="small" variant="outline" @click="studioDraftBlocks.push(createBlock('heading'))">+ 独立标题</t-button>
        <t-button size="small" variant="outline" @click="studioDraftBlocks.push(createBlock('paragraph'))">+ 自由段落</t-button>
      </div>
      <div class="cs-studio-preview">
        <div v-if="studioDraftBlocks.length === 0" class="cs-empty-tip">
          点击上方原子按钮从零拼装，或点「示例：用原子搭建贸易开户行签章表」体验原子组合威力
        </div>
        <div v-for="(sb, sIdx) in studioDraftBlocks" :key="sb.id" class="cs-studio-item">
          <div class="cs-rows-head">
            <t-tag size="small" variant="light" theme="primary">{{ sIdx + 1 }}. {{ blockLabel(sb.type) }}</t-tag>
            <t-button size="small" variant="text" theme="danger" @click="studioDraftBlocks.splice(sIdx, 1)">移除</t-button>
          </div>
          <div class="cs-studio-item-desc">
            <span v-if="sb.type === 'row_container'">{{ sb.nestedCols?.length || 2 }} 栏嵌套容器（外框={{ sb.outerBorder ? '有' : '无' }}，栏间竖线={{ sb.innerDivider ? '有' : '无' }}）</span>
            <span v-else-if="sb.type === 'rich_grid_table'">{{ sb.gridRows?.length || 0 }} 行合并单元格网格表</span>
            <span v-else-if="sb.type === 'inline_flow'">行内混排流（{{ sb.segments?.length || 0 }} 个片段）</span>
            <span v-else>{{ sb.title || sb.content?.slice(0, 40) || blockLabel(sb.type) }}</span>
          </div>
        </div>
      </div>
    </t-dialog>

    <!-- AI 解析 PDF / Word 自动拼装合同组件弹窗 -->
    <t-dialog v-model:visible="aiImportVisible" header="✨ AI 解析 PDF / Word 文档自动拼装合同组件" width="680px" :footer="false">
      <div class="cs-studio-intro">
        上传现有的 <strong>PDF、Word (.docx/.doc)、TXT、Markdown 或合同扫描件</strong>，AI 将自动提取全文、识别合同抬头/商品明细表/条款/签章区并拆解拼装为可拖拽组件，同时将关键字段自动参数化为动态变量。
      </div>
      <div
        class="cs-ai-dropzone"
        @dragover.prevent
        @drop.prevent="onAiDocDrop"
        @click="aiDocInputRef?.click()"
      >
        <div v-if="!aiSelectedFile" class="cs-ai-drop-empty">
          <strong>点击选择或拖拽 PDF / Word 合同文件到此处</strong>
          <span>支持 .pdf / .docx / .doc / .txt / .md / 扫描图片（最大 20MB）</span>
        </div>
        <div v-else class="cs-ai-drop-picked">
          <strong>📄 {{ aiSelectedFile.name }}</strong>
          <span>{{ (aiSelectedFile.size / 1024).toFixed(1) }} KB · 点击可更换文件</span>
        </div>
      </div>

      <div style="display: flex; justify-content: space-between; align-items: center; margin: 12px 0">
        <t-checkbox v-model="aiParameterize">自动将公司名、金额、编号、日期等参数化为变量</t-checkbox>
        <t-button theme="primary" :loading="aiParsing" :disabled="!aiSelectedFile" @click="runAiDocParse">
          {{ aiParsing ? 'AI 正在解析并拼装组件...' : '✨ 开始 AI 解析拼装' }}
        </t-button>
      </div>

      <div v-if="aiParseResult" class="cs-ai-result-box">
        <div class="cs-rows-head">
          <strong>解析完成：{{ aiParseResult.name }}</strong>
          <div style="display: flex; gap: 6px">
            <t-tag size="small" variant="light" theme="primary">
              {{ aiParseResult.engine === 'AI_LLM' ? 'AI 大模型拆解' : '智能规则引擎拆解' }}
            </t-tag>
            <t-tag size="small" variant="outline">{{ aiParseResult.blocks?.length || 0 }} 个组件</t-tag>
            <t-tag size="small" variant="outline">{{ aiParseResult.variables?.length || 0 }} 个变量</t-tag>
            <t-tag size="small" variant="outline">{{ aiParseResult.costMs }}ms</t-tag>
          </div>
        </div>
        <div class="cs-ai-blk-chips">
          <span v-for="(b, bi) in aiParseResult.blocks || []" :key="bi" class="cs-ai-blk-chip">
            {{ bi + 1 }}. {{ blockLabel(b.type) }}{{ b.title ? `（${String(b.title).slice(0, 14)}）` : '' }}
          </span>
        </div>
        <div v-if="aiParseResult.variables?.length" class="cs-ai-vars-preview">
          <div style="font-size: 11.5px; font-weight: 600; margin-bottom: 4px">自动提取的动态变量：</div>
          <div style="display: flex; flex-wrap: wrap; gap: 6px">
            <span v-for="(v, vi) in aiParseResult.variables" :key="vi" class="cs-ai-var-pill">
              {{ v.label || v.key }}: <strong>{{ v.defaultValue || '待填' }}</strong>
            </span>
          </div>
        </div>
        <div style="display: flex; justify-content: flex-end; gap: 8px; margin-top: 12px">
          <t-button size="small" variant="outline" @click="applyAiParsedResult('append')">追加到当前画布末尾</t-button>
          <t-button size="small" theme="primary" @click="applyAiParsedResult('replace')">替换画布并开始编辑</t-button>
        </div>
      </div>
    </t-dialog>

    <input ref="aiDocInputRef" type="file" accept=".pdf,.docx,.doc,.txt,.md,.png,.jpg,.jpeg" style="display: none" @change="onAiDocPicked" />

    <!-- 块级原始 JSON Schema 编辑器（100% 深度定制） -->
    <t-dialog v-model:visible="blockJsonVisible" header="🔧 块级原始 JSON Schema 编辑器" width="680px" @confirm="applyBlockJsonEditor">
      <div class="cs-studio-intro">
        可直接精细修改当前组件的任意字段、嵌套结构、单元格合并 (colspan)、样式属性 (style) 与自定义 CSS，保存后实时渲染并支持 Ctrl+Z 撤销。
      </div>
      <t-textarea
        v-model="blockJsonDraft"
        :autosize="{ minRows: 12, maxRows: 22 }"
        style="font-family: monospace; font-size: 12px"
      />
    </t-dialog>

    <!-- 手写签名板弹窗 -->
    <t-dialog v-model:visible="signPadVisible" header="电子手写签名板" width="520px" @confirm="saveSignPad">
      <div class="cs-signpad-wrap">
        <canvas
          ref="signCanvasRef"
          width="460"
          height="200"
          class="cs-sign-canvas"
          @mousedown="startSignDraw"
          @mousemove="moveSignDraw"
          @mouseup="endSignDraw"
          @mouseleave="endSignDraw"
        />
        <div class="cs-signpad-bar">
          <span>在上方白色区域内按住鼠标手写签名</span>
          <t-button size="small" variant="text" theme="danger" @click="clearSignPad">清空重写</t-button>
        </div>
      </div>
    </t-dialog>

    <input ref="importJsonRef" type="file" accept=".json" style="display: none" @change="onImportJsonPicked" />
    <input ref="signImgRef" type="file" accept="image/*" style="display: none" @change="onSignImgPicked" />
    <input ref="fontFileRef" type="file" accept=".ttf,.otf,.woff,.woff2" style="display: none" @change="onFontFilePicked" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import { AddIcon, PrintIcon, SaveIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import {
  type BlockStyle,
  type BlockType,
  type ContractBlock,
  type ContractDataSet,
  type ContractVariable,
  escapeHtml,
  numberToRmbUpper,
  parseCustomCssString,
  renderTemplateText,
  resolveFieldFromDataset,
  resolveVariableMap
} from '@/utils/contractEngine'
import { exportPaperToPdf } from '@/utils/pdfExporter'
import { emitEmbedEvent } from '@/utils/embedBridge'

interface ContractTemplate {
  id: number
  templateCode: string
  name: string
  category: string
  description?: string
  pageSettingsJson?: string
  blocksJson: string
  variablesJson?: string
  isBuiltin?: boolean
  usageCount?: number
  createdBy?: string
}

const route = useRoute()
const router = useRouter()

const tradePalette: { type: BlockType; label: string; desc: string; icon: string }[] = [
  { type: 'trade_meta', label: '买卖双方抬头块', desc: '左卖/买方 + 右编号地点时间', icon: '🧾' },
  { type: 'trade_table', label: '大宗商品明细表', desc: '多列商品 + 合并合计行', icon: '📦' },
  { type: 'underline_field', label: '下划线填空条款', desc: '经典贸易合同下划线填空行', icon: 'U̲' },
  { type: 'nested_clause', label: '多级子条款(点价)', desc: '8.1/8.2/9.1.1 分级规则', icon: '§1' },
  { type: 'trade_signature', label: '贸易开户行签章表', desc: '完整8行双栏开户行+有效期', icon: '🏦' }
]

const fontOptions = ref([
  { value: "'Microsoft YaHei','PingFang SC','Hiragino Sans GB',sans-serif", label: '微软雅黑 / 苹方（高清纯黑推荐）' },
  { value: "'FangSong','STFangsong','FangSong_GB2312',serif", label: '仿宋体（政企法务正式）' },
  { value: "'KaiTi','STKaiti',serif", label: '楷体（公文批注/落款）' },
  { value: "'SimHei','STHeiti',sans-serif", label: '黑体（醒目标题）' },
  { value: "'Songti SC','SimSun',serif", label: '传统宋体（SimSun）' },
  { value: "'Times New Roman',Georgia,serif", label: 'Times New Roman（涉外英文合同）' },
  { value: "'Courier New',monospace", label: '等宽字体（编号/技术SLA）' }
])

const atomicPalette: { type: BlockType; label: string; desc: string; icon: string }[] = [
  { type: 'row_container', label: '多栏嵌套行容器', desc: '任意比例列+外框+内嵌原子', icon: '◫' },
  { type: 'rich_grid_table', label: '合并单元格网格表', desc: '支持 colspan 跨列合并', icon: '⊞' },
  { type: 'inline_flow', label: '行内文字+下划线流', desc: '固定字与下划线槽自由混排', icon: 'A̲' },
  { type: 'heading', label: '独立标题块', desc: 'H1/H2/H3 任意层级', icon: 'T' },
  { type: 'paragraph', label: '自由文本段落', desc: '固定字+变量/缩进/加粗', icon: '¶' },
  { type: 'multi_col', label: '自由分栏容器', desc: '2~3 栏并排自由排版', icon: '▥' },
  { type: 'kv_grid', label: '自由键值栅格', desc: '1~3 列自由增删字段', icon: '⚏' },
  { type: 'custom_table', label: '自由动态表格', desc: '任意列/行 + SQL灌表', icon: '▦' },
  { type: 'checkbox_group', label: '勾选框条款', desc: '付款/交付方式勾选', icon: '☑' },
  { type: 'hand_sign', label: '手写签名 / 印章', desc: '手写落款或上传Logo', icon: '✒' },
  { type: 'qrcode', label: '防伪验真二维码', desc: '绑定合同编号防伪卡', icon: '▣' },
  { type: 'toc', label: '自动合同目录', desc: '自动汇总所有章节', icon: '☰' },
  { type: 'spacer', label: '空白间距块', desc: '精细控制上下留白', icon: '↕' },
  { type: 'page_break', label: '打印强制分页符', desc: '导出 PDF 精准换页', icon: '✂' }
]

const businessPalette: { type: BlockType; label: string; desc: string; icon: string }[] = [
  { type: 'header', label: '封面标题头', desc: '大标题 + 编号/地点', icon: 'H1' },
  { type: 'parties', label: '甲乙方双栏框', desc: '标准双主体对照信息', icon: '👥' },
  { type: 'clause', label: '标准合同条款', desc: '条款标题 + AI润色', icon: '§' },
  { type: 'amount_table', label: '金额分期付款表', desc: '自动大写 + 合计校验', icon: '¥' },
  { type: 'nda_ip', label: '保密与知产块', desc: '商业秘密与知识产权', icon: '🔒' },
  { type: 'dispute', label: '违约与管辖块', desc: '违约金与诉讼法院', icon: '⚖' },
  { type: 'attachment_list', label: '合同附件清单', desc: 'SLA / 承诺函清单', icon: '📎' },
  { type: 'callout', label: '法务风控提示', desc: '高亮合规红线提示', icon: '!' },
  { type: 'divider', label: '章节分割线', desc: '细线视觉分隔', icon: '—' },
  { type: 'signature', label: '双栏签章落款', desc: '自定义环绕公司红章', icon: '✍' }
]

const allPalette = [...atomicPalette, ...tradePalette, ...businessPalette]

interface CustomCompositeComponent {
  id: number | string
  name: string
  icon?: string
  blocks: ContractBlock[]
}

const customComponents = ref<CustomCompositeComponent[]>([])
const composeModalVisible = ref(false)
const composeName = ref('')
const studioDraftBlocks = ref<ContractBlock[]>([])
const straddlingBlockIds = ref<Set<string>>(new Set())

async function loadCustomComponents() {
  try {
    const { data } = await request.get<ApiResult<any[]>>('/doc-studio/components')
    const list = data.data || []
    customComponents.value = list.map((item) => {
      let parsedBlocks: ContractBlock[] = []
      try { parsedBlocks = JSON.parse(item.blocksJson || '[]') } catch { parsedBlocks = [] }
      return { id: item.id, name: item.name, icon: item.icon || '🧩', blocks: parsedBlocks }
    })
  } catch { /* ignore */ }
}

function openComposeModal() {
  composeName.value = ''
  studioDraftBlocks.value = []
  composeModalVisible.value = true
}

function loadCurrentCanvasIntoStudio() {
  if (selectedBlock.value) {
    studioDraftBlocks.value.push(JSON.parse(JSON.stringify(selectedBlock.value)))
    MessagePlugin.success('已将当前选中块导入组件工坊')
  } else {
    MessagePlugin.warning('请先在画布点击选中一个组件')
  }
}

function loadTradeSigAtomPreset() {
  composeName.value = '自定义·双栏开户行签章表（纯原子搭建）'
  studioDraftBlocks.value = [
    {
      id: `st_${Date.now()}_1`,
      type: 'row_container',
      colWidths: '1fr 1fr',
      outerBorder: true,
      innerDivider: true,
      style: { keepTogether: true },
      nestedCols: [
        {
          items: [
            { kind: 'title', text: '卖　　方', align: 'center' },
            { kind: 'kv', label: '卖方（章）：', text: '{{sellerName}}' },
            { kind: 'kv', label: '住所：', text: '{{sellerAddress}}' },
            { kind: 'kv', label: '法定代表人：', text: '' },
            { kind: 'kv', label: '开户银行：', text: '{{sellerBank}}' },
            { kind: 'kv', label: '账号：', text: '{{sellerAccount}}' }
          ]
        },
        {
          items: [
            { kind: 'title', text: '买　　方', align: 'center' },
            { kind: 'kv', label: '买方（章）：', text: '{{buyerName}}' },
            { kind: 'kv', label: '住所：', text: '{{buyerAddress}}' },
            { kind: 'kv', label: '法定代表人：', text: '' },
            { kind: 'kv', label: '开户银行：', text: '{{buyerBank}}' },
            { kind: 'kv', label: '账号：', text: '{{buyerAccount}}' }
          ]
        }
      ]
    },
    {
      id: `st_${Date.now()}_2`,
      type: 'inline_flow',
      style: { textAlign: 'right', keepTogether: true },
      segments: [
        { kind: 'text', text: '合同有效期限 ' },
        { kind: 'slot', text: '{{validFrom}}', minWidth: 130 },
        { kind: 'text', text: ' 至 ' },
        { kind: 'slot', text: '{{validTo}}', minWidth: 130 }
      ]
    }
  ]
}

async function saveStudioComponent() {
  if (!composeName.value.trim() || studioDraftBlocks.value.length === 0) {
    MessagePlugin.warning('请填写组件名称并至少添加 1 个底层原子')
    return
  }
  await request.post('/doc-studio/components', {
    name: composeName.value.trim(),
    category: 'CUSTOM',
    icon: '🧩',
    blocksJson: JSON.stringify(studioDraftBlocks.value)
  })
  composeModalVisible.value = false
  await loadCustomComponents()
  MessagePlugin.success(`已用底层原子创造新组件「${composeName.value.trim()}」并入库！`)
}

function addNestedCol(blk: ContractBlock) {
  pushUndoSnapshot()
  if (!blk.nestedCols) blk.nestedCols = []
  blk.nestedCols.push({ items: [{ kind: 'kv', label: '新字段：', text: '{{var}}' }] })
  blk.colWidths = blk.nestedCols.map(() => '1fr').join(' ')
}

function scanPageBreakRisks() {
  const paperEl = paperRef.value || (document.querySelector('.cs-paper') as HTMLElement | null)
  if (!paperEl) return
  const pageH = pageSettings.orientation === 'landscape' ? 760 : 1080
  const paperTop = paperEl.getBoundingClientRect().top
  const zoom = effectiveZoom.value || 1
  const straddling = new Set<string>()
  for (const blk of blocks.value) {
    const el = document.getElementById(`cb-${blk.id}`)
    if (!el) continue
    const rect = el.getBoundingClientRect()
    const top = (rect.top - paperTop) / zoom
    const bottom = (rect.bottom - paperTop) / zoom
    const startPage = Math.floor(top / pageH)
    const endPage = Math.floor((bottom - 2) / pageH)
    if (endPage > startPage && blk.style?.keepTogether !== false) {
      straddling.add(blk.id)
    }
  }
  straddlingBlockIds.value = straddling
  if (straddling.size === 0) {
    MessagePlugin.success('分页检查通过：当前没有任何组件跨越 A4 分页线！')
  } else {
    MessagePlugin.warning(`检测到 ${straddling.size} 个组件跨越 A4 页边界（已橙色标出）；打印/导出 PDF 时因开启「防跨页截断」，系统会自动将其整体顺延至下一页，不会半截断开！`)
  }
}

function insertCustomComponent(cc: CustomCompositeComponent) {
  pushUndoSnapshot()
  const clones = cc.blocks.map((b, i) => ({
    ...JSON.parse(JSON.stringify(b)),
    id: `blk_${Date.now()}_${i}_${Math.floor(Math.random() * 1000)}`
  }))
  blocks.value.push(...clones)
  selectedIdx.value = blocks.value.length - 1
  if (typeof cc.id === 'number') {
    request.post(`/doc-studio/components/${cc.id}/use`).catch(() => {})
  }
  MessagePlugin.success(`已插入自定义组件「${cc.name}」`)
}

const legalSnippets = [
  { title: '不可抗力条款', type: 'clause' as BlockType, preview: '自然灾害、政策突变导致迟延履行免责约定', content: '因自然灾害、战争、政府禁令等不可抗力事件致使本合同无法按期履行的，受影响方应于事件发生后 48 小时内书面通知对方并提供有效证明，双方可协商顺延履约期限或解除合同，互不承担违约责任。' },
  { title: '反商业贿赂与廉洁条款', type: 'callout' as BlockType, preview: '禁止回扣、礼金或不正当利益输送', content: '双方承诺在合同谈判与履行全过程中严格遵守廉洁自律准则，严禁向对方经办人员提供任何形式的回扣、礼金、有价证券或不正当利益。一经查实，守约方有权立即单方解约并追索合同总额 20% 的违约金。' },
  { title: '增值税专用发票与税务条款', type: 'clause' as BlockType, preview: '先票后款、税率约定与延迟开票顺延付款', content: '乙方应在甲方每次付款前 5 个工作日内，向甲方开具符合国家税法规定的等额合法有效增值税专用发票。因乙方延迟开票或发票不合规导致甲方付款顺延的，甲方不承担逾期付款违约责任。' },
  { title: '交付验收与质保条款', type: 'clause' as BlockType, preview: '10日验收期 + 12个月免费质保响应约定', content: '乙方交付全部成果后，甲方于 10 个工作日内组织验收。自最终验收合格之日起提供 12 个月免费质保服务，质保期内出现系统缺陷或故障，乙方须在 2 小时内响应、24 小时内修复。' },
  { title: '违约责任与争议解决', type: 'dispute' as BlockType, preview: '每日千分之五违约金及甲方所在地法院管辖', content: '除本合同另有约定外，任何一方逾期履约的，每逾期一日应按合同总金额的千分之五向守约方支付违约金。因本合同引起的任何争议，双方协商不成的，均提交甲方所在地有管辖权的人民法院诉讼解决。' },
  { title: '数据安全与个人信息保护', type: 'nda_ip' as BlockType, preview: '严禁向第三方泄露或用于公开模型训练', content: '乙方在履约过程中接触到的甲方业务数据与员工个人信息仅可用于本项目授权目的，严禁留存副本、向第三方泄露或用于大模型公开训练；项目结束后 5 个工作日内须彻底销毁全部本地数据并出具书面承诺函。' }
]

const exportOptions = [
  { content: '📄 直接下载 PDF 文件 (.pdf)', value: 'pdf_download' },
  { content: '🖨️ 浏览器打印预览（含页码）', value: 'pdf_print' },
  { content: '📝 导出 Word 文档 (.doc)', value: 'word' },
  { content: '⬇ 导出 Markdown (.md)', value: 'md' },
  { content: '📦 导出模板 JSON 备份', value: 'json_export' },
  { content: '📂 导入模板 JSON 备份', value: 'json_import' }
]

const toolsDropdownOptions = computed(() => [
  { content: '✨ AI 解析 PDF/Word 拼装合同', value: 'ai_import_doc' },
  { content: `📋 模板管理库 (${templates.value.length})`, value: 'library' },
  { content: '🧩 打开原子组件工坊', value: 'comp_studio' },
  { content: '📄 防跨页截断检测', value: 'page_break_scan' },
  { content: '① 自动重排条款编号', value: 'auto_num' },
  { content: '⚡ 扫描提取画布变量', value: 'extract_vars' },
  { content: '🔍 全局查找与替换', value: 'find_replace' },
  { content: '📝 业务员快速填数表单', value: 'quick_fill' },
  { content: `🕒 本地快照历史 (${snapshots.value.length})`, value: 'snapshots' },
  { content: immersivePreview.value ? '↩ 退出沉浸校对' : '🖥 沉浸全屏校对', value: 'immersive' },
  ...(tplMeta.id ? [{ content: '🔗 打开独立业务预览页', value: 'biz_view' }] : [])
])

function onToolsClick(item: any) {
  const v = item?.value
  if (v === 'ai_import_doc') openAiImportDialog()
  else if (v === 'library') libraryVisible.value = true
  else if (v === 'comp_studio') router.push('/component-studio')
  else if (v === 'page_break_scan') scanPageBreakRisks()
  else if (v === 'auto_num') autoNumberClauses()
  else if (v === 'extract_vars') extractVariablesFromCanvas()
  else if (v === 'find_replace') findReplaceVisible.value = true
  else if (v === 'quick_fill') quickFillVisible.value = true
  else if (v === 'snapshots') snapshotVisible.value = true
  else if (v === 'immersive') immersivePreview.value = !immersivePreview.value
  else if (v === 'biz_view' && tplMeta.id) router.push(`/contract-view/${tplMeta.id}`)
}

const templates = ref<ContractTemplate[]>([])
const selectedId = ref<number | undefined>(undefined)
const viewMode = ref<'design' | 'preview'>('design')
const immersivePreview = ref(false)
const leftCollapsed = ref(false)
const rightCollapsed = ref(false)
const dragOverIdx = ref(-1)
const DRAFT_KEY = 'yosoo_contract_studio_draft_v1'
const hasLocalDraft = ref(Boolean(localStorage.getItem(DRAFT_KEY)))
const leftTab = ref<'blocks' | 'snippets' | 'outline'>('blocks')
const rightTab = ref<'block' | 'vars' | 'data'>('block')
const canvasZoom = ref<'auto' | number>('auto')
const canvasAreaRef = ref<HTMLElement | null>(null)
const paperRef = ref<HTMLElement | null>(null)
const canvasAreaWidth = ref(840)
const paperNaturalHeight = ref(1120)
let canvasResizeObserver: ResizeObserver | null = null
let paperResizeObserver: ResizeObserver | null = null
const blockJsonVisible = ref(false)
const blockJsonDraft = ref('')
const aiImportVisible = ref(false)
const aiSelectedFile = ref<File | null>(null)
const aiParameterize = ref(true)
const aiParsing = ref(false)
const aiParseResult = ref<any>(null)
const aiDocInputRef = ref<HTMLInputElement | null>(null)
const exportingPdf = ref(false)
const saving = ref(false)
const isDirty = ref(false)
const blocks = ref<ContractBlock[]>([])
const variables = ref<ContractVariable[]>([])
const selectedIdx = ref<number>(-1)
const undoStack = ref<string[]>([])
const redoStack = ref<string[]>([])

// 弹窗状态
const libraryVisible = ref(false)
const libSearch = ref('')
const libCategory = ref('')
const quickFillVisible = ref(false)
const findReplaceVisible = ref(false)
const findText = ref('')
const replaceText = ref('')
const snapshotVisible = ref(false)
const snapshots = ref<{ label: string; time: string; blockCount: number; blocksJson: string; varsJson: string }[]>([])
const datasetPreviewVisible = ref(false)

const polishingMode = ref('')
const reviewing = ref(false)
const reviewDialogVisible = ref(false)
const reviewReport = ref<any>(null)
const importJsonRef = ref<HTMLInputElement | null>(null)
const signImgRef = ref<HTMLInputElement | null>(null)
const fontFileRef = ref<HTMLInputElement | null>(null)

const signPadVisible = ref(false)
const signCanvasRef = ref<HTMLCanvasElement | null>(null)
let signing = false

const dbOrders = ref<any[]>([])
const sqlPresets = ref<{ label: string; sql: string }[]>([])
const selectedOrderId = ref<number | undefined>(undefined)
const customSql = ref('')
const runningSql = ref(false)
const sqlResultMsg = ref('')

const apiMethod = ref<'GET' | 'POST'>('GET')
const apiUrl = ref('http://127.0.0.1:8080/actuator/health')
const apiHeadersJson = ref('')
const apiBodyJson = ref('')
const runningApi = ref(false)
const apiResultMsg = ref('')
const runningDatasets = ref(false)
const datasetBatchMsg = ref('')
const lastDatasetRows = ref<Record<string, any>[]>([])

const tplMeta = reactive({
  id: null as number | null,
  templateCode: '',
  name: '自定义可视化合同模板',
  category: 'SERVICE',
  description: ''
})

const pageSettings = reactive({
  orientation: 'portrait' as 'portrait' | 'landscape',
  padding: 48,
  fontFamily: "'Microsoft YaHei','PingFang SC','Hiragino Sans GB',sans-serif",
  customFontName: '',
  fontSize: 14,
  lineHeight: 1.8,
  headerText: '',
  footerText: '',
  watermark: 'YoosooRAG 标准合同',
  watermarkOpacity: 5,
  tileWatermark: false,
  showPageGuides: true,
  showSeal: true,
  sealSubText: '合同专用章',
  globalCustomCss: '',
  datasets: [] as ContractDataSet[]
})

const paperNaturalWidth = computed(() => (pageSettings.orientation === 'landscape' ? 1080 : 794))

const bodyGridCols = computed(() => {
  if (immersivePreview.value) return '1fr'
  const left = leftCollapsed.value ? '' : '228px '
  const right = rightCollapsed.value ? '' : ' 280px'
  return `${left}minmax(0, 1fr)${right}`
})

const effectiveZoom = computed(() => {
  if (canvasZoom.value !== 'auto') return Number(canvasZoom.value) || 1
  const avail = Math.max(320, canvasAreaWidth.value - 32)
  return Math.max(0.45, Math.min(1, avail / paperNaturalWidth.value))
})

const resolvedVarMap = computed(() => resolveVariableMap(variables.value))

let dragPaletteType: BlockType | null = null
let dragBlockIdx: number | null = null

const selectedBlock = computed(() =>
  selectedIdx.value >= 0 && selectedIdx.value < blocks.value.length ? blocks.value[selectedIdx.value] : null
)

const effectiveFontFamily = computed(() => {
  if (pageSettings.customFontName && pageSettings.customFontName.trim()) {
    return `'${pageSettings.customFontName.trim()}', ${pageSettings.fontFamily}`
  }
  return pageSettings.fontFamily
})

const sealCompanyName = computed(() => {
  const v = variables.value.find((item) => item.key === 'partyA')
  return (v?.defaultValue || '优数智能科技有限公司').slice(0, 14)
})

const computedTocItems = computed(() =>
  blocks.value
    .filter((b) => ['heading', 'clause', 'amount_table', 'nda_ip', 'dispute', 'attachment_list'].includes(b.type) && b.title)
    .map((b) => renderText(b.title))
)

const unfilledVars = computed(() =>
  variables.value.filter((v) => v.sourceType !== 'FIXED' && !String(v.defaultValue || '').trim() && countVarUsage(v.key) > 0)
)

const filteredLibraryTemplates = computed(() =>
  templates.value.filter((t) => {
    if (libCategory.value && t.category !== libCategory.value) return false
    if (libSearch.value.trim()) {
      const kw = libSearch.value.trim().toLowerCase()
      return (t.name || '').toLowerCase().includes(kw) || (t.description || '').toLowerCase().includes(kw) || (t.templateCode || '').toLowerCase().includes(kw)
    }
    return true
  })
)

const totalCharCount = computed(() => {
  let count = 0
  for (const b of blocks.value) count += (b.title?.length || 0) + (b.subtitle?.length || 0) + (b.content?.length || 0)
  return count
})

const sqlVarCount = computed(() => variables.value.filter((v) => v.sourceType === 'SQL').length)
const apiVarCount = computed(() => variables.value.filter((v) => v.sourceType === 'API').length)
const fixedVarCount = computed(() => variables.value.filter((v) => v.sourceType === 'FIXED').length)

function categoryLabel(cat?: string): string {
  const map: Record<string, string> = { TECH_DEV: '技术开发', PURCHASE: '物资采购', SERVICE: '专业服务', NDA: '保密协议', LABOR: '人事劳务' }
  return cat ? map[cat] || cat : '-'
}

function ensureStyle(blk: ContractBlock | null): BlockStyle {
  if (!blk) return {}
  if (!blk.style) blk.style = {}
  return blk.style
}

function blockInlineStyle(blk: ContractBlock) {
  const s = blk.style || {}
  return {
    fontFamily: s.fontFamily || undefined,
    textAlign: (s.textAlign || undefined) as any,
    color: s.color || undefined,
    backgroundColor: s.backgroundColor && s.backgroundColor !== '#ffffff' ? s.backgroundColor : undefined,
    marginTop: s.marginTop ? `${s.marginTop}px` : undefined,
    marginBottom: s.marginBottom !== undefined ? `${s.marginBottom}px` : undefined,
    ...parseCustomCssString(s.customCss)
  }
}

function openBlockJsonEditor() {
  if (!selectedBlock.value) return
  blockJsonDraft.value = JSON.stringify(selectedBlock.value, null, 2)
  blockJsonVisible.value = true
}

function applyBlockJsonEditor() {
  if (selectedIdx.value < 0) return
  try {
    const parsed = JSON.parse(blockJsonDraft.value)
    if (!parsed || typeof parsed !== 'object' || !parsed.type) {
      MessagePlugin.warning('JSON 必须包含有效的 type 字段')
      return
    }
    pushUndoSnapshot()
    parsed.id = parsed.id || blocks.value[selectedIdx.value].id
    blocks.value[selectedIdx.value] = parsed
    blockJsonVisible.value = false
    MessagePlugin.success('块级 JSON Schema 已应用')
  } catch (err: any) {
    MessagePlugin.error(`JSON 语法错误：${err?.message || '请检查格式'}`)
  }
}

function evaluateShowWhen(expr?: string): boolean {
  if (!expr || !expr.trim()) return true
  const m = expr.trim().match(/^([a-zA-Z0-9_]+)\s*(>=|<=|>|<|==|!=)\s*(.+)$/)
  if (!m) return true
  const [, key, op, rawTarget] = m
  const rawActual = (resolvedVarMap.value[key] ?? '').replace(/[,¥￥\s]/g, '')
  const cleanTarget = rawTarget.trim().replace(/^['"]|['"]$/g, '')
  const numA = Number(rawActual)
  const numB = Number(cleanTarget)
  if (!Number.isNaN(numA) && !Number.isNaN(numB)) {
    if (op === '>') return numA > numB
    if (op === '>=') return numA >= numB
    if (op === '<') return numA < numB
    if (op === '<=') return numA <= numB
    if (op === '==') return numA === numB
    if (op === '!=') return numA !== numB
  }
  if (op === '==') return rawActual === cleanTarget
  if (op === '!=') return rawActual !== cleanTarget
  return true
}

function amountTableSum(blk: ContractBlock): number {
  let sum = 0
  for (const r of blk.rows || []) {
    const cleaned = renderText(r.amount).replace(/[,¥￥\s]/g, '')
    const n = Number(cleaned)
    if (Number.isFinite(n) && n > 0) sum += n
  }
  return sum
}

function syncMultiColBoxes(blk: ContractBlock) {
  const cols = blk.columns || 2
  if (!blk.colBoxes) blk.colBoxes = []
  while (blk.colBoxes.length < cols) blk.colBoxes.push({ title: `第 ${blk.colBoxes.length + 1} 栏`, content: '固定说明或 {{变量}}' })
  while (blk.colBoxes.length > cols) blk.colBoxes.pop()
  markDirty()
}

function triggerFontUpload() {
  fontFileRef.value?.click()
}

async function onFontFilePicked(ev: Event) {
  const input = ev.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  try {
    const fontName = file.name.replace(/\.[^.]+$/, '')
    const buf = await file.arrayBuffer()
    const face = new FontFace(fontName, buf)
    await face.load()
    ;(document as any).fonts.add(face)
    if (!fontOptions.value.some((f) => f.value === `'${fontName}', serif`)) {
      fontOptions.value.unshift({ value: `'${fontName}', serif`, label: `${fontName} [已上传]` })
    }
    pageSettings.fontFamily = `'${fontName}', serif`
    pageSettings.customFontName = fontName
    markDirty()
    MessagePlugin.success(`自定义字体「${fontName}」已加载并应用到当前合同！`)
  } catch (err: any) {
    MessagePlugin.error(`字体加载失败：${err?.message || '请检查字体文件格式'}`)
  } finally {
    input.value = ''
  }
}

function takeSnapshot(label: string) {
  snapshots.value.unshift({
    label,
    time: new Date().toLocaleTimeString('zh-CN'),
    blockCount: blocks.value.length,
    blocksJson: JSON.stringify(blocks.value),
    varsJson: JSON.stringify(variables.value)
  })
  if (snapshots.value.length > 15) snapshots.value.pop()
}

function restoreSnapshot(s: { blocksJson: string; varsJson: string; label: string }) {
  pushUndoSnapshot()
  blocks.value = JSON.parse(s.blocksJson)
  variables.value = JSON.parse(s.varsJson)
  snapshotVisible.value = false
  MessagePlugin.success(`已恢复快照：${s.label}`)
}

function executeFindReplace() {
  if (!findText.value) {
    MessagePlugin.warning('请输入要查找的文本')
    return
  }
  pushUndoSnapshot()
  const raw = JSON.stringify(blocks.value)
  const count = raw.split(findText.value).length - 1
  if (count === 0) {
    MessagePlugin.info('未在画布中找到匹配文本')
    return
  }
  blocks.value = JSON.parse(raw.split(findText.value).join(replaceText.value))
  findReplaceVisible.value = false
  MessagePlugin.success(`已完成全局替换，共替换 ${count} 处`)
}

function clearCanvas() {
  pushUndoSnapshot()
  blocks.value = []
  selectedIdx.value = -1
}

function onBlockDblClick(idx: number) {
  if (viewMode.value !== 'design' || immersivePreview.value) return
  selectedIdx.value = idx
  rightTab.value = 'block'
}

function pushUndoSnapshot() {
  undoStack.value.push(JSON.stringify(blocks.value))
  if (undoStack.value.length > 30) undoStack.value.shift()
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

function markDirty() {
  isDirty.value = true
}

function blockLabel(type: BlockType): string {
  return allPalette.find((b) => b.type === type)?.label || type
}

function createBlock(type: BlockType): ContractBlock {
  const id = `blk_${Date.now()}_${Math.floor(Math.random() * 1000)}`
  switch (type) {
    case 'row_container':
      return {
        id, type, colWidths: '1fr 1fr', outerBorder: true, innerDivider: true,
        style: { keepTogether: true },
        nestedCols: [
          { items: [{ kind: 'title', text: '左栏标题', align: 'center' }, { kind: 'kv', label: '名称：', text: '{{partyA}}' }, { kind: 'kv', label: '开户行：', text: '{{sellerBank}}' }] },
          { items: [{ kind: 'title', text: '右栏标题', align: 'center' }, { kind: 'kv', label: '名称：', text: '{{partyB}}' }, { kind: 'kv', label: '开户行：', text: '{{buyerBank}}' }] }
        ]
      }
    case 'rich_grid_table':
      return {
        id, type, title: '自由合并单元格网格表', style: { keepTogether: true },
        gridRows: [
          [{ text: '商品名称', colspan: 1, align: 'center', bold: true, bg: '#f8fafc' }, { text: '规格', colspan: 1, align: 'center', bold: true, bg: '#f8fafc' }, { text: '数量', colspan: 1, align: 'center', bold: true, bg: '#f8fafc' }, { text: '含税金额', colspan: 1, align: 'center', bold: true, bg: '#f8fafc' }],
          [{ text: '{{productName}}', colspan: 1, align: 'center' }, { text: '{{specModel}}', colspan: 1, align: 'center' }, { text: '{{quantity}}', colspan: 1, align: 'center' }, { text: '¥{{totalAmount}}', colspan: 1, align: 'center' }],
          [{ text: '总金额（人民币）', colspan: 1, align: 'center', bold: true }, { text: '¥{{totalAmount}}', colspan: 3, align: 'center', bold: true }]
        ]
      }
    case 'inline_flow':
      return {
        id, type, style: { keepTogether: true },
        segments: [
          { kind: 'text', text: '合同有效期限 ' },
          { kind: 'slot', text: '{{validFrom}}', minWidth: 120 },
          { kind: 'text', text: ' 至 ' },
          { kind: 'slot', text: '{{validTo}}', minWidth: 120 },
          { kind: 'text', text: '，逾期自动失效。' }
        ]
      }
    case 'trade_meta':
      return { id, type, partyALabel: '卖方', partyAName: '{{sellerName}}', partyBLabel: '买方', partyBName: '{{buyerName}}', contractNo: '{{contractNo}}', signCity: '{{signCity}}', signDate: '{{signDate}}' }
    case 'trade_table':
      return { id, type, title: '1、产品信息', totalAmount: '{{totalAmount}}', tableHeaders: ['产品名称', '规格型号', '计量单位', '数量', '暂定单价', '含税金额', '备注'], tableCells: [['{{productName}}', '{{specModel}}', '吨', '{{quantity}}', '¥{{unitPrice}}', '¥{{taxAmount}}', '/']] }
    case 'underline_field':
      return { id, type, title: '质量要求、技术标准：', content: '按照 {{qualityStandard}} 国家标准执行，合理磅差范围±2‰。' }
    case 'nested_clause':
      return { id, type, title: '第八条 货款结算与期货点价规则', subItems: ['8.1 买方以现汇方式支付货款，款到发货。', '8.2 基价按上海期货交易所主力合约盘面即时卖价点价，升水 {{premium}} 元/吨。', '8.3 点价期不顺延，夜盘及涨跌停板不点价。'] }
    case 'trade_signature':
      return { id, type, sellerName: '{{sellerName}}', sellerAddress: '{{sellerAddress}}', sellerBank: '{{sellerBank}}', sellerAccount: '{{sellerAccount}}', buyerName: '{{buyerName}}', buyerAddress: '{{buyerAddress}}', buyerBank: '{{buyerBank}}', buyerAccount: '{{buyerAccount}}', validFrom: '{{validFrom}}', validTo: '{{validTo}}' }
    case 'toc':
      return { id, type, title: '合同条款目录' }
    case 'multi_col':
      return { id, type, columns: 2, colBoxes: [{ title: '甲方开票与银行信息', content: '户名：{{partyA}}\n开户行：中国工商银行上海分行' }, { title: '乙方收款账户信息', content: '户名：{{partyB}}\n账号：6222 **** **** 8888' }] }
    case 'qrcode':
      return { id, type, title: '电子合同防伪验真码', subtitle: '{{contractNo}}' }
    case 'heading':
      return { id, type, title: '新章节标题', level: 'h2' }
    case 'paragraph':
      return { id, type, content: '本段落支持固定文字与动态变量 {{partyA}} 自由混排，可独立控制字体、颜色、缩进与条件显隐。', indent: true }
    case 'kv_grid':
      return { id, type, columns: 2, kvItems: [{ label: '甲方名称', value: '{{partyA}}' }, { label: '乙方名称', value: '{{partyB}}' }, { label: '合同编号', value: '{{contractNo}}' }, { label: '签订日期', value: '{{signDate}}' }] }
    case 'custom_table':
      return { id, type, title: '自定义明细数据表', tableHeaders: ['名称', '规格/说明', '数量', '金额'], tableCells: [['示例项目 A', '标准交付', '1', '{{totalAmount}}']] }
    case 'checkbox_group':
      return { id, type, title: '支付方式约定（可勾选）：', checkOptions: [{ label: '对公银行转账（推荐）', checked: true }, { label: '银行承兑汇票', checked: false }, { label: '信用证结算', checked: false }] }
    case 'hand_sign':
      return { id, type, title: '授权代表电子手写签名 / 印章区', imageDataUrl: '' }
    case 'spacer':
      return { id, type, spacerHeight: 28 }
    case 'page_break':
      return { id, type }
    case 'header':
      return { id, type, title: '企业合作协议', subtitle: '合同编号：{{contractNo}}    签订日期：{{signDate}}', align: 'center' }
    case 'parties':
      return { id, type, partyALabel: '甲方（委托方）', partyAName: '{{partyA}}', partyAContact: '授权代表：{{partyAContact}}', partyBLabel: '乙方（受托方）', partyBName: '{{partyB}}', partyBContact: '授权代表：{{partyBContact}}' }
    case 'clause':
      return { id, type, title: '第一条 合作范围与交付标准', content: '甲乙双方就「{{projectName}}」合作事宜达成如下约定，乙方应严格按照双方确认的交付标准按期交付。' }
    case 'nda_ip':
      return { id, type, title: '保密义务与知识产权归属', content: '双方对在合作过程中知悉的商业秘密与技术资料负有严格保密义务（保密期 3 年）。本项目定制开发成果的知识产权在甲方付清对应款项后归甲方所有。' }
    case 'dispute':
      return { id, type, title: '违约责任与争议解决', content: '任何一方逾期履行主要义务的，每逾期一日应按合同总额千分之五支付违约金。因本合同引发的争议协商不成的，提交甲方所在地人民法院诉讼解决。' }
    case 'amount_table':
      return { id, type, title: '合同价款与分期付款计划', totalAmount: '{{totalAmount}}', rows: [{ stage: '第一期（签约预付款）', ratio: '30%', condition: '合同双签生效后 5 个工作日内', amount: '按总价 30% 结算' }, { stage: '第二期（验收结算款）', ratio: '70%', condition: '验收合格并收到专票后 10 个工作日内', amount: '按总价 70% 结算' }] }
    case 'attachment_list':
      return { id, type, title: '合同附件清单', rows: [{ stage: '附件一：《需求规格与验收标准说明书》', ratio: '必签', condition: '与主合同具同等法律效力', amount: '1 份' }] }
    case 'callout':
      return { id, type, title: '法务合规提示', content: '金额超过 50,000 元的合同需走重大合同并行会签流程，严禁未审批提前用印。' }
    case 'divider':
      return { id, type }
    case 'signature':
      return { id, type, partyALabel: '甲方（盖章）', partyBLabel: '乙方（盖章）', signDate: '{{signDate}}' }
  }
}

function syncVarsFromBlock(blk: ContractBlock) {
  const jsonStr = JSON.stringify(blk)
  const regex = /\{\{([a-zA-Z0-9_]+)\}\}/g
  let m: RegExpExecArray | null
  while ((m = regex.exec(jsonStr)) !== null) {
    const key = m[1]
    if (!variables.value.some((v) => v.key === key)) {
      variables.value.push({ key, label: key, defaultValue: '', sourceType: 'MANUAL' })
    }
  }
}

function appendBlock(type: BlockType) {
  pushUndoSnapshot()
  const blk = createBlock(type)
  blocks.value.push(blk)
  syncVarsFromBlock(blk)
  selectedIdx.value = blocks.value.length - 1
}

function insertSnippet(sn: { title: string; type: BlockType; content: string }) {
  pushUndoSnapshot()
  blocks.value.push({ id: `blk_${Date.now()}_${Math.floor(Math.random() * 1000)}`, type: sn.type, title: sn.title, content: sn.content })
  selectedIdx.value = blocks.value.length - 1
  MessagePlugin.success(`已插入「${sn.title}」`)
}

function focusBlock(idx: number) {
  selectedIdx.value = idx
  const blk = blocks.value[idx]
  if (blk) document.getElementById(`cb-${blk.id}`)?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

function onPaletteDragStart(e: DragEvent, type: BlockType) {
  dragPaletteType = type
  dragBlockIdx = null
  e.dataTransfer?.setData('text/plain', type)
}

function onBlockDragStart(idx: number) {
  dragBlockIdx = idx
  dragPaletteType = null
}

function onCanvasDrop() {
  dragOverIdx.value = -1
  if (dragPaletteType) { appendBlock(dragPaletteType); dragPaletteType = null }
}

function onBlockDrop(targetIdx: number) {
  dragOverIdx.value = -1
  if (dragPaletteType) {
    pushUndoSnapshot()
    const blk = createBlock(dragPaletteType)
    blocks.value.splice(targetIdx, 0, blk)
    syncVarsFromBlock(blk)
    selectedIdx.value = targetIdx
    dragPaletteType = null
    return
  }
  if (dragBlockIdx !== null && dragBlockIdx !== targetIdx) {
    pushUndoSnapshot()
    const [moved] = blocks.value.splice(dragBlockIdx, 1)
    blocks.value.splice(targetIdx, 0, moved)
    selectedIdx.value = targetIdx
    dragBlockIdx = null
  }
}

function moveBlock(idx: number, delta: number) {
  const target = idx + delta
  if (target < 0 || target >= blocks.value.length) return
  pushUndoSnapshot()
  const [item] = blocks.value.splice(idx, 1)
  blocks.value.splice(target, 0, item)
  selectedIdx.value = target
}

function duplicateBlock(idx: number) {
  pushUndoSnapshot()
  const copy: ContractBlock = JSON.parse(JSON.stringify(blocks.value[idx]))
  copy.id = `blk_${Date.now()}_${Math.floor(Math.random() * 1000)}`
  copy.locked = false
  blocks.value.splice(idx + 1, 0, copy)
  selectedIdx.value = idx + 1
}

function removeBlock(idx: number) {
  if (blocks.value[idx]?.locked) {
    MessagePlugin.warning('该条款已被法务锁定，请先解锁后再删除')
    return
  }
  pushUndoSnapshot()
  blocks.value.splice(idx, 1)
  if (selectedIdx.value >= blocks.value.length) selectedIdx.value = blocks.value.length - 1
}

function addCustomTableColumn(blk: ContractBlock) {
  pushUndoSnapshot()
  if (!blk.tableHeaders) blk.tableHeaders = []
  if (!blk.tableCells) blk.tableCells = []
  blk.tableHeaders.push(`新列 ${blk.tableHeaders.length + 1}`)
  blk.tableCells.forEach((r) => r.push(''))
}

function removeCustomTableColumn(blk: ContractBlock, cIdx: number) {
  pushUndoSnapshot()
  blk.tableHeaders?.splice(cIdx, 1)
  blk.tableCells?.forEach((r) => r.splice(cIdx, 1))
}

function addCustomTableRow(blk: ContractBlock) {
  pushUndoSnapshot()
  const colCount = blk.tableHeaders?.length || 3
  if (!blk.tableCells) blk.tableCells = []
  blk.tableCells.push(Array.from({ length: colCount }, () => ''))
}

function fillCustomTableFromDataset(blk: ContractBlock) {
  if (lastDatasetRows.value.length === 0) return
  pushUndoSnapshot()
  const cols = Object.keys(lastDatasetRows.value[0])
  blk.tableHeaders = cols
  blk.tableCells = lastDatasetRows.value.map((row) => cols.map((c) => String(row[c] ?? '')))
  MessagePlugin.success(`已将 ${lastDatasetRows.value.length} 行数据灌入自由动态表格`)
}

function openSignPad() {
  signPadVisible.value = true
  nextTick(() => clearSignPad())
}

function clearSignPad() {
  const canvas = signCanvasRef.value
  if (!canvas) return
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, canvas.width, canvas.height)
}

function startSignDraw(e: MouseEvent) {
  const canvas = signCanvasRef.value
  if (!canvas) return
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  signing = true
  const rect = canvas.getBoundingClientRect()
  ctx.strokeStyle = '#0f172a'
  ctx.lineWidth = 2.6
  ctx.lineCap = 'round'
  ctx.beginPath()
  ctx.moveTo(e.clientX - rect.left, e.clientY - rect.top)
}

function moveSignDraw(e: MouseEvent) {
  if (!signing || !signCanvasRef.value) return
  const ctx = signCanvasRef.value.getContext('2d')
  if (!ctx) return
  const rect = signCanvasRef.value.getBoundingClientRect()
  ctx.lineTo(e.clientX - rect.left, e.clientY - rect.top)
  ctx.stroke()
}

function endSignDraw() { signing = false }

function saveSignPad() {
  if (!signCanvasRef.value || !selectedBlock.value) return
  pushUndoSnapshot()
  selectedBlock.value.imageDataUrl = signCanvasRef.value.toDataURL('image/png')
  signPadVisible.value = false
  MessagePlugin.success('手写签名已嵌入合同画布')
}

function triggerSignImgUpload() { signImgRef.value?.click() }

function onSignImgPicked(ev: Event) {
  const input = ev.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file || !selectedBlock.value) return
  const reader = new FileReader()
  reader.onload = () => {
    pushUndoSnapshot()
    selectedBlock.value!.imageDataUrl = String(reader.result || '')
    MessagePlugin.success('图片/印章已嵌入合同画布')
  }
  reader.readAsDataURL(file)
  input.value = ''
}

function autoNumberClauses() {
  const cnNums = ['一', '二', '三', '四', '五', '六', '七', '八', '九', '十', '十一', '十二', '十三', '十四', '十五']
  pushUndoSnapshot()
  let seq = 0
  for (const b of blocks.value) {
    if (['clause', 'amount_table', 'nda_ip', 'dispute', 'attachment_list'].includes(b.type) && b.title) {
      const clean = b.title.replace(/^第[一二三四五六七八九十百\d]+条[\s、：:]*/u, '').trim()
      b.title = `${seq < cnNums.length ? `第${cnNums[seq]}条` : `第${seq + 1}条`} ${clean}`
      seq++
    }
  }
  MessagePlugin.success(`已自动重排 ${seq} 个条款编号`)
}

function extractVariablesFromCanvas() {
  const jsonStr = JSON.stringify(blocks.value)
  const regex = /\{\{([a-zA-Z0-9_]+)\}\}/g
  const found = new Set<string>()
  let m: RegExpExecArray | null
  while ((m = regex.exec(jsonStr)) !== null) found.add(m[1])
  let added = 0
  for (const k of found) {
    if (!variables.value.some((v) => v.key === k)) {
      variables.value.push({ key: k, label: k, defaultValue: '', sourceType: 'MANUAL' })
      added++
    }
  }
  rightTab.value = 'vars'
  MessagePlugin.success(`扫描完成：共识别 ${found.size} 个变量，新增补齐 ${added} 个`)
}

function countVarUsage(key: string): number {
  if (!key) return 0
  return JSON.stringify(blocks.value).split(`{{${key}}}`).length - 1
}

function appendVarToSelectedContent(key: string) {
  if (!selectedBlock.value) return
  pushUndoSnapshot()
  selectedBlock.value.content = (selectedBlock.value.content || '') + `{{${key}}}`
}

function addTableRow(blk: ContractBlock) {
  pushUndoSnapshot()
  if (!blk.rows) blk.rows = []
  blk.rows.push({ stage: '新增项目', ratio: '10%', condition: '触发条件说明', amount: '待定' })
}

function addVariable() {
  variables.value.push({ key: `var_${variables.value.length + 1}`, label: '自定义字段', defaultValue: '', sourceType: 'MANUAL' })
  markDirty()
}

function renderText(raw?: string): string {
  return renderTemplateText(raw, resolvedVarMap.value, variables.value)
}

function renderRichHtml(raw?: string): string {
  if (!raw) return ''
  if (viewMode.value === 'design') {
    const escaped = escapeHtml(raw)
    return escaped.replace(/\{\{([a-zA-Z0-9_]+)\}\}/g, (_m, key) => {
      const v = variables.value.find((item) => item.key === key)
      const cls =
        v?.sourceType === 'SQL' ? 'var-pill is-sql'
          : v?.sourceType === 'API' ? 'var-pill is-api'
            : v?.sourceType === 'FORMULA' ? 'var-pill is-formula'
              : v?.sourceType === 'FIXED' ? 'var-pill is-fixed' : 'var-pill'
      return `<span class="${cls}">{{${key}}}</span>`
    })
  }
  return escapeHtml(renderText(raw))
}

function rmbUpperFor(rawExpr?: string): string {
  return numberToRmbUpper(renderText(rawExpr))
}

async function polishSelectedBlock(mode: string) {
  if (!selectedBlock.value) return
  polishingMode.value = mode
  try {
    const { data } = await request.post<ApiResult<{ polishedContent: string }>>('/doc-studio/contract-templates/ai-polish', {
      title: selectedBlock.value.title || '', content: selectedBlock.value.content || '', mode
    })
    if (data.data?.polishedContent) {
      pushUndoSnapshot()
      selectedBlock.value.content = data.data.polishedContent
      MessagePlugin.success('AI 法务润色已写入当前条款')
    }
  } finally { polishingMode.value = '' }
}

async function runAiRiskReview() {
  reviewing.value = true
  try {
    const { data } = await request.post<ApiResult<any>>('/doc-studio/contract-templates/ai-review', {
      name: tplMeta.name, blocksJson: JSON.stringify(blocks.value)
    })
    reviewReport.value = data.data
    reviewDialogVisible.value = true
  } finally { reviewing.value = false }
}

function fixMissingBlock(type: BlockType) {
  appendBlock(type)
  MessagePlugin.success(`已补全「${blockLabel(type)}」到合同末尾`)
}

async function loadDataSources() {
  try {
    const { data } = await request.get<ApiResult<any>>('/doc-studio/contract-templates/data-sources')
    dbOrders.value = data.data?.orders || []
    sqlPresets.value = data.data?.sqlPresets || []
    if (!customSql.value && sqlPresets.value.length > 0) customSql.value = sqlPresets.value[0].sql
  } catch { /* ignore */ }
}

function applyOaOrderToVars(orderId: any) {
  const o = dbOrders.value.find((item) => item.id === orderId)
  if (!o) return
  const mapping: Record<string, string> = {
    contractNo: String(o.order_no || ''), projectName: String(o.title || ''),
    totalAmount: String(o.amount || ''), partyAContact: String(o.applicant_name || ''),
    partyB: String(o.item_spec || '合作方有限公司')
  }
  let updated = 0
  for (const [k, val] of Object.entries(mapping)) {
    const target = variables.value.find((v) => v.key === k)
    if (target && target.sourceType !== 'FIXED') { target.defaultValue = val; target.sourceType = 'SQL'; updated++ }
  }
  viewMode.value = 'preview'
  MessagePlugin.success(`已从审批单 ${o.order_no} 联动填充 ${updated} 个变量`)
}

async function runSqlBind() {
  if (!customSql.value.trim()) { MessagePlugin.warning('请输入只读 SELECT SQL'); return }
  runningSql.value = true
  sqlResultMsg.value = ''
  try {
    const { data } = await request.post<ApiResult<{ rowCount: number; values: Record<string, string>; previewRows: any[]; costMs: number }>>(
      '/doc-studio/contract-templates/sql-bind', { sql: customSql.value }
    )
    const vals = data.data?.values || {}
    lastDatasetRows.value = data.data?.previewRows || []
    let matched = 0
    for (const [col, val] of Object.entries(vals)) {
      const existing = variables.value.find((v) => v.key.toLowerCase() === col.toLowerCase())
      if (existing) {
        if (existing.sourceType !== 'FIXED') { existing.defaultValue = val; existing.sourceType = 'SQL'; matched++ }
      } else {
        variables.value.push({ key: col, label: col, defaultValue: val, sourceType: 'SQL' })
        matched++
      }
    }
    sqlResultMsg.value = `SQL 成功（${data.data?.costMs ?? 0}ms，${data.data?.rowCount ?? 0} 行），更新 ${matched} 个变量。`
    viewMode.value = 'preview'
    MessagePlugin.success(sqlResultMsg.value)
  } finally { runningSql.value = false }
}

function addDataSet(type: 'API' | 'SQL') {
  const idx = pageSettings.datasets.length + 1
  pageSettings.datasets.push({
    id: `ds_${type.toLowerCase()}_${idx}`,
    name: type === 'API' ? `业务接口数据集 ${idx}` : `数据库查询集 ${idx}`,
    type,
    method: 'GET',
    url: type === 'API' ? 'http://127.0.0.1:8080/actuator/health' : '',
    headersJson: '',
    bodyJson: '',
    sql: type === 'SQL' ? 'SELECT order_no AS "contractNo", title AS "projectName", amount AS "totalAmount", applicant_name AS "partyAContact" FROM oa_approval_order ORDER BY id DESC LIMIT 1' : ''
  })
  markDirty()
}

function countVarsByDataset(dsId: string): number {
  return variables.value.filter((v) => v.datasetId === dsId).length
}

async function executeDataSets(targetDatasets: ContractDataSet[]) {
  if (!targetDatasets.length) return
  runningDatasets.value = true
  datasetBatchMsg.value = ''
  try {
    const params: Record<string, string> = {}
    for (const v of variables.value) {
      if (v.key && v.defaultValue) params[v.key] = v.defaultValue
    }
    const { data } = await request.post<ApiResult<{ requestCount: number; totalCostMs: number; results: Record<string, any> }>>(
      '/doc-studio/contract-templates/datasets/execute',
      { datasets: targetDatasets, params }
    )
    const results = data.data?.results || {}
    let updatedVars = 0
    for (const ds of targetDatasets) {
      const r = results[ds.id]
      if (!r) continue
      if (!r.ok) {
        ds.lastError = r.error || '请求失败'
        continue
      }
      ds.lastError = ''
      ds.lastCostMs = r.costMs ?? 0
      const vals: Record<string, string> = r.values || {}
      ds.lastFieldCount = Object.keys(vals).length
      if (Array.isArray(r.previewRows) && r.previewRows.length > 0) {
        lastDatasetRows.value = r.previewRows
      }
      // 1. 优先填充显式绑定到该 datasetId 的变量（支持 fieldPath 别名映射）
      for (const v of variables.value) {
        if (v.sourceType === 'FIXED' || v.sourceType === 'FORMULA') continue
        if (v.datasetId === ds.id) {
          const hit = resolveFieldFromDataset(vals, v.key, v.fieldPath)
          if (hit !== undefined) {
            v.defaultValue = hit
            updatedVars++
          }
        }
      }
      // 2. 若某 API/SQL 变量未显式选 datasetId，也尝试按同名 key 自动回填
      for (const v of variables.value) {
        if ((v.sourceType === 'API' || v.sourceType === 'SQL') && !v.datasetId) {
          const hit = resolveFieldFromDataset(vals, v.key, v.fieldPath)
          if (hit !== undefined) {
            v.defaultValue = hit
            v.datasetId = ds.id
            updatedVars++
          }
        }
      }
    }
    datasetBatchMsg.value = `并发执行 ${data.data?.requestCount ?? targetDatasets.length} 个数据集（共仅发 ${data.data?.requestCount ?? targetDatasets.length} 次请求，${data.data?.totalCostMs ?? 0}ms），已刷新 ${updatedVars} 个变量。`
    viewMode.value = 'preview'
    MessagePlugin.success(datasetBatchMsg.value)
  } finally {
    runningDatasets.value = false
  }
}

async function runApiBind() {
  if (!apiUrl.value.trim()) { MessagePlugin.warning('请输入 HTTP 接口 URL'); return }
  runningApi.value = true
  apiResultMsg.value = ''
  try {
    const { data } = await request.post<ApiResult<{ statusCode: number; values: Record<string, string>; previewRows: any[]; costMs: number }>>(
      '/doc-studio/contract-templates/api-bind',
      { url: apiUrl.value, method: apiMethod.value, headersJson: apiHeadersJson.value, bodyJson: apiBodyJson.value }
    )
    const vals = data.data?.values || {}
    if (data.data?.previewRows?.length) lastDatasetRows.value = data.data.previewRows
    let matched = 0
    for (const [k, val] of Object.entries(vals)) {
      const existing = variables.value.find((v) => v.key.toLowerCase() === k.toLowerCase())
      if (existing) {
        if (existing.sourceType !== 'FIXED') { existing.defaultValue = val; existing.sourceType = 'API'; matched++ }
      } else if (!k.includes('.')) {
        variables.value.push({ key: k, label: k, defaultValue: val, sourceType: 'API' })
        matched++
      }
    }
    apiResultMsg.value = `HTTP ${data.data?.statusCode}（${data.data?.costMs ?? 0}ms），映射填充 ${matched} 个变量。`
    viewMode.value = 'preview'
    MessagePlugin.success(apiResultMsg.value)
  } finally { runningApi.value = false }
}

function applyTemplate(tpl: ContractTemplate) {
  tplMeta.id = tpl.id
  tplMeta.templateCode = tpl.templateCode
  tplMeta.name = tpl.name
  tplMeta.category = tpl.category || 'SERVICE'
  tplMeta.description = tpl.description || ''
  try {
    const ps = tpl.pageSettingsJson ? JSON.parse(tpl.pageSettingsJson) : {}
    pageSettings.orientation = ps.orientation || 'portrait'
    pageSettings.padding = ps.padding || 48
    pageSettings.fontFamily =
      !ps.fontFamily || ps.fontFamily.includes('SimSun')
        ? "'Microsoft YaHei','PingFang SC','Hiragino Sans GB',sans-serif"
        : ps.fontFamily
    pageSettings.customFontName = ps.customFontName || ''
    pageSettings.fontSize = ps.fontSize || 14
    pageSettings.lineHeight = ps.lineHeight || 1.8
    pageSettings.headerText = ps.headerText || ''
    pageSettings.footerText = ps.footerText || ''
    pageSettings.watermark = ps.watermark ?? ''
    pageSettings.watermarkOpacity = ps.watermarkOpacity ?? 5
    pageSettings.tileWatermark = Boolean(ps.tileWatermark)
    pageSettings.showPageGuides = ps.showPageGuides !== false
    pageSettings.showSeal = ps.showSeal !== false
    pageSettings.sealSubText = ps.sealSubText || '合同专用章'
    pageSettings.globalCustomCss = ps.globalCustomCss || ''
    pageSettings.datasets = Array.isArray(ps.datasets) ? ps.datasets : []
  } catch { pageSettings.watermark = ''; pageSettings.datasets = [] }
  try { blocks.value = JSON.parse(tpl.blocksJson) } catch { blocks.value = [] }
  try {
    const parsedVars = tpl.variablesJson ? JSON.parse(tpl.variablesJson) : []
    variables.value = parsedVars.map((v: any) => ({
      key: v.key || '',
      label: v.label || v.key || '',
      defaultValue: v.defaultValue || '',
      sourceType: v.sourceType || 'MANUAL',
      formula: v.formula || '',
      datasetId: v.datasetId || '',
      fieldPath: v.fieldPath || ''
    }))
  } catch { variables.value = [] }
  selectedIdx.value = blocks.value.length > 0 ? 0 : -1
  undoStack.value = []
  redoStack.value = []
  isDirty.value = false
}

function openFromLibrary(t: ContractTemplate) {
  selectedId.value = t.id
  applyTemplate(t)
  libraryVisible.value = false
}

function onSelectTemplate(val: any) {
  const found = templates.value.find((t) => t.id === val)
  if (found) applyTemplate(found)
}

async function saveBlockAsComponent(blk: ContractBlock) {
  const name = `${blk.title || blockLabel(blk.type)}（自定义组件）`
  await request.post('/doc-studio/components', {
    name,
    category: 'CUSTOM',
    icon: '🧩',
    description: `从合同模板「${tplMeta.name}」一键抽离保存`,
    blocksJson: JSON.stringify([blk])
  })
  await loadCustomComponents()
  MessagePlugin.success(`已将「${name}」保存到原子组件库！`)
}

function restoreLocalDraft() {
  try {
    const raw = localStorage.getItem(DRAFT_KEY)
    if (!raw) return
    const parsed = JSON.parse(raw)
    if (Array.isArray(parsed.blocks)) {
      pushUndoSnapshot()
      blocks.value = parsed.blocks
      if (Array.isArray(parsed.variables)) variables.value = parsed.variables
      if (parsed.name) tplMeta.name = parsed.name
      selectedIdx.value = blocks.value.length > 0 ? 0 : -1
      MessagePlugin.success('已恢复上次未保存的本地草稿')
    }
  } catch {
    MessagePlugin.error('草稿数据损坏，无法恢复')
  }
}

function openAiImportDialog() {
  aiSelectedFile.value = null
  aiParseResult.value = null
  aiImportVisible.value = true
}

function onAiDocPicked(ev: Event) {
  const input = ev.target as HTMLInputElement
  if (input.files?.[0]) {
    aiSelectedFile.value = input.files[0]
    aiParseResult.value = null
  }
  input.value = ''
}

function onAiDocDrop(ev: DragEvent) {
  const f = ev.dataTransfer?.files?.[0]
  if (f) {
    aiSelectedFile.value = f
    aiParseResult.value = null
  }
}

async function runAiDocParse() {
  if (!aiSelectedFile.value) return
  aiParsing.value = true
  try {
    const fd = new FormData()
    fd.append('file', aiSelectedFile.value)
    fd.append('parameterize', String(aiParameterize.value))
    const { data } = await request.post<ApiResult<any>>(
      '/doc-studio/contract-templates/ai-parse-doc',
      fd,
      { headers: { 'Content-Type': 'multipart/form-data' }, timeout: 120000 }
    )
    aiParseResult.value = data.data
    MessagePlugin.success(`解析成功：已智能拼装 ${data.data?.blocks?.length || 0} 个可编辑合同组件！`)
  } finally {
    aiParsing.value = false
  }
}

function applyAiParsedResult(mode: 'replace' | 'append') {
  if (!aiParseResult.value) return
  pushUndoSnapshot()
  const newBlocks: ContractBlock[] = JSON.parse(JSON.stringify(aiParseResult.value.blocks || []))
  const newVars: ContractVariable[] = JSON.parse(JSON.stringify(aiParseResult.value.variables || []))
  if (mode === 'replace') {
    tplMeta.id = null
    tplMeta.templateCode = ''
    selectedId.value = undefined
    tplMeta.name = aiParseResult.value.name || 'AI 解析生成合同'
    tplMeta.category = aiParseResult.value.category || 'SERVICE'
    tplMeta.description = aiParseResult.value.description || ''
    blocks.value = newBlocks
    variables.value = newVars
    selectedIdx.value = blocks.value.length > 0 ? 0 : -1
  } else {
    blocks.value.push(...newBlocks)
    for (const nv of newVars) {
      if (nv.key && !variables.value.some((v) => v.key === nv.key)) {
        variables.value.push(nv)
      }
    }
    selectedIdx.value = blocks.value.length - 1
  }
  aiImportVisible.value = false
  isDirty.value = true
  MessagePlugin.success(mode === 'replace' ? '已将 AI 拆解的合同组件加载到画布，可继续自由拖拽微调！' : '已追加到当前画布末尾')
}

function createBlankTemplate() {
  selectedId.value = undefined
  tplMeta.id = null
  tplMeta.templateCode = ''
  tplMeta.name = '未命名合同模板'
  tplMeta.category = 'SERVICE'
  tplMeta.description = ''
  blocks.value = []
  variables.value = []
  selectedIdx.value = -1
  undoStack.value = []
  redoStack.value = []
  isDirty.value = false
}

async function loadTemplates() {
  const { data } = await request.get<ApiResult<ContractTemplate[]>>('/doc-studio/contract-templates')
  templates.value = data.data || []
}

async function saveTemplate() {
  if (!tplMeta.name.trim() || blocks.value.length === 0) {
    MessagePlugin.warning('请填写模板名称并至少放置 1 个组件')
    return
  }
  saving.value = true
  try {
    takeSnapshot('保存前自动快照')
    const payload = {
      templateCode: tplMeta.templateCode || undefined,
      name: tplMeta.name.trim(),
      category: tplMeta.category,
      description: tplMeta.description,
      pageSettingsJson: JSON.stringify(pageSettings),
      blocksJson: JSON.stringify(blocks.value),
      variablesJson: JSON.stringify(variables.value)
    }
    const res = tplMeta.id
      ? await request.put<ApiResult<ContractTemplate>>(`/doc-studio/contract-templates/${tplMeta.id}`, payload)
      : await request.post<ApiResult<ContractTemplate>>('/doc-studio/contract-templates', payload)
    MessagePlugin.success('合同模板已保存，可在「模板管理库」中统一管理')
    isDirty.value = false
    localStorage.removeItem(DRAFT_KEY)
    hasLocalDraft.value = false
    if (res.data.data) {
      emitEmbedEvent('CONTRACT_SAVED', {
        templateId: res.data.data.id,
        templateCode: res.data.data.templateCode,
        name: res.data.data.name,
        viewUrl: `${window.location.origin}/contract-view/${res.data.data.id}?embed=1`
      })
    }
    await loadTemplates()
    if (res.data.data) { selectedId.value = res.data.data.id; applyTemplate(res.data.data) }
  } finally { saving.value = false }
}

async function cloneById(id: number) {
  const { data } = await request.post<ApiResult<ContractTemplate>>(`/doc-studio/contract-templates/${id}/clone`)
  MessagePlugin.success('已克隆副本')
  await loadTemplates()
  if (data.data) { selectedId.value = data.data.id; applyTemplate(data.data); libraryVisible.value = false }
}

async function deleteById(id: number) {
  await request.delete(`/doc-studio/contract-templates/${id}`)
  MessagePlugin.success('已删除合同模板')
  if (tplMeta.id === id) { tplMeta.id = null; selectedId.value = undefined }
  await loadTemplates()
}

function buildFullPrintHtml(): string {
  const resolve = (raw?: string) => escapeHtml(renderText(raw))
  const bodyHtml = blocks.value
    .filter((b) => evaluateShowWhen(b.style?.showWhen))
    .map((b) => {
      if (b.type === 'page_break') return `<div style="page-break-after:always;break-after:page;"></div>`
      const wrapStart = `<div style="${b.style?.keepTogether !== false ? 'break-inside:avoid;page-break-inside:avoid;' : ''}${b.style?.pageBreakBefore ? 'break-before:page;page-break-before:always;' : ''}${b.style?.customCss ? `${b.style.customCss};` : ''}">`
      const wrapEnd = `</div>`
      if (b.type === 'row_container') {
        const tds = (b.nestedCols || []).map((col) => `<td style="vertical-align:top;padding:8px 10px;${b.innerDivider ? 'border:1px solid #0f172a;' : 'border:none;'}">${(col.items || []).map((ch) => ch.kind === 'title' ? `<div style="font-weight:700;text-align:${ch.align || 'left'};margin-bottom:4px;">${resolve(ch.text)}</div>` : ch.kind === 'kv' ? `<div style="line-height:1.9;"><span>${resolve(ch.label)}</span><span style="${ch.underline ? 'border-bottom:1px solid #0f172a;padding:0 6px;' : ''}">${resolve(ch.text)}</span></div>` : `<div>${resolve(ch.text)}</div>`).join('')}</td>`).join('')
        return `${wrapStart}<table style="width:100%;border-collapse:collapse;margin:10px 0;${b.outerBorder ? 'border:1px solid #0f172a;' : ''}"><tr>${tds}</tr></table>${wrapEnd}`
      }
      if (b.type === 'rich_grid_table') {
        const trs = (b.gridRows || []).map((row) => `<tr style="break-inside:avoid;page-break-inside:avoid;">${row.map((c) => `<td colspan="${c.colspan || 1}" style="border:1px solid #0f172a;padding:6px 8px;text-align:${c.align || 'left'};font-weight:${c.bold ? 700 : 400};${c.bg ? `background:${c.bg};` : ''}">${resolve(c.text)}</td>`).join('')}</tr>`).join('')
        return `${wrapStart}<div style="margin:12px 0;">${b.title ? `<div style="font-weight:600;margin-bottom:4px;">${resolve(b.title)}</div>` : ''}<table style="width:100%;border-collapse:collapse;font-size:13px;"><tbody>${trs}</tbody></table></div>${wrapEnd}`
      }
      if (b.type === 'inline_flow') {
        const segs = (b.segments || []).map((s) => s.kind === 'slot' ? `<span style="display:inline-block;min-width:${s.minWidth || 90}px;border-bottom:1px solid #0f172a;text-align:center;padding:0 6px;">${resolve(s.text)}</span>` : `<span style="font-weight:${s.bold ? 700 : 400};">${resolve(s.text)}</span>`).join('')
        return `${wrapStart}<div style="margin:8px 0;line-height:2;text-align:${b.style?.textAlign || 'left'};">${segs}</div>${wrapEnd}`
      }
      if (b.type === 'trade_meta') return `${wrapStart}<table style="width:100%;border:none;margin-bottom:12px;"><tr><td style="border:none;vertical-align:top;"><div><strong>${resolve(b.partyALabel || '卖方')}：</strong>${resolve(b.partyAName)}</div><div style="margin-top:14px;"><strong>${resolve(b.partyBLabel || '买方')}：</strong>${resolve(b.partyBName)}</div></td><td style="border:none;vertical-align:top;width:270px;"><div><strong>合同编号：</strong>${resolve(b.contractNo)}</div><div><strong>签订地点：</strong>${resolve(b.signCity)}</div><div><strong>签订时间：</strong>${resolve(b.signDate)}</div></td></tr></table>${wrapEnd}`
      if (b.type === 'trade_table') {
        const ths = (b.tableHeaders || []).map((h) => `<th style="border:1px solid #0f172a;padding:6px;text-align:center;">${resolve(h)}</th>`).join('')
        const trs = (b.tableCells || []).map((r) => `<tr>${r.map((c) => `<td style="border:1px solid #0f172a;padding:6px;text-align:center;">${resolve(c)}</td>`).join('')}</tr>`).join('')
        const sumRow = b.totalAmount ? `<tr><td style="border:1px solid #0f172a;padding:6px;text-align:center;font-weight:600;">总金额（人民币）</td><td colspan="${Math.max(1, (b.tableHeaders?.length || 2) - 1)}" style="border:1px solid #0f172a;padding:6px;text-align:center;font-weight:700;">￥${resolve(b.totalAmount)}</td></tr>` : ''
        return `${wrapStart}<div style="margin:10px 0;">${b.title ? `<div style="font-weight:600;margin-bottom:4px;">${resolve(b.title)}</div>` : ''}<table style="width:100%;border-collapse:collapse;font-size:12.5px;"><thead><tr>${ths}</tr></thead><tbody>${trs}${sumRow}</tbody></table></div>${wrapEnd}`
      }
      if (b.type === 'underline_field') return `${wrapStart}<div style="display:flex;align-items:baseline;gap:8px;margin:6px 0;line-height:1.9;"><span style="white-space:nowrap;">${resolve(b.title)}</span><span style="flex:1;border-bottom:1px solid #0f172a;padding:0 6px;">${resolve(b.content)}</span></div>${wrapEnd}`
      if (b.type === 'nested_clause') return `${wrapStart}<div style="margin:10px 0;"><div style="font-weight:600;margin-bottom:4px;">${resolve(b.title)}</div>${(b.subItems || []).map((s) => `<div style="padding-left:1.5em;border-bottom:1px solid #cbd5e1;padding-bottom:3px;margin:4px 0;">${resolve(s)}</div>`).join('')}</div>${wrapEnd}`
      if (b.type === 'trade_signature') return `${wrapStart}<table style="width:100%;border-collapse:collapse;margin-top:16px;"><tr><th style="width:50%;border:1px solid #0f172a;padding:6px;text-align:center;">卖　　方</th><th style="width:50%;border:1px solid #0f172a;padding:6px;text-align:center;">买　　方</th></tr><tr><td style="border:1px solid #0f172a;padding:8px 10px;vertical-align:top;line-height:1.95;"><div>卖方（章）：${resolve(b.sellerName)}</div><div>住所：${resolve(b.sellerAddress)}</div><div>法定代表人：</div><div>业务联系人：</div><div>电话：</div><div>开户银行：${resolve(b.sellerBank)}</div><div>账号：${resolve(b.sellerAccount)}</div><div>邮政编码：</div></td><td style="border:1px solid #0f172a;padding:8px 10px;vertical-align:top;line-height:1.95;"><div>买方（章）：${resolve(b.buyerName)}</div><div>住所：${resolve(b.buyerAddress)}</div><div>法定代表人：</div><div>业务联系人：</div><div>电话：</div><div>开户银行：${resolve(b.buyerBank)}</div><div>账号：${resolve(b.buyerAccount)}</div><div>邮政编码：</div></td></tr></table><div style="text-align:right;margin-top:8px;">合同有效期限 <span style="display:inline-block;min-width:130px;text-align:center;border-bottom:1px solid #0f172a;">${resolve(b.validFrom)}</span> 至 <span style="display:inline-block;min-width:130px;text-align:center;border-bottom:1px solid #0f172a;">${resolve(b.validTo)}</span></div>${wrapEnd}`
      if (b.type === 'spacer') return `<div style="height:${b.spacerHeight || 28}px;"></div>`
      if (b.type === 'toc') return `<div style="border:1px solid #cbd5e1;padding:12px;margin:12px 0;"><strong>${resolve(b.title || '目录')}</strong><ol style="margin:6px 0 0;padding-left:20px;">${computedTocItems.value.map((t) => `<li>${escapeHtml(t)}</li>`).join('')}</ol></div>`
      if (b.type === 'multi_col') return `<table style="width:100%;border-collapse:collapse;margin:12px 0;"><tr>${(b.colBoxes || []).map((c) => `<td style="border:1px solid #cbd5e1;padding:10px;vertical-align:top;"><strong>${resolve(c.title)}</strong><div style="margin-top:4px;white-space:pre-wrap;">${resolve(c.content)}</div></td>`).join('')}</tr></table>`
      if (b.type === 'heading') return `<h2 style="margin:12px 0 6px;">${resolve(b.title)}</h2>`
      if (b.type === 'paragraph') return `<p style="margin:8px 0;text-indent:${b.indent !== false ? '2em' : '0'};font-weight:${b.bold ? '700' : '400'};font-style:${b.italic ? 'italic' : 'normal'};white-space:pre-wrap;">${resolve(b.content)}</p>`
      if (b.type === 'kv_grid') return `<table style="width:100%;border-collapse:collapse;margin:12px 0;">${(b.kvItems || []).map((k) => `<tr><th style="border:1px solid #cbd5e1;padding:6px;background:#f8fafc;width:28%;text-align:left;">${resolve(k.label)}</th><td style="border:1px solid #cbd5e1;padding:6px;">${resolve(k.value)}</td></tr>`).join('')}</table>`
      if (b.type === 'custom_table') return `<div style="margin:14px 0;">${b.title ? `<h3 style="margin:0 0 6px;">${resolve(b.title)}</h3>` : ''}<table style="width:100%;border-collapse:collapse;font-size:13px;"><thead><tr>${(b.tableHeaders || []).map((h) => `<th style="border:1px solid #94a3b8;padding:6px;background:#f8fafc;">${resolve(h)}</th>`).join('')}</tr></thead><tbody>${(b.tableCells || []).map((r) => `<tr>${r.map((c) => `<td style="border:1px solid #94a3b8;padding:6px;">${resolve(c)}</td>`).join('')}</tr>`).join('')}</tbody></table></div>`
      if (b.type === 'checkbox_group') return `<div style="margin:12px 0;"><strong>${resolve(b.title)}</strong><div style="margin-top:6px;">${(b.checkOptions || []).map((o) => `<span style="margin-right:16px;">${o.checked ? '☑' : '☐'} ${resolve(o.label)}</span>`).join('')}</div></div>`
      if (b.type === 'hand_sign' && b.imageDataUrl) return `<div style="margin:14px 0;"><div><strong>${resolve(b.title)}</strong></div><img src="${b.imageDataUrl}" style="max-height:110px;margin-top:6px;" /></div>`
      if (b.type === 'header') return `<div style="text-align:${b.align || 'center'};margin-bottom:20px;"><h1 style="margin:0 0 8px;font-size:22px;">${resolve(b.title)}</h1><div style="color:#475569;font-size:13px;">${resolve(b.subtitle)}</div></div>`
      if (b.type === 'parties') return `<table style="width:100%;border-collapse:collapse;margin:14px 0;"><tr><td style="width:50%;border:1px solid #cbd5e1;padding:10px;vertical-align:top;"><strong>${resolve(b.partyALabel)}</strong><div style="margin-top:6px;font-size:15px;">${resolve(b.partyAName)}</div><div style="color:#475569;font-size:12px;">${resolve(b.partyAContact)}</div></td><td style="width:50%;border:1px solid #cbd5e1;padding:10px;vertical-align:top;"><strong>${resolve(b.partyBLabel)}</strong><div style="margin-top:6px;font-size:15px;">${resolve(b.partyBName)}</div><div style="color:#475569;font-size:12px;">${resolve(b.partyBContact)}</div></td></tr></table>`
      if (b.type === 'clause' || b.type === 'nda_ip' || b.type === 'dispute') return `<div style="margin:14px 0;"><h3 style="margin:0 0 6px;font-size:15px;">${resolve(b.title)}</h3><p style="margin:0;line-height:1.8;text-indent:2em;white-space:pre-wrap;">${resolve(b.content)}</p></div>`
      if (b.type === 'amount_table' || b.type === 'attachment_list') {
        const rowsHtml = (b.rows || []).map((r) => `<tr><td>${resolve(r.stage)}</td><td>${resolve(r.ratio)}</td><td>${resolve(r.condition)}</td><td>${resolve(r.amount)}</td></tr>`).join('')
        const upper = b.type === 'amount_table' ? rmbUpperFor(b.totalAmount) : ''
        return `<div style="margin:16px 0;"><h3 style="margin:0 0 6px;font-size:15px;">${resolve(b.title)}</h3>${b.totalAmount ? `<div style="margin-bottom:8px;">合同总金额：<strong>¥ ${resolve(b.totalAmount)}</strong>${upper ? `（人民币大写：${escapeHtml(upper)}）` : ''}</div>` : ''}<table style="width:100%;border-collapse:collapse;font-size:13px;"><thead><tr><th style="border:1px solid #94a3b8;padding:6px;background:#f8fafc;">项目/阶段</th><th style="border:1px solid #94a3b8;padding:6px;background:#f8fafc;">比例/要求</th><th style="border:1px solid #94a3b8;padding:6px;background:#f8fafc;">说明</th><th style="border:1px solid #94a3b8;padding:6px;background:#f8fafc;">金额/备注</th></tr></thead><tbody>${rowsHtml}</tbody></table></div>`
      }
      if (b.type === 'callout') return `<div style="margin:14px 0;padding:10px 14px;border-left:4px solid #d97706;background:#fffbeb;"><strong>${resolve(b.title)}</strong><div style="margin-top:4px;font-size:13px;">${resolve(b.content)}</div></div>`
      if (b.type === 'divider') return `<hr style="border:none;border-top:1px solid #cbd5e1;margin:18px 0;" />`
      if (b.type === 'qrcode') return `<div style="margin:12px 0;font-size:12px;color:#475569;">[防伪验真编号：${resolve(b.subtitle || '{{contractNo}}')}]</div>`
      return `<table style="width:100%;margin-top:36px;border:none;"><tr><td style="width:50%;border:none;vertical-align:top;"><strong>${resolve(b.partyALabel)}</strong><div style="margin-top:28px;">授权代表签字：__________________</div><div style="margin-top:10px;">日期：${resolve(b.signDate)}</div></td><td style="width:50%;border:none;vertical-align:top;"><strong>${resolve(b.partyBLabel)}</strong><div style="margin-top:28px;">授权代表签字：__________________</div><div style="margin-top:10px;">日期：${resolve(b.signDate)}</div></td></tr></table>`
    })
    .join('')
  return `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"/><title>${escapeHtml(tplMeta.name)}</title><style>@page{size:A4 ${pageSettings.orientation};margin:16mm;@bottom-center{content:"第 " counter(page) " 页 / 共 " counter(pages) " 页";font-size:11px;color:#000000;}}body{font-family:${effectiveFontFamily.value};color:#000000;padding:${pageSettings.padding}px;font-size:${pageSettings.fontSize}px;line-height:${pageSettings.lineHeight};}thead{display:table-header-group;}tr,table{break-inside:avoid;page-break-inside:avoid;}h1,h2,h3{break-after:avoid;page-break-after:avoid;}td{border:1px solid #000000;padding:6px 8px;color:#000000;}@media print{body{padding:0;}}${pageSettings.globalCustomCss || ''}</style></head><body>${bodyHtml}</body></html>`
}

function downloadBlob(content: string, filename: string, mime: string) {
  const blob = new Blob([content], { type: mime })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  a.click()
  URL.revokeObjectURL(url)
}

async function onExportClick(item: any) {
  const val = item?.value
  if (tplMeta.id && ['pdf_download', 'pdf_print', 'word', 'md'].includes(val)) {
    request.post(`/doc-studio/contract-templates/${tplMeta.id}/use`).catch(() => {})
  }
  if (val === 'pdf_download') {
    if (blocks.value.length === 0) {
      MessagePlugin.warning('当前画布为空，请先添加合同内容再导出 PDF')
      return
    }
    const paperEl = paperRef.value || (document.querySelector('.cs-paper') as HTMLElement | null)
    if (!paperEl) return
    exportingPdf.value = true
    const prevMode = viewMode.value
    try {
      viewMode.value = 'preview'
      await nextTick()
      await exportPaperToPdf(paperEl, {
        filename: tplMeta.name || 'contract',
        orientation: pageSettings.orientation
      })
      MessagePlugin.success(`已导出 PDF：${tplMeta.name || 'contract'}.pdf`)
    } catch (err: any) {
      MessagePlugin.error(`PDF 导出失败：${err?.message || '请稍后重试'}`)
    } finally {
      viewMode.value = prevMode
      exportingPdf.value = false
    }
  } else if (val === 'pdf_print') {
    const win = window.open('', '_blank', 'width=900,height=980')
    if (!win) { MessagePlugin.warning('请允许弹窗以打印/导出 PDF'); return }
    win.document.write(buildFullPrintHtml())
    win.document.close()
    win.focus()
    setTimeout(() => win.print(), 200)
  } else if (val === 'word') {
    downloadBlob(buildFullPrintHtml(), `${tplMeta.name || 'contract'}.doc`, 'application/msword;charset=utf-8')
    MessagePlugin.success('已导出 Word (.doc)')
  } else if (val === 'md') {
    const md = blocks.value.map((b) => `## ${renderText(b.title || blockLabel(b.type))}\n\n${renderText(b.content || b.subtitle || '')}\n`).join('\n')
    downloadBlob(md, `${tplMeta.name || 'contract'}.md`, 'text/markdown;charset=utf-8')
    MessagePlugin.success('已导出 Markdown (.md)')
  } else if (val === 'json_export') {
    downloadBlob(JSON.stringify({ meta: tplMeta, pageSettings, blocks: blocks.value, variables: variables.value }, null, 2), `${tplMeta.name || 'template'}.json`, 'application/json;charset=utf-8')
  } else if (val === 'json_import') {
    importJsonRef.value?.click()
  }
}

async function onImportJsonPicked(ev: Event) {
  const input = ev.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  try {
    const parsed = JSON.parse(await file.text())
    if (Array.isArray(parsed.blocks)) {
      pushUndoSnapshot()
      blocks.value = parsed.blocks
      if (Array.isArray(parsed.variables)) variables.value = parsed.variables
      if (parsed.meta?.name) tplMeta.name = parsed.meta.name
      MessagePlugin.success('已导入 JSON 模板备份')
    }
  } catch { MessagePlugin.error('JSON 格式无效') }
  finally { input.value = '' }
}

function sendToOaApproval() {
  const amtVar = variables.value.find((v) => v.key.toLowerCase().includes('amount'))
  const rawNum = amtVar ? Number(String(amtVar.defaultValue || '').replace(/,/g, '')) : 50000
  const amount = Number.isFinite(rawNum) && rawNum > 0 ? rawNum : 50000
  const partyB = variables.value.find((v) => v.key === 'partyB')?.defaultValue || ''
  router.push({
    path: '/approvals',
    query: {
      fromContract: '1',
      bizType: amount > 50000 ? 'MAJOR_CONTRACT' : 'CONTRACT',
      title: `${tplMeta.name}用印审批`,
      amount: String(amount),
      itemSpec: partyB ? `合同对方：${partyB}（源自可视化合同画板：${tplMeta.name}）` : `源自可视化合同画板：${tplMeta.name}`
    }
  })
}

function handleKeydown(e: KeyboardEvent) {
  const tag = (e.target as HTMLElement | null)?.tagName
  const isEditingInput = tag === 'INPUT' || tag === 'TEXTAREA' || (e.target as HTMLElement | null)?.isContentEditable
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') { e.preventDefault(); saveTemplate(); return }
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

let draftTimer: ReturnType<typeof setTimeout> | null = null
watch([blocks, variables], () => {
  if (!isDirty.value || blocks.value.length === 0) return
  if (draftTimer) clearTimeout(draftTimer)
  draftTimer = setTimeout(() => {
    try {
      localStorage.setItem(DRAFT_KEY, JSON.stringify({
        name: tplMeta.name,
        blocks: blocks.value,
        variables: variables.value,
        savedAt: Date.now()
      }))
      hasLocalDraft.value = true
    } catch { /* ignore quota */ }
  }, 800)
}, { deep: true })

onBeforeRouteLeave(() => {
  if (isDirty.value && blocks.value.length > 0) {
    return window.confirm('当前合同模板有未保存的修改（已自动备份至本地草稿），确定要离开吗？')
  }
  return true
})

onMounted(async () => {
  window.addEventListener('keydown', handleKeydown)
  window.addEventListener('beforeunload', handleBeforeUnload)
  if (typeof ResizeObserver !== 'undefined') {
    canvasResizeObserver = new ResizeObserver((entries) => {
      requestAnimationFrame(() => {
        for (const e of entries) {
          if (e.contentRect.width > 0) canvasAreaWidth.value = e.contentRect.width
        }
      })
    })
    if (canvasAreaRef.value) canvasResizeObserver.observe(canvasAreaRef.value)
    paperResizeObserver = new ResizeObserver((entries) => {
      requestAnimationFrame(() => {
        for (const e of entries) {
          if (e.contentRect.height > 0) paperNaturalHeight.value = Math.max(1120, Math.ceil(e.contentRect.height))
        }
      })
    })
    if (paperRef.value) paperResizeObserver.observe(paperRef.value)
  }
  loadCustomComponents()
  await Promise.all([loadTemplates(), loadDataSources()])
  const routeId = Number(route.params.id)
  if (!Number.isNaN(routeId) && routeId > 0) {
    const target = templates.value.find((t) => t.id === routeId)
    if (target) {
      selectedId.value = target.id
      applyTemplate(target)
      return
    }
  }
  createBlankTemplate()
  if (route.query.aiImport === '1') {
    openAiImportDialog()
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleKeydown)
  window.removeEventListener('beforeunload', handleBeforeUnload)
  if (draftTimer) clearTimeout(draftTimer)
  canvasResizeObserver?.disconnect()
  paperResizeObserver?.disconnect()
})
</script>

<style scoped>
.cs-shell { display: flex; flex-direction: column; height: 100%; overflow: hidden; background: #e2e8f0; }
.cs-topbar { display: flex; justify-content: space-between; align-items: center; padding: 6px 12px; min-height: 46px; background: #fff; border-bottom: 1px solid #cbd5e1; gap: 8px; flex-wrap: nowrap; flex-shrink: 0; overflow-x: auto; }
.cs-topbar-left, .cs-topbar-right { display: flex; align-items: center; gap: 5px; flex-wrap: nowrap; flex-shrink: 0; }
.cs-undo-btn:disabled { opacity: 0.45 !important; color: #64748b !important; }
.cs-body { flex: 1; min-height: 0; display: grid; grid-template-columns: 228px minmax(0, 1fr) 280px; overflow: hidden; }
.cs-shell.is-immersive .cs-body { grid-template-columns: 1fr; }
.cs-palette, .cs-inspector { background: #fff; padding: 8px 10px; overflow-y: auto; overflow-x: hidden; min-width: 0; box-sizing: border-box; }
.cs-seg-tabs { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 2px; background: #f1f5f9; border-radius: 6px; padding: 3px; margin-bottom: 4px; }
.cs-seg-tabs button { border: none; background: transparent; color: #475569; font-size: 12px; font-weight: 500; padding: 5px 2px; border-radius: 5px; cursor: pointer; white-space: nowrap; transition: all 0.15s; }
.cs-seg-tabs button.active { background: #ffffff; color: #0052d9; font-weight: 700; box-shadow: 0 1px 2px rgba(0, 0, 0, 0.08); }
.cs-palette { border-right: 1px solid #cbd5e1; }
.cs-inspector { border-left: 1px solid #cbd5e1; }
.cs-left-body, .cs-inspector-body { padding-top: 10px; }
.cs-group-label { font-size: 11.5px; font-weight: 700; color: #334155; margin-bottom: 6px; }
.cs-tip-small { font-size: 11px; color: #64748b; margin-bottom: 8px; }
.cs-block-palette { display: flex; flex-direction: column; gap: 6px; }
.cs-palette-item { display: flex; align-items: center; gap: 8px; padding: 6px 8px; border: 1px solid #e2e8f0; border-radius: 7px; background: #f8fafc; cursor: grab; transition: all 0.15s; }
.cs-palette-item:hover { border-color: #0052d9; background: #eff6ff; }
.cs-palette-icon { width: 25px; height: 25px; border-radius: 6px; background: #f1f5f9; color: #000000; display: flex; align-items: center; justify-content: center; font-size: 12px; font-weight: 700; flex-shrink: 0; }
.cs-palette-icon.is-atomic { background: #f1f5f9; color: #000000; }
.cs-palette-icon.is-trade { background: #f1f5f9; color: #000000; }
.cs-palette-icon.is-custom { background: #f1f5f9; color: #000000; }
.cs-del-mini { border: none; background: transparent; color: #94a3b8; cursor: pointer; font-size: 14px; padding: 0 4px; }
.cs-del-mini:hover { color: #dc2626; }
.cb-trade-meta { display: flex; justify-content: space-between; gap: 16px; font-size: 13px; color: #000000; }
.cb-tm-right { min-width: 250px; display: flex; flex-direction: column; gap: 4px; }
.cb-trade-tbl th, .cb-trade-tbl td { border-color: #000000; text-align: center; color: #000000; }
.cb-underline-row { display: flex; align-items: baseline; gap: 8px; line-height: 1.9; color: #000000; }
.cb-ul-label { white-space: nowrap; color: #000000; }
.cb-ul-val { flex: 1; border-bottom: 1px solid #000000; padding: 0 6px; min-height: 22px; color: #000000; }
.cb-nested-title { font-weight: 600; margin-bottom: 4px; color: #000000; }
.cb-nested-item { padding-left: 1.4em; border-bottom: 1px solid #cbd5e1; padding-bottom: 3px; margin-bottom: 4px; color: #000000; }
.cb-trade-sig-tbl td { text-align: left; vertical-align: top; line-height: 1.95; padding: 8px 10px; border-color: #000000; color: #000000; }
.cb-valid-bar { display: flex; justify-content: flex-end; align-items: baseline; gap: 8px; margin-top: 8px; font-size: 13px; color: #000000; }
.cb-valid-line { display: inline-block; min-width: 130px; text-align: center; border-bottom: 1px solid #000000; color: #000000; }
.cs-compose-list { max-height: 280px; overflow-y: auto; display: flex; flex-direction: column; gap: 6px; border: 1px solid #e2e8f0; border-radius: 6px; padding: 8px; }
.cs-compose-item { display: flex; align-items: center; gap: 8px; font-size: 12.5px; cursor: pointer; }
.cs-keep-badge { font-size: 10px; background: #f1f5f9; color: #000000; padding: 1px 5px; border-radius: 4px; }
.cs-warn-badge { font-size: 10px; background: #fff7ed; color: #c2410c; border: 1px solid #fdba74; padding: 1px 6px; border-radius: 4px; font-weight: 600; }
.cs-block-wrap.is-straddling { border: 1.5px dashed #f97316 !important; background: rgba(255, 247, 237, 0.55) !important; }
.cs-block-wrap.is-page-break-before { border-top: 2.5px dashed #0052d9; }
.cb-row-container { display: grid; gap: 0; color: #000000; }
.cb-row-container.has-outer-border { border: 1px solid #000000; }
.cb-row-col { padding: 8px 10px; display: flex; flex-direction: column; gap: 4px; }
.cb-row-container.has-inner-divider .cb-row-col + .cb-row-col { border-left: 1px solid #000000; }
.cb-na-title { font-weight: 700; margin-bottom: 4px; font-size: 14px; color: #000000; }
.cb-na-kv { display: flex; align-items: baseline; gap: 4px; line-height: 1.85; font-size: 13px; color: #000000; }
.cb-na-k { white-space: nowrap; color: #000000; }
.cb-na-v.is-underline { flex: 1; border-bottom: 1px solid #000000; padding: 0 6px; min-height: 20px; color: #000000; }
.cb-na-line { border: none; border-top: 1px solid #cbd5e1; margin: 4px 0; }
.cb-rich-grid-tbl td { border-color: #000000; color: #000000; }
.cb-inline-flow { line-height: 2; font-size: 13.5px; color: #000000; }
.cb-inline-slot { display: inline-block; border-bottom: 1px solid #000000; text-align: center; padding: 0 6px; margin: 0 3px; color: #000000; }
.cs-sub-atom-edit { border: 1px dashed #cbd5e1; border-radius: 5px; padding: 6px; background: #fff; margin-top: 4px; }
.cs-sub-atom-ops { display: flex; justify-content: space-between; align-items: center; margin-top: 4px; }
.cs-studio-intro { font-size: 12.5px; color: #334155; background: #eff6ff; border: 1px solid #bfdbfe; border-radius: 8px; padding: 8px 12px; margin-bottom: 10px; line-height: 1.5; }
.cs-studio-bar, .cs-studio-atoms-bar { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-bottom: 10px; font-size: 12px; }
.cs-studio-preview { border: 1px solid #e2e8f0; border-radius: 8px; padding: 10px; max-height: 300px; overflow-y: auto; background: #f8fafc; }
.cs-studio-item { background: #fff; border: 1px solid #e2e8f0; border-radius: 6px; padding: 8px 10px; margin-bottom: 8px; }
.cs-studio-item-desc { font-size: 12px; color: #475569; margin-top: 4px; }
.cs-palette-info { display: flex; flex-direction: column; }
.cs-palette-info strong { font-size: 12px; color: #0f172a; }
.cs-palette-info span { font-size: 10.5px; color: #64748b; }
.cs-divider-title { font-size: 12px; font-weight: 600; color: #334155; margin: 12px 0 8px; padding-top: 10px; border-top: 1px dashed #e2e8f0; }
.cs-snippet-card { border: 1px solid #e2e8f0; border-radius: 8px; padding: 8px 10px; margin-bottom: 8px; background: #f8fafc; cursor: pointer; }
.cs-snippet-card:hover { border-color: #0052d9; background: #eff6ff; }
.cs-snippet-card strong { font-size: 12.5px; color: #0f172a; }
.cs-snippet-card p { margin: 4px 0 0; font-size: 11px; color: #64748b; }
.cs-outline-item { display: flex; align-items: center; gap: 6px; padding: 6px 8px; border-radius: 6px; cursor: pointer; font-size: 12px; margin-bottom: 4px; }
.cs-outline-item:hover { background: #f1f5f9; }
.cs-outline-item.active { background: #eff6ff; color: #0052d9; font-weight: 600; }
.cs-outline-num { width: 18px; height: 18px; border-radius: 50%; background: #e2e8f0; color: #475569; font-size: 11px; display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0; }
.cs-outline-text { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cs-outline-type { font-size: 10px; color: #94a3b8; }
.cs-canvas-area { display: block; overflow: auto; padding: 16px; min-width: 0; min-height: 0; }
.cs-paper-stage { margin: 0 auto; position: relative; }
.cs-paper { position: relative; width: 794px; min-width: 794px; min-height: 1120px; box-sizing: border-box; background: #ffffff; box-shadow: 0 10px 30px rgba(0, 0, 0, 0.14); color: #000000; overflow: hidden; -webkit-font-smoothing: grayscale; text-rendering: optimizeLegibility; }
.cs-paper h1, .cs-paper h2, .cs-paper h3, .cs-paper h4, .cs-paper p, .cs-paper td, .cs-paper th, .cs-paper strong { color: #000000 !important; }
.cs-paper.is-landscape { width: 1080px; min-width: 1080px; min-height: 760px; }
.cs-page-guide { position: absolute; left: 0; right: 0; border-top: 1.5px dashed #cbd5e1; text-align: center; pointer-events: none; z-index: 2; }
.cs-page-guide span { background: #fff; padding: 0 8px; font-size: 10px; color: #94a3b8; position: relative; top: -8px; font-family: system-ui, sans-serif; }
.cs-page-header { font-size: 11px; color: #64748b; border-bottom: 1px solid #e2e8f0; padding-bottom: 6px; margin-bottom: 16px; text-align: right; }
.cs-page-footer { font-size: 11px; color: #64748b; border-top: 1px solid #e2e8f0; padding-top: 6px; margin-top: 28px; text-align: center; }
.cs-watermark { position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; font-size: 46px; font-weight: 700; color: #0f172a; transform: rotate(-28deg); pointer-events: none; user-select: none; }
.cs-watermark-tiled { position: absolute; inset: 0; display: grid; grid-template-columns: repeat(3, 1fr); align-items: center; justify-items: center; pointer-events: none; user-select: none; color: #0f172a; font-size: 18px; font-weight: 700; }
.cs-watermark-tiled span { transform: rotate(-28deg); }
.cs-empty-paper { border: 2px dashed #cbd5e1; border-radius: 10px; padding: 80px 24px; text-align: center; color: #64748b; font-family: system-ui, sans-serif; }
.cs-block-wrap { position: relative; padding: 8px 10px; margin-bottom: 8px; border-radius: 6px; border: 1px solid transparent; transition: all 0.15s; }
.cs-block-wrap.is-design:hover { border-color: #93c5fd; background: rgba(239, 246, 255, 0.35); }
.cs-block-wrap.is-selected { border-color: #0052d9; background: rgba(239, 246, 255, 0.52); }
.cs-block-wrap.is-drag-over { border-top: 3px solid #0052d9 !important; }
.cs-block-wrap.is-locked { border-left: 3px solid #f59e0b; }
.cs-block-wrap.border-solid { border: 1px solid #94a3b8; }
.cs-block-wrap.border-dashed { border: 1px dashed #94a3b8; }
.cs-block-wrap.border-left { border-left: 4px solid #0052d9; background: #f8fafc; }
.cs-block-wrap.is-cond-hidden { opacity: 0.45; }
.cs-block-toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 5px; font-family: system-ui, sans-serif; }
.cs-block-tags { display: flex; gap: 6px; align-items: center; }
.cs-block-tag { font-size: 11px; background: #eff6ff; color: #1d4ed8; padding: 1px 6px; border-radius: 4px; }
.cs-cond-badge { font-size: 10.5px; background: #fef3c7; color: #b45309; padding: 1px 6px; border-radius: 4px; }
.cs-block-btns { display: flex; gap: 4px; }
.cs-block-btns button { border: 1px solid #cbd5e1; background: #fff; color: #475569; font-size: 11px; padding: 1px 6px; border-radius: 4px; cursor: pointer; }
.cs-block-btns button.danger { color: #dc2626; }
.cb-toc { border: 1px solid #cbd5e1; border-radius: 6px; padding: 10px 14px; background: #f8fafc; }
.cb-toc h4 { margin: 0 0 8px; font-size: 14px; }
.cb-toc-row { display: flex; align-items: center; gap: 8px; font-size: 12.5px; padding: 2px 0; }
.cb-toc-dots { flex: 1; border-bottom: 1px dotted #94a3b8; }
.cb-multicol { display: grid; gap: 12px; }
.cb-multicol-box { border: 1px solid #cbd5e1; border-radius: 4px; padding: 10px; font-size: 13px; }
.cb-multicol-box p { margin: 4px 0 0; white-space: pre-wrap; }
.cb-qr-card { display: flex; align-items: center; gap: 12px; border: 1px dashed #94a3b8; border-radius: 6px; padding: 10px; font-family: system-ui, sans-serif; font-size: 12px; }
.cb-qr-svg { width: 58px; height: 58px; flex-shrink: 0; }
.cb-qr-tip { color: #64748b; font-size: 11px; margin-top: 2px; }
.cb-atomic-heading { color: #000000; }
.cb-atomic-heading.lvl-h1 { font-size: 22px; font-weight: 700; }
.cb-atomic-heading.lvl-h2 { font-size: 17px; font-weight: 700; }
.cb-atomic-heading.lvl-h3 { font-size: 15px; font-weight: 600; }
.cb-atomic-para { white-space: pre-wrap; }
.cb-atomic-para.is-indent { text-indent: 2em; }
.cb-atomic-para.is-bold { font-weight: 700; }
.cb-atomic-para.is-italic { font-style: italic; }
.cb-kv-grid { display: grid; gap: 8px; }
.cb-kv-cell { border: 1px solid #cbd5e1; padding: 7px 10px; border-radius: 4px; display: flex; gap: 6px; font-size: 13px; }
.cb-kv-label { font-weight: 600; color: #475569; }
.cb-kv-label::after { content: '：'; }
.cb-checkbox-group { font-size: 13.5px; }
.cb-checks-row { display: flex; flex-wrap: wrap; gap: 14px; margin-top: 6px; }
.cb-check-item { cursor: pointer; display: inline-flex; align-items: center; gap: 4px; }
.cb-check-box { font-size: 15px; color: #0052d9; }
.cb-handsign-label { font-weight: 600; margin-bottom: 6px; }
.cb-handsign-img { max-height: 110px; border: 1px dashed #cbd5e1; border-radius: 4px; padding: 4px; background: #fff; }
.cb-handsign-empty { border: 1px dashed #cbd5e1; padding: 16px; text-align: center; font-size: 12px; color: #94a3b8; font-family: system-ui, sans-serif; }
.cb-spacer { display: flex; align-items: center; justify-content: center; font-size: 11px; color: #94a3b8; font-family: system-ui, sans-serif; border: 1px dashed transparent; }
.is-design .cb-spacer { border-color: #e2e8f0; }
.cb-page-break { border-top: 2px dashed #94a3b8; margin: 12px 0; text-align: center; font-size: 11px; color: #64748b; font-family: system-ui, sans-serif; }
.cb-header h1 { margin: 0 0 6px; font-size: 24px; letter-spacing: 2px; }
.cb-header p { margin: 0; font-size: 13px; color: #475569; }
.cb-parties { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; }
.cb-party-box { border: 1px solid #cbd5e1; padding: 11px; border-radius: 4px; }
.cb-party-label { font-size: 12px; color: #64748b; font-weight: 600; }
.cb-party-name { margin-top: 4px; font-size: 15px; font-weight: 700; }
.cb-party-sub { margin-top: 4px; font-size: 12px; color: #475569; }
.cb-clause h3, .cb-table-block h3 { margin: 0 0 6px; font-size: 15px; }
.cb-clause p { margin: 0; text-indent: 2em; white-space: pre-wrap; }
.cb-total-line { margin-bottom: 8px; font-size: 13px; }
.cb-rmb-upper { color: #000000; font-weight: 600; margin-left: 6px; }
.cb-sum-check { color: #000000; font-size: 12px; margin-left: 8px; }
.cb-table { width: 100%; border-collapse: collapse; font-size: 13px; color: #000000; }
.cb-table th, .cb-table td { border: 1px solid #000000; padding: 6px 8px; text-align: left; color: #000000; }
.cb-table th { background: #ffffff; font-weight: 700; }
.cb-trade-tbl th, .cb-trade-tbl td { border: 1px solid #000000; text-align: center; color: #000000; }
.cb-callout { border-left: 4px solid #d97706; background: #fffbeb; padding: 10px 14px; border-radius: 4px; font-family: system-ui, sans-serif; font-size: 13px; }
.cb-callout p { margin: 4px 0 0; color: #78350f; }
.cb-divider { border: none; border-top: 1px solid #cbd5e1; margin: 12px 0; }
.cb-signature { display: grid; grid-template-columns: 1fr 1fr; gap: 28px; margin-top: 16px; }
.cb-sig-col { position: relative; }
.cb-sig-title { font-weight: 700; margin-bottom: 24px; }
.cb-sig-line { margin-top: 10px; font-size: 13px; }
.cb-seal-svg { position: absolute; right: 8px; top: -12px; width: 106px; height: 106px; pointer-events: none; transform: rotate(-12deg); }
:deep(.var-pill) { display: inline-block; padding: 0 5px; border-radius: 4px; background: #eff6ff; color: #000000; font-family: monospace; font-size: 12px; }
:deep(.var-pill.is-sql) { background: #f1f5f9; color: #000000; }
:deep(.var-pill.is-api) { background: #f1f5f9; color: #000000; }
:deep(.var-pill.is-formula) { background: #f1f5f9; color: #000000; }
:deep(.var-pill.is-fixed) { background: #f1f5f9; color: #000000; }
.cs-formula-preview { font-size: 11.5px; color: #000000; background: #f8fafc; border: 1px solid #cbd5e1; border-radius: 4px; padding: 4px 8px; }
.cs-ai-polish-box, .cs-var-chips-box, .cs-sql-box { background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 8px; padding: 9px; margin-bottom: 10px; }
.cs-mini-label { font-size: 12px; font-weight: 600; color: #1e293b; margin-bottom: 6px; }
.cs-polish-btns, .cs-var-chips { display: flex; flex-wrap: wrap; gap: 6px; }
.cs-var-chip { border: 1px solid #bfdbfe; background: #eff6ff; color: #1d4ed8; border-radius: 999px; padding: 2px 8px; font-size: 11px; cursor: pointer; }
.cs-rows-head { display: flex; justify-content: space-between; align-items: center; font-size: 12px; font-weight: 600; margin-bottom: 6px; }
.cs-col-chips { display: flex; flex-direction: column; gap: 4px; }
.cs-col-edit { display: flex; gap: 4px; align-items: center; }
.cs-row-card, .cs-var-card { border: 1px solid #e2e8f0; border-radius: 6px; padding: 8px; display: flex; flex-direction: column; gap: 6px; margin-bottom: 8px; background: #f8fafc; }
.cs-var-card.is-missing { border-color: #f59e0b; background: #fffbeb; }
.cs-var-card-head { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
.cs-var-ref { font-size: 11px; color: #64748b; }
.cs-row-2 { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 6px; }
.cs-row-2 > * { min-width: 0; box-sizing: border-box; }
.cs-row-3 { display: flex; gap: 10px; margin-bottom: 8px; flex-wrap: wrap; }
.cs-color-picker { width: 100%; height: 28px; border: 1px solid #cbd5e1; border-radius: 4px; cursor: pointer; padding: 2px; background: #fff; }
.cs-vars-tip { font-size: 12px; color: #475569; margin-bottom: 10px; line-height: 1.5; }
.cs-sql-msg { margin-top: 6px; font-size: 11.5px; color: #000000; background: #f1f5f9; padding: 6px 8px; border-radius: 6px; }
.cs-ds-card { border: 1px solid #cbd5e1; border-radius: 6px; padding: 6px 8px; background: #ffffff; margin-top: 6px; }
.cs-empty-tip { text-align: center; color: #94a3b8; font-size: 12px; padding: 36px 8px; }
.cs-statusbar { display: flex; align-items: center; gap: 14px; padding: 5px 14px; background: #0f172a; color: #cbd5e1; font-size: 11.5px; flex-shrink: 0; white-space: nowrap; overflow: hidden; }
.cs-dirty-dot { color: #fbbf24; margin-left: auto; }
.cs-saved-dot { color: #4ade80; margin-left: auto; }
.cs-lib-bar { display: flex; gap: 10px; align-items: center; margin-bottom: 14px; }
.cs-lib-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; max-height: 62vh; overflow-y: auto; }
.cs-lib-card { border: 1px solid #e2e8f0; border-radius: 10px; padding: 14px; background: #f8fafc; display: flex; flex-direction: column; gap: 8px; }
.cs-lib-card.active { border-color: #0052d9; background: #eff6ff; }
.cs-lib-card-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.cs-lib-desc { margin: 0; font-size: 12px; color: #475569; min-height: 32px; }
.cs-lib-meta { display: flex; gap: 12px; font-size: 11.5px; color: #64748b; }
.cs-lib-actions { display: flex; gap: 8px; margin-top: 4px; }
.cs-json-pre { background: #0f172a; color: #e2e8f0; padding: 12px; border-radius: 8px; max-height: 55vh; overflow: auto; font-size: 12px; }
.cs-review-wrap { display: flex; flex-direction: column; gap: 14px; }
.cs-review-score-row { display: flex; align-items: center; gap: 16px; }
.cs-score-circle { width: 74px; height: 74px; border-radius: 50%; display: flex; flex-direction: column; align-items: center; justify-content: center; border: 3px solid #16a34a; color: #15803d; flex-shrink: 0; }
.cs-score-circle.MEDIUM { border-color: #d97706; color: #b45309; }
.cs-score-circle.HIGH { border-color: #dc2626; color: #b91c1c; }
.cs-score-circle strong { font-size: 24px; line-height: 1; }
.cs-score-circle span { font-size: 11px; }
.cs-review-sum p { margin: 6px 0 0; font-size: 13px; color: #334155; }
.cs-findings-list { display: flex; flex-direction: column; gap: 8px; }
.cs-finding-item { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding: 10px; border: 1px solid #fed7aa; background: #fff7ed; border-radius: 8px; }
.cs-finding-item strong { font-size: 13px; color: #9a3412; }
.cs-finding-item p { margin: 4px 0 0; font-size: 12px; color: #7c2d12; }
.cs-policy-box { background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 8px; padding: 10px; }
.cs-policy-row { font-size: 12px; color: #475569; margin-top: 6px; }
.cs-signpad-wrap { display: flex; flex-direction: column; gap: 8px; }
.cs-sign-canvas { border: 1.5px dashed #94a3b8; border-radius: 8px; cursor: crosshair; background: #fff; }
.cs-signpad-bar { display: flex; justify-content: space-between; align-items: center; font-size: 12px; color: #64748b; }
.cs-ai-dropzone { border: 2px dashed #94a3b8; border-radius: 10px; padding: 28px 16px; text-align: center; background: #f8fafc; cursor: pointer; transition: all 0.15s; }
.cs-ai-dropzone:hover { border-color: #0052d9; background: #eff6ff; }
.cs-ai-drop-empty, .cs-ai-drop-picked { display: flex; flex-direction: column; gap: 6px; color: #000000; font-size: 13px; }
.cs-ai-drop-empty span, .cs-ai-drop-picked span { font-size: 12px; color: #475569; }
.cs-ai-result-box { border: 1px solid #cbd5e1; border-radius: 8px; padding: 12px; background: #f8fafc; color: #000000; }
.cs-ai-blk-chips { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; max-height: 150px; overflow-y: auto; }
.cs-ai-blk-chip { font-size: 11.5px; background: #fff; border: 1px solid #cbd5e1; border-radius: 5px; padding: 2px 7px; color: #000000; }
.cs-ai-vars-preview { margin-top: 10px; padding-top: 8px; border-top: 1px dashed #cbd5e1; }
.cs-ai-var-pill { font-size: 11.5px; background: #eff6ff; border-radius: 4px; padding: 2px 7px; color: #000000; }
</style>
