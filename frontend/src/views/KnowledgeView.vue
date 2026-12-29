<template>
  <div class="kb-layout">
    <aside class="ys-surface kb-sidebar">
      <div class="kb-side-head">
        <span class="kb-side-title">知识分类</span>
        <t-button
          v-if="authStore.isAdmin"
          size="small"
          variant="text"
          theme="primary"
          @click="showCategoryForm = !showCategoryForm"
        >
          <template #icon><AddIcon /></template>
          新建
        </t-button>
      </div>

      <div v-if="showCategoryForm && authStore.isAdmin" class="cat-inline-form">
        <t-input v-model="catForm.name" size="small" placeholder="分类名称，如 信息安全" />
        <t-input v-model="catForm.code" size="small" placeholder="编码，如 SEC_POLICY" />
        <t-input v-model="catForm.description" size="small" placeholder="简要说明（可选）" />
        <div class="cat-form-actions">
          <t-button size="small" variant="outline" @click="showCategoryForm = false">取消</t-button>
          <t-button size="small" theme="primary" :loading="savingCat" @click="createCategory">创建</t-button>
        </div>
      </div>

      <div class="cat-list">
        <button
          type="button"
          class="cat-item"
          :class="{ active: activeCategoryId === null }"
          @click="selectCategory(null)"
        >
          <span class="cat-item-main">
            <FolderIcon size="15px" />
            <span>全部制度文档</span>
          </span>
          <span class="cat-count tabular-nums">{{ totalDocs }}</span>
        </button>

        <div
          v-for="cat in categories"
          :key="cat.id"
          class="cat-item"
          :class="{ active: activeCategoryId === cat.id }"
          tabindex="0"
          @click="selectCategory(cat.id)"
          @keydown.enter="selectCategory(cat.id)"
        >
          <span class="cat-item-main">
            <BookOpenIcon size="15px" />
            <span class="cat-name">{{ cat.name }}</span>
          </span>
          <t-popconfirm
            v-if="authStore.isAdmin"
            content="删除分类后需确保其下无文档，确认删除？"
            @confirm="deleteCategory(cat.id)"
          >
            <t-button
              size="small"
              variant="text"
              theme="danger"
              shape="square"
              class="cat-del-btn"
              @click.stop
            >
              <template #icon><DeleteIcon size="14px" /></template>
            </t-button>
          </t-popconfirm>
        </div>
      </div>
    </aside>

    <section class="ys-surface-pad kb-main">
      <div class="ys-toolbar kb-toolbar">
        <div class="ys-toolbar-group">
          <t-input
            v-model="filters.keyword"
            placeholder="搜索文档标题、文件名或摘要..."
            clearable
            style="width: 240px"
            @enter="loadDocs"
            @clear="loadDocs"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>

          <t-select
            v-model="filters.visibility"
            placeholder="可见范围"
            clearable
            style="width: 124px"
            @change="loadDocs"
          >
            <t-option value="PUBLIC" label="全员可见" />
            <t-option value="DEPT" label="仅本部门" />
            <t-option value="ADMIN_ONLY" label="仅管理员" />
          </t-select>

          <t-select
            v-model="filters.effectiveStatus"
            placeholder="全部状态"
            clearable
            style="width: 116px"
            @change="loadDocs"
          >
            <t-option value="ACTIVE" label="生效中" />
            <t-option value="DEPRECATED" label="已废止" />
          </t-select>

          <t-button variant="outline" @click="loadDocs">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>

          <t-popconfirm
            v-if="selectedDocIds.length > 0"
            :content="`确认批量删除选中的 ${selectedDocIds.length} 份文档及其全部切片？`"
            @confirm="batchDeleteSelected"
          >
            <t-button theme="danger" variant="outline" :loading="batchDeleting">
              <template #icon><DeleteIcon /></template>
              批量删除 ({{ selectedDocIds.length }})
            </t-button>
          </t-popconfirm>
        </div>

        <div class="ys-toolbar-group">
          <t-button variant="outline" @click="openHealthDrawer">
            <template #icon><SecuredIcon /></template>
            健康度巡检
          </t-button>
          <t-button variant="outline" @click="openDebugDrawer">
            <template #icon><ControlPlatformIcon /></template>
            检索与 ACL 调试实验室
          </t-button>
          <t-button variant="outline" @click="openCreateTextDrawer">
            <template #icon><FileAddIcon /></template>
            在线新建文档
          </t-button>
          <t-button theme="primary" @click="openUploadDrawer">
            <template #icon><UploadIcon /></template>
            上传制度文档
          </t-button>
        </div>
      </div>

      <t-skeleton v-if="loading && !docs.length" animation="flashed" :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }, { height: '42px' }]" />

      <div v-else-if="filteredDocs.length > 0" class="ys-table-wrap">
        <t-table
          row-key="id"
          :data="filteredDocs"
          :columns="columns"
          :loading="loading"
          :selected-row-keys="selectedDocIds"
          hover
          size="medium"
          @select-change="onSelectChange"
        >
          <template #title="{ row }">
            <div class="doc-title-cell">
              <FileIcon size="16px" class="doc-icon" />
              <div class="doc-title-text">
                <span class="doc-name" :title="row.title">{{ row.title }}</span>
                <span class="doc-meta">{{ row.fileName }} · {{ formatFileSize(row.fileSize) }}</span>
              </div>
            </div>
          </template>

          <template #categoryId="{ row }">
            <span>{{ categoryName(row.categoryId) }}</span>
          </template>

          <template #visibility="{ row }">
            <t-tag
              size="small"
              variant="light"
              :theme="row.visibility === 'PUBLIC' ? 'success' : row.visibility === 'DEPT' ? 'warning' : 'danger'"
            >
              {{ visibilityLabel(row.visibility) }}
            </t-tag>
          </template>

          <template #securityLvl="{ row }">
            <t-tag size="small" variant="outline" :theme="row.securityLvl === 'CONFIDENTIAL' ? 'danger' : 'default'">
              {{ securityLabel(row.securityLvl) }}
            </t-tag>
          </template>

          <template #chunkCount="{ row }">
            <span class="tabular-nums">{{ row.chunkCount ?? 0 }}</span>
          </template>

          <template #lifecycle="{ row }">
            <div class="lifecycle-cell">
              <t-tag size="small" variant="outline" class="mono">{{ row.version || 'v1.0' }}</t-tag>
              <t-tag
                size="small"
                variant="light"
                :theme="row.effectiveStatus === 'DEPRECATED' ? 'default' : 'success'"
              >
                {{ row.effectiveStatus === 'DEPRECATED' ? '已废止' : '生效中' }}
              </t-tag>
            </div>
          </template>

          <template #status="{ row }">
            <t-tag size="small" variant="light" :theme="row.status === 'READY' ? 'success' : 'warning'">
              {{ row.status === 'READY' ? '已索引' : row.status }}
            </t-tag>
          </template>

          <template #updatedAt="{ row }">
            <span class="mono time-cell">{{ formatDateTime(row.updatedAt || row.createdAt) }}</span>
          </template>

          <template #op="{ row }">
            <div class="op-actions">
              <t-link theme="primary" hover="color" @click="openChunkDrawer(row)">切片检视</t-link>
              <t-link theme="default" hover="color" @click="openEditDrawer(row)">编辑</t-link>
              <t-popconfirm
                :content="row.effectiveStatus === 'DEPRECATED' ? '确认将该文档恢复为生效中状态？' : '确认将该文档标记为已废止？'"
                @confirm="toggleDocStatus(row)"
              >
                <t-link :theme="row.effectiveStatus === 'DEPRECATED' ? 'success' : 'warning'" hover="color">
                  {{ row.effectiveStatus === 'DEPRECATED' ? '恢复' : '废止' }}
                </t-link>
              </t-popconfirm>
              <t-popconfirm content="删除文档将同步清除其所有向量切片，确认删除？" @confirm="deleteDoc(row.id)">
                <t-link theme="danger" hover="color">删除</t-link>
              </t-popconfirm>
            </div>
          </template>
        </t-table>
      </div>

      <div v-else class="ys-empty">
        <div class="ys-empty-icon"><BookOpenIcon size="20px" /></div>
        <p class="ys-empty-title">当前筛选条件下暂无知识文档</p>
        <p class="ys-empty-desc">支持上传 PDF、Word、Markdown 或 TXT 格式的企业规章制度，或直接在线编写 Markdown 制度入库。</p>
        <div class="ys-toolbar-group">
          <t-button variant="outline" size="small" @click="openCreateTextDrawer">在线新建文档</t-button>
          <t-button theme="primary" size="small" @click="openUploadDrawer">上传第一份制度文档</t-button>
        </div>
      </div>
    </section>

    <t-dialog v-model:visible="uploadVisible" header="上传制度文档并索引" width="560px" placement="center" :close-btn="true">
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="选择文档文件（PDF / 扫描件 PDF / 图片 / DOCX / MD / TXT）">
          <div
            class="dropzone"
            :class="{ dragging: isDragging }"
            @dragover.prevent="isDragging = true"
            @dragleave.prevent="isDragging = false"
            @drop.prevent="onDropFile"
            @click="fileInputRef?.click()"
          >
            <input
              ref="fileInputRef"
              type="file"
              accept=".pdf,.doc,.docx,.md,.txt,.png,.jpg,.jpeg,.webp,.bmp"
              class="hidden-file"
              @change="onFileSelected"
            />
            <UploadIcon size="22px" class="drop-icon" />
            <div v-if="uploadForm.file" class="drop-selected">
              <strong>{{ uploadForm.file.name }}</strong>
              <span>{{ formatFileSize(uploadForm.file.size) }} · 点击可重新选择</span>
            </div>
            <div v-else class="drop-hint">
              <strong>点击或拖拽文件到此处</strong>
              <span>自动提取文字；扫描件 PDF 与图片自动触发本地中文 OCR + DeepSeek 校对排版</span>
            </div>
          </div>
        </t-form-item>

        <t-form-item label="文档标题">
          <t-input v-model="uploadForm.title" placeholder="留空则默认使用文件名" />
        </t-form-item>

        <t-form-item label="归属分类">
          <t-select v-model="uploadForm.categoryId" placeholder="请选择知识分类">
            <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </t-select>
        </t-form-item>

        <div class="form-row-2">
          <t-form-item label="ACL 可见范围">
            <t-select v-model="uploadForm.visibility">
              <t-option value="PUBLIC" label="全员可见 (PUBLIC)" />
              <t-option value="DEPT" label="仅本部门 (DEPT)" />
              <t-option value="ADMIN_ONLY" label="仅管理员 (ADMIN_ONLY)" />
            </t-select>
          </t-form-item>
          <t-form-item label="文档密级">
            <t-select v-model="uploadForm.securityLvl">
              <t-option value="PUBLIC" label="公开" />
              <t-option value="INTERNAL" label="内部" />
              <t-option value="CONFIDENTIAL" label="机密" />
            </t-select>
          </t-form-item>
        </div>

        <div class="form-row-2">
          <t-form-item label="切片大小 (字符)">
            <t-input-number v-model="uploadForm.chunkSize" theme="normal" :min="100" :max="2000" :step="50" style="width: 100%" />
          </t-form-item>
          <t-form-item label="重叠长度 (字符)">
            <t-input-number v-model="uploadForm.chunkOverlap" theme="normal" :min="0" :max="500" :step="20" style="width: 100%" />
          </t-form-item>
        </div>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="uploadVisible = false">取消</t-button>
          <t-button theme="primary" :loading="uploading" @click="submitUpload">开始解析与入库</t-button>
        </div>
      </template>
    </t-dialog>

    <t-dialog v-model:visible="createTextVisible" header="在线新建 Markdown 制度文档" width="660px" placement="center" :close-btn="true">
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="文档标题">
          <t-input v-model="textForm.title" placeholder="例如：2026 年研发部服务器采购与安全规范" />
        </t-form-item>

        <t-form-item label="归属分类">
          <t-select v-model="textForm.categoryId" placeholder="请选择知识分类">
            <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </t-select>
        </t-form-item>

        <div class="form-row-2">
          <t-form-item label="ACL 可见范围">
            <t-select v-model="textForm.visibility">
              <t-option value="PUBLIC" label="全员可见 (PUBLIC)" />
              <t-option value="DEPT" label="仅本部门 (DEPT)" />
              <t-option value="ADMIN_ONLY" label="仅管理员 (ADMIN_ONLY)" />
            </t-select>
          </t-form-item>
          <t-form-item label="文档密级">
            <t-select v-model="textForm.securityLvl">
              <t-option value="PUBLIC" label="公开" />
              <t-option value="INTERNAL" label="内部" />
              <t-option value="CONFIDENTIAL" label="机密" />
            </t-select>
          </t-form-item>
        </div>

        <div class="form-row-2">
          <t-form-item label="切片大小 (字符)">
            <t-input-number v-model="textForm.chunkSize" theme="normal" :min="100" :max="2000" :step="50" style="width: 100%" />
          </t-form-item>
          <t-form-item label="重叠长度 (字符)">
            <t-input-number v-model="textForm.chunkOverlap" theme="normal" :min="0" :max="500" :step="20" style="width: 100%" />
          </t-form-item>
        </div>

        <t-form-item label="Markdown 正文内容">
          <t-textarea
            v-model="textForm.content"
            :autosize="{ minRows: 8, maxRows: 16 }"
            placeholder="# 制度标题&#10;&#10;可直接编写或粘贴 Markdown 规章条款，提交后将自动完成切分并进入混合检索引擎..."
          />
        </t-form-item>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="createTextVisible = false">取消</t-button>
          <t-button theme="primary" :loading="creatingText" @click="submitCreateText">立即入库并索引</t-button>
        </div>
      </template>
    </t-dialog>

    <t-dialog v-model:visible="debugVisible" header="RAG 检索与 ACL 权限调试实验室" width="720px" placement="center" :close-btn="true" :footer="false">
      <div class="ys-dialog-scroll debug-wrap">
        <t-form label-align="top" class="drawer-form">
          <t-form-item label="测试检索问句 / 关键词">
            <t-input
              v-model="debugForm.query"
              placeholder="输入测试问题，如：北京出差住宿上限是多少？"
              @enter="runDebugSearch"
            />
          </t-form-item>

          <div class="form-row-2">
            <t-form-item label="模拟身份角色（管理员可跨角色模拟）">
              <t-select v-model="debugForm.simulateRole" :disabled="!authStore.isAdmin">
                <t-option value="EMPLOYEE" label="普通员工 (EMPLOYEE)" />
                <t-option value="MANAGER" label="部门经理 (MANAGER)" />
                <t-option value="FINANCE" label="财务复核 (FINANCE)" />
                <t-option value="ADMIN" label="系统管理员 (ADMIN)" />
              </t-select>
            </t-form-item>
            <t-form-item label="模拟所属部门">
              <t-select v-model="debugForm.simulateDeptId" :disabled="!authStore.isAdmin" clearable placeholder="当前用户部门">
                <t-option v-for="d in depts" :key="d.id" :value="d.id" :label="d.deptName" />
              </t-select>
            </t-form-item>
          </div>

          <div class="form-row-2">
            <t-form-item label="限定知识分类">
              <t-select v-model="debugForm.categoryId" clearable placeholder="全部授权分类">
                <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
              </t-select>
            </t-form-item>
            <t-form-item label="返回 TopK">
              <t-input-number v-model="debugForm.topK" theme="normal" :min="1" :max="20" style="width: 100%" />
            </t-form-item>
          </div>

          <t-button theme="primary" :loading="debugging" block @click="runDebugSearch">
            <template #icon><SearchIcon /></template>
            执行 ACL 检索模拟
          </t-button>
        </t-form>

        <template v-if="debugResult">
          <div class="debug-metrics">
            <div class="debug-metric">
              <span class="dm-label">检索耗时</span>
              <span class="dm-val tabular-nums">{{ debugResult.latencyMs }} ms</span>
            </div>
            <div class="debug-metric">
              <span class="dm-label">扫描切片总数</span>
              <span class="dm-val tabular-nums">{{ debugResult.totalChunksScanned }}</span>
            </div>
            <div class="debug-metric">
              <span class="dm-label">ACL 放行切片</span>
              <span class="dm-val tabular-nums ok">{{ debugResult.allowedChunks }}</span>
            </div>
            <div class="debug-metric">
              <span class="dm-label">ACL 拦截过滤</span>
              <span class="dm-val tabular-nums blocked">{{ debugResult.filteredOutCount }}</span>
            </div>
          </div>

          <div v-if="debugResult.results.length > 0" class="debug-hits">
            <div v-for="(hit, idx) in debugResult.results" :key="`${hit.chunkId}-${idx}`" class="debug-hit">
              <div class="debug-hit-head">
                <div class="debug-hit-title">
                  <t-tag size="small" variant="light" theme="primary" class="tabular-nums">#{{ idx + 1 }}</t-tag>
                  <strong>{{ hit.title }}</strong>
                  <t-tag size="small" variant="light" :theme="hit.visibility === 'PUBLIC' ? 'success' : hit.visibility === 'DEPT' ? 'warning' : 'danger'">
                    {{ visibilityLabel(hit.visibility) }}
                  </t-tag>
                </div>
                <span class="mono hit-score">Score {{ (hit.score ?? 0).toFixed(3) }}</span>
              </div>
              <div v-if="hit.matchedTerms && hit.matchedTerms.length > 0" class="hit-terms">
                <span class="hit-terms-label">命中词：</span>
                <t-tag v-for="t in hit.matchedTerms" :key="t" size="small" variant="outline">{{ t }}</t-tag>
              </div>
              <p class="hit-snippet">{{ hit.snippet }}</p>
            </div>
          </div>

          <div v-else class="ys-empty">
            <p class="ys-empty-title">当前模拟身份下未命中任何切片</p>
            <p class="ys-empty-desc">可尝试更换关键词，或切换为管理员角色对比 ACL 拦截差异。</p>
          </div>
        </template>
      </div>
    </t-dialog>

    <t-dialog v-model:visible="editVisible" header="编辑文档元数据" width="540px" placement="center" :close-btn="true">
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="文档标题">
          <t-input v-model="editForm.title" placeholder="请输入文档标题" />
        </t-form-item>
        <div class="form-row-2">
          <t-form-item label="归属分类">
            <t-select v-model="editForm.categoryId">
              <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
            </t-select>
          </t-form-item>
          <t-form-item label="文档版本">
            <t-input v-model="editForm.version" placeholder="如 v1.0 / v2.1" />
          </t-form-item>
        </div>
        <div class="form-row-2">
          <t-form-item label="ACL 可见范围">
            <t-select v-model="editForm.visibility">
              <t-option value="PUBLIC" label="全员可见 (PUBLIC)" />
              <t-option value="DEPT" label="仅本部门 (DEPT)" />
              <t-option value="ADMIN_ONLY" label="仅管理员 (ADMIN_ONLY)" />
            </t-select>
          </t-form-item>
          <t-form-item label="文档密级">
            <t-select v-model="editForm.securityLvl">
              <t-option value="PUBLIC" label="公开" />
              <t-option value="INTERNAL" label="内部" />
              <t-option value="CONFIDENTIAL" label="机密" />
            </t-select>
          </t-form-item>
        </div>
        <div class="form-row-2">
          <t-form-item label="生效日期">
            <t-date-picker v-model="editForm.effectiveDate" clearable value-type="YYYY-MM-DD" style="width: 100%" />
          </t-form-item>
          <t-form-item label="到期日期">
            <t-date-picker v-model="editForm.expiryDate" clearable value-type="YYYY-MM-DD" style="width: 100%" />
          </t-form-item>
        </div>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="editVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingEdit" @click="submitEdit">保存变更</t-button>
        </div>
      </template>
    </t-dialog>

    <t-drawer v-model:visible="healthVisible" header="知识库健康度巡检" size="560px" :close-btn="true" :footer="false">
      <div class="health-wrap">
        <div class="health-head">
          <span class="health-sub">实时巡检文档生命周期状态、即将到期预警、零切片异常及近期低质量问答</span>
          <t-button size="small" variant="outline" :loading="loadingHealth" @click="loadHealth">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-skeleton v-if="loadingHealth && !healthData" animation="flashed" :row-col="[{ height: '72px' }, { height: '160px' }]" />

        <template v-else-if="healthData">
          <div class="health-kpis">
            <div class="health-kpi">
              <span class="hk-label">总文档</span>
              <span class="hk-val tabular-nums">{{ healthData.totalDocs }}</span>
            </div>
            <div class="health-kpi">
              <span class="hk-label">生效中</span>
              <span class="hk-val tabular-nums ok">{{ healthData.activeDocs }}</span>
            </div>
            <div class="health-kpi">
              <span class="hk-label">已废止</span>
              <span class="hk-val tabular-nums muted">{{ healthData.deprecatedDocs }}</span>
            </div>
            <div class="health-kpi">
              <span class="hk-label">即将到期</span>
              <span class="hk-val tabular-nums" :class="{ warn: healthData.expiringSoonDocs > 0 }">{{ healthData.expiringSoonDocs }}</span>
            </div>
            <div class="health-kpi">
              <span class="hk-label">零切片</span>
              <span class="hk-val tabular-nums" :class="{ danger: healthData.zeroChunkDocs > 0 }">{{ healthData.zeroChunkDocs }}</span>
            </div>
          </div>

          <div class="health-section">
            <div class="health-section-title">最近点踩问答清单 ({{ healthData.recentDownvotedQueries?.length || 0 }})</div>
            <div v-if="healthData.recentDownvotedQueries?.length" class="ys-table-wrap">
              <t-table
                row-key="id"
                :data="healthData.recentDownvotedQueries"
                :columns="downvotedColumns"
                size="small"
                hover
              >
                <template #createdAt="{ row }">
                  <span class="mono time-cell">{{ formatDateTime(row.createdAt) }}</span>
                </template>
              </t-table>
            </div>
            <div v-else class="ys-empty">
              <p class="ys-empty-title">暂无点踩问答记录</p>
              <p class="ys-empty-desc">知识库近期问答反馈良好，暂未发现待优化低分回复。</p>
            </div>
          </div>
        </template>
      </div>
    </t-drawer>

    <t-drawer
      v-model:visible="chunkVisible"
      :header="activeDoc ? `切片检视 · ${activeDoc.title}` : '切片检视'"
      size="660px"
      :close-btn="true"
      :footer="false"
    >
      <div class="chunk-studio">
        <div class="reindex-bar">
          <div class="reindex-inputs">
            <span class="reindex-label">切片大小</span>
            <t-input-number v-model="reindexForm.chunkSize" theme="normal" size="small" :min="100" :max="2000" :step="50" style="width: 96px" />
            <span class="reindex-label">重叠</span>
            <t-input-number v-model="reindexForm.chunkOverlap" theme="normal" size="small" :min="0" :max="500" :step="20" style="width: 86px" />
          </div>
          <t-button size="small" theme="primary" variant="outline" :loading="reindexing" @click="reindexDoc">
            <template #icon><RefreshIcon /></template>
            重新切片索引
          </t-button>
        </div>

        <t-skeleton v-if="loadingChunks" animation="flashed" :row-col="[{ height: '90px' }, { height: '90px' }]" />

        <div v-else-if="chunks.length > 0" class="chunk-list">
          <div v-for="chunk in chunks" :key="chunk.id" class="chunk-item">
            <div class="chunk-item-head">
              <div class="chunk-badges">
                <t-tag size="small" variant="light" theme="primary" class="tabular-nums">Chunk #{{ chunk.chunkIndex }}</t-tag>
                <span class="chunk-chars tabular-nums">{{ (chunkDrafts[chunk.id] ?? chunk.content).length }} 字符</span>
              </div>
              <t-button
                size="small"
                theme="primary"
                variant="text"
                :loading="savingChunkId === chunk.id"
                :disabled="chunkDrafts[chunk.id] === chunk.content"
                @click="saveChunk(chunk)"
              >
                保存修订
              </t-button>
            </div>
            <t-textarea
              v-model="chunkDrafts[chunk.id]"
              :autosize="{ minRows: 3, maxRows: 8 }"
              placeholder="编辑知识切片正文内容..."
            />
          </div>
        </div>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><LayersIcon size="20px" /></div>
          <p class="ys-empty-title">该文档暂无可用切片</p>
          <p class="ys-empty-desc">点击上方「重新切片索引」按指定窗口大小重新切分文档正文。</p>
        </div>
      </div>
    </t-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import {
  AddIcon,
  BookOpenIcon,
  ControlPlatformIcon,
  DeleteIcon,
  FileAddIcon,
  FileIcon,
  FolderIcon,
  LayersIcon,
  RefreshIcon,
  SearchIcon,
  SecuredIcon,
  UploadIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { KbCategory, KbChunk, KnowledgeDoc, RagDebugSearchVO, RagHealthDownvotedQuery, RagHealthVO, SysDept } from '@/types/api'
import { formatDateTime, formatFileSize, securityLabel, visibilityLabel } from '@/utils/format'

const route = useRoute()
const authStore = useAuthStore()

const categories = ref<KbCategory[]>([])
const depts = ref<SysDept[]>([])
const docs = ref<KnowledgeDoc[]>([])
const totalDocs = ref(0)
const activeCategoryId = ref<number | null>(null)
const loading = ref(false)
const selectedDocIds = ref<number[]>([])
const batchDeleting = ref(false)

const filters = reactive({
  visibility: '',
  effectiveStatus: '',
  keyword: ''
})

const filteredDocs = computed(() => {
  if (!filters.effectiveStatus) return docs.value
  return docs.value.filter((d) => (d.effectiveStatus || 'ACTIVE') === filters.effectiveStatus)
})

const healthVisible = ref(false)
const loadingHealth = ref(false)
const healthData = ref<RagHealthVO | null>(null)

const showCategoryForm = ref(false)
const savingCat = ref(false)
const catForm = reactive({ name: '', code: '', description: '' })

const uploadVisible = ref(false)
const uploading = ref(false)
const isDragging = ref(false)
const fileInputRef = ref<HTMLInputElement | null>(null)
const uploadForm = reactive<{
  file: File | null
  title: string
  categoryId: number | undefined
  visibility: string
  securityLvl: string
  chunkSize: number
  chunkOverlap: number
}>({
  file: null,
  title: '',
  categoryId: undefined,
  visibility: 'PUBLIC',
  securityLvl: 'INTERNAL',
  chunkSize: 500,
  chunkOverlap: 80
})

const createTextVisible = ref(false)
const creatingText = ref(false)
const textForm = reactive<{
  title: string
  content: string
  categoryId: number | undefined
  visibility: string
  securityLvl: string
  chunkSize: number
  chunkOverlap: number
}>({
  title: '',
  content: '',
  categoryId: undefined,
  visibility: 'PUBLIC',
  securityLvl: 'INTERNAL',
  chunkSize: 500,
  chunkOverlap: 80
})

const debugVisible = ref(false)
const debugging = ref(false)
const debugResult = ref<RagDebugSearchVO | null>(null)
const debugForm = reactive<{
  query: string
  categoryId: number | undefined
  topK: number
  simulateRole: string
  simulateDeptId: number | undefined
}>({
  query: '',
  categoryId: undefined,
  topK: 6,
  simulateRole: authStore.user?.roleCode || 'EMPLOYEE',
  simulateDeptId: authStore.user?.deptId
})

const editVisible = ref(false)
const savingEdit = ref(false)
const editingDocId = ref<number | null>(null)
const editForm = reactive({
  title: '',
  categoryId: 1,
  visibility: 'PUBLIC',
  securityLvl: 'INTERNAL',
  version: '',
  effectiveDate: '',
  expiryDate: ''
})

const chunkVisible = ref(false)
const loadingChunks = ref(false)
const reindexing = ref(false)
const savingChunkId = ref<number | null>(null)
const activeDoc = ref<KnowledgeDoc | null>(null)
const chunks = ref<KbChunk[]>([])
const chunkDrafts = reactive<Record<number, string>>({})
const reindexForm = reactive({ chunkSize: 500, chunkOverlap: 80 })

const columns: PrimaryTableCol<KnowledgeDoc>[] = [
  { colKey: 'row-select', type: 'multiple', width: 46 },
  { colKey: 'title', title: '文档名称', minWidth: 220, ellipsis: true },
  { colKey: 'categoryId', title: '分类', width: 120, ellipsis: true },
  { colKey: 'lifecycle', title: '版本 / 生命周期', width: 146 },
  { colKey: 'visibility', title: 'ACL 范围', width: 104 },
  { colKey: 'securityLvl', title: '密级', width: 80 },
  { colKey: 'chunkCount', title: '切片数', width: 80, align: 'right' },
  { colKey: 'status', title: '索引', width: 84 },
  { colKey: 'updatedAt', title: '更新时间', width: 152 },
  { colKey: 'op', title: '操作', width: 210, fixed: 'right' }
]

const downvotedColumns: PrimaryTableCol<RagHealthDownvotedQuery>[] = [
  { colKey: 'username', title: '用户', width: 96, ellipsis: true },
  { colKey: 'scene', title: '场景', width: 88, ellipsis: true },
  { colKey: 'question', title: '提问内容', minWidth: 180, ellipsis: true },
  { colKey: 'createdAt', title: '时间', width: 138 }
]

function categoryName(id?: number) {
  return categories.value.find((c) => c.id === id)?.name || '未分类'
}

function onSelectChange(keys: Array<string | number>) {
  selectedDocIds.value = keys.map((k) => Number(k)).filter((n) => !Number.isNaN(n))
}

async function loadCategories() {
  const { data } = await request.get<ApiResult<KbCategory[]>>('/rag/categories')
  categories.value = data.data || []
  if (!uploadForm.categoryId && categories.value.length > 0) {
    uploadForm.categoryId = categories.value[0].id
  }
  if (!textForm.categoryId && categories.value.length > 0) {
    textForm.categoryId = categories.value[0].id
  }
}

async function loadDepts() {
  try {
    const { data } = await request.get<ApiResult<SysDept[]>>('/admin/depts')
    depts.value = data.data || []
  } catch {
    depts.value = []
  }
}

async function loadDocs() {
  loading.value = true
  try {
    const params: Record<string, unknown> = {}
    if (activeCategoryId.value !== null) params.categoryId = activeCategoryId.value
    if (filters.visibility) params.visibility = filters.visibility
    if (filters.effectiveStatus) params.effectiveStatus = filters.effectiveStatus
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    const { data } = await request.get<ApiResult<KnowledgeDoc[]>>('/rag/docs', { params })
    docs.value = data.data || []
    selectedDocIds.value = []
    if (activeCategoryId.value === null && !filters.visibility && !filters.effectiveStatus && !filters.keyword.trim()) {
      totalDocs.value = docs.value.length
    }
  } finally {
    loading.value = false
  }
}

function selectCategory(id: number | null) {
  activeCategoryId.value = id
  loadDocs()
}

async function createCategory() {
  if (!catForm.name.trim() || !catForm.code.trim()) {
    MessagePlugin.warning('请填写分类名称与唯一编码')
    return
  }
  savingCat.value = true
  try {
    await request.post('/rag/categories', {
      name: catForm.name.trim(),
      code: catForm.code.trim().toUpperCase(),
      description: catForm.description.trim(),
      sortOrder: categories.value.length + 1
    })
    MessagePlugin.success('分类已创建')
    catForm.name = ''
    catForm.code = ''
    catForm.description = ''
    showCategoryForm.value = false
    await loadCategories()
  } finally {
    savingCat.value = false
  }
}

async function deleteCategory(id: number) {
  await request.delete(`/rag/categories/${id}`)
  MessagePlugin.success('分类已删除')
  if (activeCategoryId.value === id) activeCategoryId.value = null
  await loadCategories()
  await loadDocs()
}

function openUploadDrawer() {
  uploadForm.file = null
  uploadForm.title = ''
  uploadForm.categoryId = activeCategoryId.value ?? categories.value[0]?.id
  uploadForm.visibility = 'PUBLIC'
  uploadForm.securityLvl = 'INTERNAL'
  uploadForm.chunkSize = 500
  uploadForm.chunkOverlap = 80
  uploadVisible.value = true
}

function openCreateTextDrawer() {
  textForm.title = ''
  textForm.content = ''
  textForm.categoryId = activeCategoryId.value ?? categories.value[0]?.id
  textForm.visibility = 'PUBLIC'
  textForm.securityLvl = 'INTERNAL'
  textForm.chunkSize = 500
  textForm.chunkOverlap = 80
  createTextVisible.value = true
}

async function submitCreateText() {
  if (!textForm.title.trim() || !textForm.content.trim()) {
    MessagePlugin.warning('请填写文档标题与 Markdown 正文')
    return
  }
  creatingText.value = true
  try {
    const { data } = await request.post<ApiResult<KnowledgeDoc>>('/rag/docs/create-text', {
      title: textForm.title.trim(),
      content: textForm.content,
      categoryId: textForm.categoryId,
      visibility: textForm.visibility,
      securityLvl: textForm.securityLvl,
      chunkSize: textForm.chunkSize,
      chunkOverlap: textForm.chunkOverlap
    })
    MessagePlugin.success(`文档《${data.data.title}》已入库，生成 ${data.data.chunkCount} 个切片`)
    createTextVisible.value = false
    await loadDocs()
  } finally {
    creatingText.value = false
  }
}

function openDebugDrawer() {
  debugForm.simulateRole = authStore.user?.roleCode || 'EMPLOYEE'
  debugForm.simulateDeptId = authStore.user?.deptId
  debugVisible.value = true
}

async function runDebugSearch() {
  if (!debugForm.query.trim()) {
    MessagePlugin.warning('请输入检索问句或关键词')
    return
  }
  debugging.value = true
  try {
    const { data } = await request.post<ApiResult<RagDebugSearchVO>>('/rag/debug/search', {
      query: debugForm.query.trim(),
      categoryId: debugForm.categoryId || undefined,
      topK: debugForm.topK,
      simulateRole: debugForm.simulateRole,
      simulateDeptId: debugForm.simulateDeptId || undefined
    })
    debugResult.value = data.data
  } finally {
    debugging.value = false
  }
}

async function batchDeleteSelected() {
  if (selectedDocIds.value.length === 0) return
  batchDeleting.value = true
  try {
    await request.post('/rag/docs/batch-delete', { ids: selectedDocIds.value })
    MessagePlugin.success(`已批量删除 ${selectedDocIds.value.length} 份文档`)
    selectedDocIds.value = []
    await loadDocs()
  } finally {
    batchDeleting.value = false
  }
}

function onFileSelected(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0]
  if (f) {
    uploadForm.file = f
    if (!uploadForm.title) {
      uploadForm.title = f.name.replace(/\.[^.]+$/, '')
    }
  }
  input.value = ''
}

function onDropFile(e: DragEvent) {
  isDragging.value = false
  const f = e.dataTransfer?.files?.[0]
  if (f) {
    uploadForm.file = f
    if (!uploadForm.title) {
      uploadForm.title = f.name.replace(/\.[^.]+$/, '')
    }
  }
}

async function submitUpload() {
  if (!uploadForm.file) {
    MessagePlugin.warning('请先选择待上传文档')
    return
  }
  uploading.value = true
  try {
    const fd = new FormData()
    fd.append('file', uploadForm.file)
    if (uploadForm.title.trim()) fd.append('title', uploadForm.title.trim())
    if (uploadForm.categoryId) fd.append('categoryId', String(uploadForm.categoryId))
    fd.append('visibility', uploadForm.visibility)
    fd.append('securityLvl', uploadForm.securityLvl)
    fd.append('chunkSize', String(uploadForm.chunkSize))
    fd.append('chunkOverlap', String(uploadForm.chunkOverlap))

    await request.post('/rag/docs/upload', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    MessagePlugin.success('文档已解析并完成切片索引')
    uploadVisible.value = false
    await loadDocs()
  } finally {
    uploading.value = false
  }
}

function openHealthDrawer() {
  healthVisible.value = true
  loadHealth()
}

async function loadHealth() {
  loadingHealth.value = true
  try {
    const { data } = await request.get<ApiResult<RagHealthVO>>('/rag/health')
    healthData.value = data.data
  } finally {
    loadingHealth.value = false
  }
}

async function toggleDocStatus(doc: KnowledgeDoc) {
  const nextStatus = doc.effectiveStatus === 'DEPRECATED' ? 'ACTIVE' : 'DEPRECATED'
  const { data } = await request.post<ApiResult<KnowledgeDoc>>(`/rag/docs/${doc.id}/status`, null, {
    params: { status: nextStatus }
  })
  doc.effectiveStatus = data.data?.effectiveStatus || nextStatus
  MessagePlugin.success(nextStatus === 'DEPRECATED' ? '文档已标记为废止' : '文档已恢复为生效中')
}

function normalizeDateInput(val?: string) {
  if (!val) return ''
  return val.length >= 10 ? val.slice(0, 10) : val
}

function openEditDrawer(doc: KnowledgeDoc) {
  editingDocId.value = doc.id
  editForm.title = doc.title
  editForm.categoryId = doc.categoryId || categories.value[0]?.id || 1
  editForm.visibility = doc.visibility
  editForm.securityLvl = doc.securityLvl
  editForm.version = doc.version || 'v1.0'
  editForm.effectiveDate = normalizeDateInput(doc.effectiveDate)
  editForm.expiryDate = normalizeDateInput(doc.expiryDate)
  editVisible.value = true
}

async function submitEdit() {
  if (!editingDocId.value || !editForm.title.trim()) {
    MessagePlugin.warning('文档标题不能为空')
    return
  }
  savingEdit.value = true
  try {
    await request.put(`/rag/docs/${editingDocId.value}`, {
      title: editForm.title.trim(),
      categoryId: editForm.categoryId,
      visibility: editForm.visibility,
      securityLvl: editForm.securityLvl,
      version: editForm.version.trim() || undefined,
      effectiveDate: editForm.effectiveDate || null,
      expiryDate: editForm.expiryDate || null
    })
    MessagePlugin.success('文档元数据已更新')
    editVisible.value = false
    await loadDocs()
  } finally {
    savingEdit.value = false
  }
}

async function deleteDoc(id: number) {
  await request.delete(`/rag/docs/${id}`)
  MessagePlugin.success('文档及切片已删除')
  await loadDocs()
}

async function openChunkDrawer(doc: KnowledgeDoc) {
  activeDoc.value = doc
  reindexForm.chunkSize = doc.chunkSize || 500
  reindexForm.chunkOverlap = doc.chunkOverlap || 80
  chunkVisible.value = true
  await loadChunks(doc.id)
}

async function loadChunks(docId: number) {
  loadingChunks.value = true
  try {
    const { data } = await request.get<ApiResult<KbChunk[]>>(`/rag/docs/${docId}/chunks`)
    chunks.value = data.data || []
    for (const c of chunks.value) {
      chunkDrafts[c.id] = c.content
    }
  } finally {
    loadingChunks.value = false
  }
}

async function saveChunk(chunk: KbChunk) {
  const next = (chunkDrafts[chunk.id] || '').trim()
  if (!next) {
    MessagePlugin.warning('切片内容不能为空')
    return
  }
  savingChunkId.value = chunk.id
  try {
    const { data } = await request.put<ApiResult<KbChunk>>(`/rag/chunks/${chunk.id}`, { content: next })
    chunk.content = data.data.content
    chunk.charCount = data.data.charCount
    chunkDrafts[chunk.id] = data.data.content
    MessagePlugin.success(`Chunk #${chunk.chunkIndex} 已保存`)
  } finally {
    savingChunkId.value = null
  }
}

async function reindexDoc() {
  if (!activeDoc.value) return
  reindexing.value = true
  try {
    const { data } = await request.post<ApiResult<KnowledgeDoc>>(`/rag/docs/${activeDoc.value.id}/reindex`, {
      chunkSize: reindexForm.chunkSize,
      chunkOverlap: reindexForm.chunkOverlap
    })
    activeDoc.value = data.data
    MessagePlugin.success(`已完成重建，共生成 ${data.data.chunkCount} 个切片`)
    await loadChunks(data.data.id)
    await loadDocs()
  } finally {
    reindexing.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadCategories(), loadDepts()])
  await loadDocs()
  if (route.query.upload === '1') {
    openUploadDrawer()
  }
})
</script>

<style scoped>
.kb-layout {
  display: grid;
  grid-template-columns: 236px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
  min-width: 0;
}

.kb-sidebar {
  padding: 14px 12px;
}

.kb-side-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 2px 6px 10px;
}

.kb-side-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.cat-inline-form {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px;
  margin-bottom: 10px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
}

.cat-form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 6px;
}

.cat-list {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.cat-item {
  width: 100%;
  border: none;
  background: transparent;
  border-radius: 6px;
  padding: 8px 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 13.5px;
  color: var(--ys-ink-secondary);
  cursor: pointer;
  transition: background-color var(--ys-transition), color var(--ys-transition);
}

.cat-item:hover {
  background: var(--ys-bg-subtle);
  color: var(--ys-ink-primary);
}

.cat-item.active {
  background: var(--ys-brand-soft);
  color: var(--ys-brand);
  font-weight: 500;
}

.cat-item-main {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.cat-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cat-count {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.cat-del-btn {
  opacity: 0;
  transition: opacity var(--ys-transition);
}

.cat-item:hover .cat-del-btn,
.cat-item:focus-within .cat-del-btn {
  opacity: 1;
}

.kb-toolbar {
  margin-bottom: 14px;
}

.doc-title-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.doc-icon {
  color: var(--ys-brand);
  flex-shrink: 0;
}

.doc-title-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.doc-name {
  font-weight: 500;
  color: var(--ys-ink-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.doc-meta {
  font-size: 12px;
  color: var(--ys-ink-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.op-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.lifecycle-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.health-wrap {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.health-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.health-sub {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

.health-kpis {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  overflow: hidden;
  background: var(--ys-bg-subtle);
}

.health-kpi {
  padding: 12px 10px;
  border-right: 1px solid var(--ys-border);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.health-kpi:last-child {
  border-right: none;
}

.hk-label {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
}

.hk-val {
  font-size: 20px;
  font-weight: 700;
  color: var(--ys-ink-primary);
}

.hk-val.ok { color: var(--ys-success); }
.hk-val.muted { color: var(--ys-ink-muted); }
.hk-val.warn { color: var(--ys-warning); }
.hk-val.danger { color: var(--ys-danger); }

.health-section {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.health-section-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.time-cell {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

.drawer-form {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.form-row-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.dropzone {
  width: 100%;
  border: 1px dashed var(--ys-border-strong);
  border-radius: 8px;
  background: var(--ys-bg-subtle);
  padding: 22px 16px;
  text-align: center;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.dropzone:hover,
.dropzone.dragging {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
}

.hidden-file {
  display: none;
}

.drop-icon {
  color: var(--ys-brand);
}

.drop-hint,
.drop-selected {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
}

.drop-selected strong,
.drop-hint strong {
  color: var(--ys-ink-primary);
}

.drawer-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.chunk-studio {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.reindex-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 14px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
}

.reindex-inputs {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.reindex-label {
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
}

.chunk-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.chunk-item {
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.chunk-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.chunk-badges {
  display: flex;
  align-items: center;
  gap: 8px;
}

.chunk-chars {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.debug-wrap {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.debug-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  overflow: hidden;
  background: var(--ys-bg-subtle);
}

.debug-metric {
  padding: 10px 12px;
  border-right: 1px solid var(--ys-border);
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.debug-metric:last-child {
  border-right: none;
}

.dm-label {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
}

.dm-val {
  font-size: 18px;
  font-weight: 700;
  color: var(--ys-ink-primary);
}

.dm-val.ok {
  color: var(--ys-success);
}

.dm-val.blocked {
  color: var(--ys-danger);
}

.debug-hits {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.debug-hit {
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.debug-hit-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.debug-hit-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13.5px;
  min-width: 0;
}

.hit-score {
  font-size: 12px;
  color: var(--ys-brand);
  font-weight: 600;
}

.hit-terms {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.hit-terms-label {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.hit-snippet {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--ys-ink-secondary);
  white-space: pre-wrap;
}

@media (hover: none) {
  .cat-del-btn {
    opacity: 1;
  }
}

@media (max-width: 960px) {
  .kb-layout {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 540px) {
  .form-row-2,
  .debug-metrics {
    grid-template-columns: 1fr 1fr;
  }
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
