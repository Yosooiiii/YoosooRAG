CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS hstore;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

CREATE TABLE IF NOT EXISTS sys_dept (
    id          BIGSERIAL PRIMARY KEY,
    parent_id   BIGINT       NOT NULL DEFAULT 0,
    dept_name   VARCHAR(64)  NOT NULL,
    dept_code   VARCHAR(32)  NOT NULL UNIQUE,
    leader_name VARCHAR(64),
    sort_order  INT          NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_role (
    id          BIGSERIAL PRIMARY KEY,
    role_name   VARCHAR(64)  NOT NULL,
    role_code   VARCHAR(32)  NOT NULL UNIQUE,
    data_scope  VARCHAR(32)  NOT NULL DEFAULT 'DEPT',
    sort_order  INT          NOT NULL DEFAULT 0,
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    is_system   BOOLEAN      NOT NULL DEFAULT FALSE,
    remark      VARCHAR(255),
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_menu (
    id          BIGSERIAL PRIMARY KEY,
    parent_id   BIGINT       NOT NULL DEFAULT 0,
    menu_name   VARCHAR(64)  NOT NULL,
    menu_type   VARCHAR(8)   NOT NULL DEFAULT 'C',
    path        VARCHAR(128),
    component   VARCHAR(128),
    perms       VARCHAR(128),
    icon        VARCHAR(64),
    sort_order  INT          NOT NULL DEFAULT 0,
    visible     BOOLEAN      NOT NULL DEFAULT TRUE,
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_role_menu (
    role_id BIGINT NOT NULL REFERENCES sys_role(id) ON DELETE CASCADE,
    menu_id BIGINT NOT NULL REFERENCES sys_menu(id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, menu_id)
);

CREATE TABLE IF NOT EXISTS sys_user (
    id               BIGSERIAL PRIMARY KEY,
    username         VARCHAR(64)  NOT NULL UNIQUE,
    password_hash    VARCHAR(128) NOT NULL,
    nickname         VARCHAR(64)  NOT NULL,
    email            VARCHAR(128),
    phone            VARCHAR(32),
    dept_id          BIGINT       NOT NULL REFERENCES sys_dept(id),
    role_code        VARCHAR(32)  NOT NULL DEFAULT 'EMPLOYEE',
    enabled          BOOLEAN      NOT NULL DEFAULT TRUE,
    login_fail_count INT          NOT NULL DEFAULT 0,
    locked_until     TIMESTAMP,
    last_login_at    TIMESTAMP,
    last_login_ip    VARCHAR(64),
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_dict_type (
    id         BIGSERIAL PRIMARY KEY,
    dict_name  VARCHAR(64)  NOT NULL,
    dict_type  VARCHAR(64)  NOT NULL UNIQUE,
    enabled    BOOLEAN      NOT NULL DEFAULT TRUE,
    remark     VARCHAR(255),
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_dict_data (
    id          BIGSERIAL PRIMARY KEY,
    dict_type   VARCHAR(64)  NOT NULL,
    dict_label  VARCHAR(64)  NOT NULL,
    dict_value  VARCHAR(64)  NOT NULL,
    tag_theme   VARCHAR(32)  NOT NULL DEFAULT 'default',
    sort_order  INT          NOT NULL DEFAULT 0,
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    is_default  BOOLEAN      NOT NULL DEFAULT FALSE,
    remark      VARCHAR(255),
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_config (
    id           BIGSERIAL PRIMARY KEY,
    config_key   VARCHAR(64)  NOT NULL UNIQUE,
    config_value TEXT         NOT NULL,
    config_group VARCHAR(32)  NOT NULL DEFAULT 'AI',
    description  VARCHAR(255),
    updated_by   VARCHAR(64),
    updated_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_storage_config (
    id            BIGSERIAL PRIMARY KEY,
    name          VARCHAR(64)  NOT NULL,
    provider      VARCHAR(32)  NOT NULL,
    endpoint      VARCHAR(255),
    bucket        VARCHAR(128),
    region        VARCHAR(64),
    access_key    VARCHAR(128),
    secret_key    VARCHAR(255),
    base_path     VARCHAR(255) DEFAULT './uploads',
    public_domain VARCHAR(255),
    is_default    BOOLEAN      NOT NULL DEFAULT FALSE,
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    remark        VARCHAR(255),
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_file_record (
    id               BIGSERIAL PRIMARY KEY,
    original_name    VARCHAR(255) NOT NULL,
    stored_name      VARCHAR(255) NOT NULL,
    file_ext         VARCHAR(32)  NOT NULL,
    file_size        BIGINT       NOT NULL DEFAULT 0,
    sha256           VARCHAR(64),
    storage_provider VARCHAR(32)  NOT NULL DEFAULT 'LOCAL',
    storage_path     VARCHAR(500) NOT NULL,
    biz_module       VARCHAR(32)  NOT NULL DEFAULT 'SYSTEM',
    uploader_id      BIGINT,
    uploader_name    VARCHAR(64),
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_online_session (
    id             BIGSERIAL PRIMARY KEY,
    token_id       VARCHAR(64)  NOT NULL UNIQUE,
    user_id        BIGINT       NOT NULL,
    username       VARCHAR(64)  NOT NULL,
    nickname       VARCHAR(64),
    dept_name      VARCHAR(64),
    role_code      VARCHAR(32),
    client_ip      VARCHAR(64),
    browser        VARCHAR(64),
    os             VARCHAR(64),
    login_time     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_active_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expire_at      TIMESTAMP    NOT NULL,
    revoked        BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS sys_login_log (
    id         BIGSERIAL PRIMARY KEY,
    trace_id   VARCHAR(64),
    username   VARCHAR(64) NOT NULL,
    client_ip  VARCHAR(64),
    browser    VARCHAR(64),
    os         VARCHAR(64),
    status     VARCHAR(16) NOT NULL DEFAULT 'SUCCESS',
    message    VARCHAR(255),
    cost_ms    BIGINT      NOT NULL DEFAULT 0,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_audit_log (
    id             BIGSERIAL PRIMARY KEY,
    trace_id       VARCHAR(64),
    operator_id    BIGINT,
    operator       VARCHAR(64)  NOT NULL,
    role_code      VARCHAR(32),
    module         VARCHAR(32)  NOT NULL,
    action         VARCHAR(64)  NOT NULL,
    target_id      VARCHAR(64),
    http_method    VARCHAR(16),
    request_uri    VARCHAR(255),
    client_ip      VARCHAR(64),
    request_params TEXT,
    cost_ms        BIGINT       NOT NULL DEFAULT 0,
    detail         TEXT,
    status         VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS',
    error_msg      TEXT,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS ai_query_log (
    id                 BIGSERIAL PRIMARY KEY,
    trace_id           VARCHAR(64),
    user_id            BIGINT,
    username           VARCHAR(64),
    dept_id            BIGINT,
    role_code          VARCHAR(32),
    scene              VARCHAR(32)  NOT NULL DEFAULT 'RAG_CHAT',
    question           TEXT         NOT NULL,
    answer_preview     TEXT,
    matched_doc_count  INT          NOT NULL DEFAULT 0,
    acl_filtered_count INT          NOT NULL DEFAULT 0,
    prompt_tokens      INT          NOT NULL DEFAULT 0,
    completion_tokens  INT          NOT NULL DEFAULT 0,
    total_tokens       INT          NOT NULL DEFAULT 0,
    cost_ms            BIGINT       NOT NULL DEFAULT 0,
    feedback           VARCHAR(16),
    status             VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS',
    error_msg          TEXT,
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS kb_category (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(64)  NOT NULL UNIQUE,
    code        VARCHAR(32)  NOT NULL UNIQUE,
    description VARCHAR(255),
    sort_order  INT          NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS kb_document (
    id               BIGSERIAL PRIMARY KEY,
    category_id      BIGINT       NOT NULL DEFAULT 1 REFERENCES kb_category(id),
    title            VARCHAR(200) NOT NULL,
    file_name        VARCHAR(255) NOT NULL,
    file_type        VARCHAR(32)  NOT NULL,
    file_size        BIGINT       NOT NULL DEFAULT 0,
    file_hash        VARCHAR(64),
    version          VARCHAR(16)  NOT NULL DEFAULT 'v1.0',
    effective_status VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    effective_date   DATE,
    expiry_date      DATE,
    dept_id          BIGINT       NOT NULL REFERENCES sys_dept(id),
    visibility       VARCHAR(32)  NOT NULL DEFAULT 'PUBLIC',
    security_lvl     VARCHAR(32)  NOT NULL DEFAULT 'INTERNAL',
    chunk_size       INT          NOT NULL DEFAULT 500,
    chunk_overlap    INT          NOT NULL DEFAULT 80,
    chunk_count      INT          NOT NULL DEFAULT 0,
    status           VARCHAR(32)  NOT NULL DEFAULT 'READY',
    content_preview  TEXT,
    full_content     TEXT,
    uploader_id      BIGINT       NOT NULL REFERENCES sys_user(id),
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS kb_chunk (
    id          BIGSERIAL PRIMARY KEY,
    doc_id      BIGINT      NOT NULL REFERENCES kb_document(id) ON DELETE CASCADE,
    category_id BIGINT      NOT NULL DEFAULT 1,
    dept_id     BIGINT      NOT NULL,
    visibility  VARCHAR(32) NOT NULL DEFAULT 'PUBLIC',
    chunk_index INT         NOT NULL DEFAULT 0,
    content     TEXT        NOT NULL,
    char_count  INT         NOT NULL DEFAULT 0,
    created_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS rag_session (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES sys_user(id),
    title       VARCHAR(200) NOT NULL,
    category_id BIGINT,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS rag_message (
    id             BIGSERIAL PRIMARY KEY,
    session_id     BIGINT      NOT NULL REFERENCES rag_session(id) ON DELETE CASCADE,
    role           VARCHAR(16) NOT NULL,
    content        TEXT        NOT NULL,
    citations_json TEXT,
    feedback       VARCHAR(16),
    created_at     TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_notification (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES sys_user(id) ON DELETE CASCADE,
    type        VARCHAR(32)  NOT NULL DEFAULT 'SYSTEM',
    title       VARCHAR(200) NOT NULL,
    content     TEXT         NOT NULL,
    biz_type    VARCHAR(32),
    biz_id      BIGINT,
    is_read     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS rag_prompt_template (
    id              BIGSERIAL PRIMARY KEY,
    name            VARCHAR(100) NOT NULL,
    category        VARCHAR(32)  NOT NULL DEFAULT 'POLICY',
    description     VARCHAR(255),
    prompt_template TEXT         NOT NULL,
    is_system       BOOLEAN      NOT NULL DEFAULT FALSE,
    usage_count     INT          NOT NULL DEFAULT 0,
    creator_id      BIGINT,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS ai_doc_draft (
    id                BIGSERIAL PRIMARY KEY,
    title             VARCHAR(200) NOT NULL,
    doc_type          VARCHAR(32)  NOT NULL DEFAULT 'NOTICE',
    prompt            TEXT,
    content           TEXT         NOT NULL,
    compliance_report TEXT,
    status            VARCHAR(32)  NOT NULL DEFAULT 'DRAFT',
    published_doc_id  BIGINT,
    author_id         BIGINT       NOT NULL REFERENCES sys_user(id),
    dept_id           BIGINT       NOT NULL REFERENCES sys_dept(id),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS oa_approval_order (
    id                   BIGSERIAL PRIMARY KEY,
    order_no             VARCHAR(64)    NOT NULL UNIQUE,
    biz_type             VARCHAR(32)    NOT NULL DEFAULT 'EXPENSE',
    title                VARCHAR(200)   NOT NULL,
    applicant_id         BIGINT         NOT NULL REFERENCES sys_user(id),
    applicant_name       VARCHAR(64),
    dept_id              BIGINT         NOT NULL REFERENCES sys_dept(id),
    amount               NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    city                 VARCHAR(64),
    days                 INT            DEFAULT 1,
    leave_type           VARCHAR(32),
    item_spec            VARCHAR(255),
    reason               TEXT           NOT NULL,
    status               VARCHAR(32)    NOT NULL DEFAULT 'PENDING',
    current_node         VARCHAR(64),
    process_key          VARCHAR(64),
    process_instance_id  VARCHAR(64),
    form_template_id     BIGINT,
    form_data_json       TEXT,
    attachments_json     TEXT,
    cc_user_ids          VARCHAR(255),
    ai_risk_level        VARCHAR(16)    DEFAULT 'UNKNOWN',
    ai_audit_summary     TEXT,
    ai_matched_rule      TEXT,
    ai_suggestion        TEXT,
    created_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS oa_process_model (
    id                    BIGSERIAL PRIMARY KEY,
    model_key             VARCHAR(64)  NOT NULL UNIQUE,
    name                  VARCHAR(128) NOT NULL,
    biz_type              VARCHAR(32)  NOT NULL DEFAULT 'EXPENSE',
    description           VARCHAR(255),
    graph_json            TEXT         NOT NULL,
    bpmn_xml              TEXT,
    deployed              BOOLEAN      NOT NULL DEFAULT FALSE,
    deployment_id         VARCHAR(64),
    process_definition_id VARCHAR(128),
    version               INT          NOT NULL DEFAULT 1,
    created_by            VARCHAR(64),
    created_at            TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS oa_form_template (
    id             BIGSERIAL PRIMARY KEY,
    form_code      VARCHAR(64)  NOT NULL UNIQUE,
    name           VARCHAR(128) NOT NULL,
    biz_type       VARCHAR(32)  NOT NULL DEFAULT 'CUSTOM',
    process_key    VARCHAR(64),
    description    VARCHAR(255),
    schema_json    TEXT         NOT NULL,
    enabled        BOOLEAN      NOT NULL DEFAULT TRUE,
    version        INT          NOT NULL DEFAULT 1,
    created_by     VARCHAR(64),
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS doc_contract_template (
    id                  BIGSERIAL PRIMARY KEY,
    template_code       VARCHAR(64)  NOT NULL UNIQUE,
    name                VARCHAR(128) NOT NULL,
    category            VARCHAR(32)  NOT NULL DEFAULT 'SERVICE',
    description         VARCHAR(255),
    page_settings_json  TEXT,
    blocks_json         TEXT         NOT NULL,
    variables_json      TEXT,
    is_builtin          BOOLEAN      NOT NULL DEFAULT FALSE,
    usage_count         INT          NOT NULL DEFAULT 0,
    created_by          VARCHAR(64),
    created_at          TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS doc_contract_component (
    id              BIGSERIAL PRIMARY KEY,
    component_code  VARCHAR(64)  NOT NULL UNIQUE,
    name            VARCHAR(128) NOT NULL,
    category        VARCHAR(32)  NOT NULL DEFAULT 'CUSTOM',
    icon            VARCHAR(16)  NOT NULL DEFAULT '🧩',
    description     VARCHAR(255),
    blocks_json     TEXT         NOT NULL,
    is_builtin      BOOLEAN      NOT NULL DEFAULT FALSE,
    usage_count     INT          NOT NULL DEFAULT 0,
    created_by      VARCHAR(64),
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS ai_agent (
    id                   BIGSERIAL PRIMARY KEY,
    agent_code           VARCHAR(64)  NOT NULL UNIQUE,
    name                 VARCHAR(100) NOT NULL,
    avatar_color         VARCHAR(32)  NOT NULL DEFAULT '#0052d9',
    description          VARCHAR(255),
    system_prompt        TEXT         NOT NULL,
    model_name           VARCHAR(64)  NOT NULL DEFAULT 'deepseek-chat',
    temperature          DOUBLE PRECISION NOT NULL DEFAULT 0.2,
    max_tokens           INT          NOT NULL DEFAULT 2048,
    top_k                INT          NOT NULL DEFAULT 4,
    similarity_threshold DOUBLE PRECISION NOT NULL DEFAULT 0.15,
    enable_rag           BOOLEAN      NOT NULL DEFAULT TRUE,
    strict_rag_only      BOOLEAN      NOT NULL DEFAULT FALSE,
    enable_pii_mask      BOOLEAN      NOT NULL DEFAULT TRUE,
    category_ids         VARCHAR(255),
    visibility           VARCHAR(32)  NOT NULL DEFAULT 'PUBLIC',
    dept_id              BIGINT,
    welcome_message      TEXT,
    starter_prompts_json TEXT,
    enabled              BOOLEAN      NOT NULL DEFAULT TRUE,
    is_default           BOOLEAN      NOT NULL DEFAULT FALSE,
    usage_count          INT          NOT NULL DEFAULT 0,
    created_by           VARCHAR(64),
    created_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS ai_llm_provider (
    id             BIGSERIAL PRIMARY KEY,
    provider_code  VARCHAR(64)  NOT NULL UNIQUE,
    name           VARCHAR(100) NOT NULL,
    provider_type  VARCHAR(32)  NOT NULL DEFAULT 'OPENAI_COMPAT',
    base_url       VARCHAR(255) NOT NULL,
    api_key        VARCHAR(255),
    chat_model     VARCHAR(100) NOT NULL,
    available_models VARCHAR(500),
    is_default     BOOLEAN      NOT NULL DEFAULT FALSE,
    enabled        BOOLEAN      NOT NULL DEFAULT TRUE,
    remark         VARCHAR(255),
    updated_by     VARCHAR(64),
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_kb_doc_dept ON kb_document(dept_id);
CREATE INDEX IF NOT EXISTS idx_kb_chunk_doc ON kb_chunk(doc_id);
CREATE INDEX IF NOT EXISTS idx_rag_session_user ON rag_session(user_id);
CREATE INDEX IF NOT EXISTS idx_rag_msg_session ON rag_message(session_id);
CREATE INDEX IF NOT EXISTS idx_oa_order_applicant ON oa_approval_order(applicant_id);
CREATE INDEX IF NOT EXISTS idx_oa_order_proc ON oa_approval_order(process_instance_id);
CREATE INDEX IF NOT EXISTS idx_audit_created ON sys_audit_log(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_login_log_created ON sys_login_log(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_online_token ON sys_online_session(token_id);
CREATE INDEX IF NOT EXISTS idx_ai_query_created ON ai_query_log(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_dict_data_type ON sys_dict_data(dict_type);
CREATE INDEX IF NOT EXISTS idx_file_sha256 ON sys_file_record(sha256);
CREATE INDEX IF NOT EXISTS idx_oa_order_status_created ON oa_approval_order(status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_oa_order_dept_status ON oa_approval_order(dept_id, status);
CREATE INDEX IF NOT EXISTS idx_oa_order_risk_status ON oa_approval_order(ai_risk_level, status);
CREATE INDEX IF NOT EXISTS idx_oa_order_no ON oa_approval_order(order_no);
CREATE INDEX IF NOT EXISTS idx_sys_notif_user_read ON sys_notification(user_id, is_read, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_kb_chunk_category ON kb_chunk(category_id);
CREATE INDEX IF NOT EXISTS idx_online_user ON sys_online_session(user_id);
CREATE INDEX IF NOT EXISTS idx_ai_query_user_created ON ai_query_log(user_id, created_at DESC);

INSERT INTO sys_dept (id, parent_id, dept_name, dept_code, leader_name, sort_order) VALUES
    (1, 0, '潍坊总部集团', 'HQ_GROUP', '陈总', 1),
    (2, 1, '综合管理部', 'HQ_ADMIN', '陈总监', 2),
    (3, 1, '智能制造研发中心', 'RD_CENTER', '张经理', 3),
    (4, 3, 'AI 算法与平台组', 'RD_AI', '王工', 1),
    (5, 3, '工业软件研发组', 'RD_MES', '赵工', 2),
    (6, 1, '计划财务部', 'FINANCE', '李会计', 4),
    (7, 1, '供应链与采购部', 'PROCUREMENT', '周主管', 5)
ON CONFLICT (dept_code) DO NOTHING;

INSERT INTO sys_role (id, role_name, role_code, data_scope, sort_order, enabled, is_system, remark) VALUES
    (1, '超级管理员', 'ADMIN', 'ALL', 1, TRUE, TRUE, '拥有全系统功能权限与全部门数据范围'),
    (2, '部门经理', 'MANAGER', 'DEPT_AND_CHILD', 2, TRUE, TRUE, '负责本部门及子部门审批与知识管理'),
    (3, '财务复核', 'FINANCE', 'DEPT', 3, TRUE, TRUE, '负责大额/高风险报销、采购与合同财务复核'),
    (4, '普通员工', 'EMPLOYEE', 'SELF', 4, TRUE, TRUE, '发起审批与使用 AI 制度问答'),
    (5, '人事专员', 'HR', 'DEPT', 5, TRUE, TRUE, '负责人事考勤制度、AI 公文起草与合规审查')
ON CONFLICT (role_code) DO NOTHING;

INSERT INTO sys_menu (id, parent_id, menu_name, menu_type, path, component, perms, icon, sort_order) VALUES
    (1, 0, '业务协同', 'M', '/workspace', NULL, NULL, 'app', 1),
    (11, 1, '工作台', 'C', '/dashboard', 'DashboardView', 'dashboard:view', 'dashboard', 1),
    (12, 1, '知识库中心', 'C', '/knowledge', 'KnowledgeView', 'rag:doc:list', 'book-open', 2),
    (121, 12, '上传/新建制度', 'F', NULL, NULL, 'rag:doc:add', NULL, 1),
    (122, 12, '删除制度', 'F', NULL, NULL, 'rag:doc:delete', NULL, 2),
    (123, 12, '检索与ACL实验室', 'F', NULL, NULL, 'rag:debug:run', NULL, 3),
    (13, 1, 'AI 制度问答', 'C', '/chat', 'RagChatView', 'rag:chat:use', 'chat-message', 3),
    (14, 1, 'AI 公文与合规', 'C', '/doc-studio', 'DocStudioView', 'doc:studio:use', 'file-paste', 4),
    (15, 1, 'OA 审批中心', 'C', '/approvals', 'ApprovalView', 'oa:approval:list', 'task-checked', 5),
    (151, 15, '办理审批任务', 'F', NULL, NULL, 'oa:task:approve', NULL, 1),
    (16, 1, '流程画板设计器', 'C', '/oa/designer', 'WorkflowDesignerView', 'oa:process:design', 'tree-round-dot', 6),
    (17, 1, '账号设置', 'C', '/account', 'AccountSettingsView', 'account:profile:use', 'user-setting', 7),
    (2, 0, '系统管理', 'M', '/system', NULL, NULL, 'setting', 2),
    (21, 2, '用户与部门', 'C', '/admin/org', 'OrgAdminView', 'sys:user:list', 'usergroup', 1),
    (211, 21, '新增/编辑用户', 'F', NULL, NULL, 'sys:user:edit', NULL, 1),
    (212, 21, '删除用户', 'F', NULL, NULL, 'sys:user:delete', NULL, 2),
    (213, 21, '部门维护', 'F', NULL, NULL, 'sys:dept:edit', NULL, 3),
    (22, 2, '角色权限', 'C', '/admin/roles', 'RoleAdminView', 'sys:role:list', 'secured', 2),
    (221, 22, '角色授权维护', 'F', NULL, NULL, 'sys:role:edit', NULL, 1),
    (23, 2, '菜单管理', 'C', '/admin/menus', 'MenuAdminView', 'sys:menu:list', 'tree-round-dot', 3),
    (231, 23, '菜单维护', 'F', NULL, NULL, 'sys:menu:edit', NULL, 1),
    (24, 2, '数据字典', 'C', '/admin/dicts', 'DictAdminView', 'sys:dict:list', 'books', 4),
    (241, 24, '字典维护', 'F', NULL, NULL, 'sys:dict:edit', NULL, 1),
    (25, 2, '参数与 AI 配置', 'C', '/settings', 'SettingsView', 'sys:config:list', 'adjustment', 5),
    (251, 25, '修改系统参数', 'F', NULL, NULL, 'sys:config:edit', NULL, 1),
    (26, 2, '存储与文件', 'C', '/admin/storage', 'StorageFileView', 'sys:storage:list', 'server', 6),
    (261, 26, '存储与文件维护', 'F', NULL, NULL, 'sys:storage:edit', NULL, 1),
    (27, 2, '智能体配置', 'C', '/admin/agents', 'AgentAdminView', 'sys:agent:list', 'cpu', 7),
    (271, 27, '智能体维护', 'F', NULL, NULL, 'sys:agent:edit', NULL, 1),
    (3, 0, '系统监控', 'M', '/monitor', NULL, NULL, 'chart-analytics', 3),
    (31, 3, '操作审计日志', 'C', '/admin/audit', 'AuditLogView', 'monitor:audit:list', 'history', 1),
    (32, 3, '在线会话', 'C', '/monitor/online', 'OnlineSessionView', 'monitor:online:list', 'user-circle', 2),
    (321, 32, '强制下线', 'F', NULL, NULL, 'monitor:online:kick', NULL, 1),
    (33, 3, '登录日志', 'C', '/monitor/login-logs', 'LoginLogView', 'monitor:login:list', 'login', 3),
    (34, 3, 'AI 提问审计', 'C', '/monitor/ai-logs', 'AiQueryLogView', 'monitor:ai:list', 'chat-bubble', 4),
    (35, 3, '服务运行监控', 'C', '/monitor/server', 'ServerMonitorView', 'monitor:server:list', 'dashboard', 5)
ON CONFLICT DO NOTHING;

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT 1, id FROM sys_menu
ON CONFLICT DO NOTHING;

INSERT INTO sys_role_menu (role_id, menu_id) VALUES
    (2,1),(2,11),(2,12),(2,121),(2,13),(2,15),(2,151),(2,17),
    (3,1),(3,11),(3,12),(3,121),(3,13),(3,14),(3,15),(3,151),(3,17),(3,2),(3,21),(3,211),(3,212),(3,213),
    (4,1),(4,11),(4,12),(4,13),(4,15),(4,17),
    (5,1),(5,11),(5,12),(5,121),(5,13),(5,14),(5,15),(5,17),(5,2),(5,21),(5,211),(5,212),(5,213)
ON CONFLICT DO NOTHING;

INSERT INTO sys_user (id, username, password_hash, nickname, email, phone, dept_id, role_code) VALUES
    (1, 'admin',     '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '系统管理员', 'admin@yosoo.cn', '13800000001', 2, 'ADMIN'),
    (2, 'manager',   '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '张经理', 'manager@yosoo.cn', '13800000002', 3, 'MANAGER'),
    (3, 'finance',   '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '李会计', 'finance@yosoo.cn', '13800000003', 6, 'FINANCE'),
    (4, 'employee',  '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '王工', 'wang@yosoo.cn', '13800000004', 4, 'EMPLOYEE'),
    (5, 'hr',        '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '刘人事', 'hr@yosoo.cn', '13800000005', 2, 'HR'),
    (6, 'employee2', '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '赵工', 'zhao@yosoo.cn', '13800000006', 5, 'EMPLOYEE')
ON CONFLICT (username) DO NOTHING;

INSERT INTO sys_dict_type (id, dict_name, dict_type, enabled, remark) VALUES
    (1, '审批业务类型', 'oa_biz_type', TRUE, 'OA 审批流单据类型'),
    (2, 'AI 风险等级', 'ai_risk_level', TRUE, 'AI 合规预审风险分级'),
    (3, '知识库可见范围', 'kb_visibility', TRUE, '文档 ACL 权限隔离级别'),
    (4, '角色数据权限', 'sys_data_scope', TRUE, '角色组织数据范围定义'),
    (5, '公文起草类型', 'doc_draft_type', TRUE, 'AI 公文工作室文档类别')
ON CONFLICT (dict_type) DO NOTHING;

INSERT INTO sys_dict_data (id, dict_type, dict_label, dict_value, tag_theme, sort_order) VALUES
    (1, 'oa_biz_type', '差旅报销', 'EXPENSE', 'primary', 1),
    (2, 'oa_biz_type', '请假申请', 'LEAVE', 'success', 2),
    (3, 'oa_biz_type', '设备采购', 'PURCHASE', 'warning', 3),
    (4, 'oa_biz_type', '合同用印', 'CONTRACT', 'danger', 4),
    (5, 'ai_risk_level', '低风险合规', 'LOW', 'success', 1),
    (6, 'ai_risk_level', '中风险复核', 'MEDIUM', 'warning', 2),
    (7, 'ai_risk_level', '高风险拦截', 'HIGH', 'danger', 3),
    (8, 'kb_visibility', '全员公开', 'PUBLIC', 'success', 1),
    (9, 'kb_visibility', '仅本部门', 'DEPT', 'warning', 2),
    (10, 'kb_visibility', '仅管理员', 'ADMIN_ONLY', 'danger', 3),
    (11, 'sys_data_scope', '全部数据权限', 'ALL', 'primary', 1),
    (12, 'sys_data_scope', '本部门及子部门', 'DEPT_AND_CHILD', 'success', 2),
    (13, 'sys_data_scope', '仅本部门', 'DEPT', 'warning', 3),
    (14, 'sys_data_scope', '仅本人数据', 'SELF', 'default', 4),
    (15, 'doc_draft_type', '正式通知', 'NOTICE', 'primary', 1),
    (16, 'doc_draft_type', '请示报告', 'REPORT', 'success', 2),
    (17, 'doc_draft_type', '规章制度', 'POLICY', 'warning', 3),
    (18, 'doc_draft_type', '合同文本', 'CONTRACT', 'danger', 4)
ON CONFLICT DO NOTHING;

INSERT INTO sys_storage_config (id, name, provider, endpoint, bucket, region, access_key, secret_key, base_path, public_domain, is_default, enabled, remark) VALUES
    (1, '本地服务器存储', 'LOCAL', 'local://filesystem', 'yosoo-local', 'cn-local', '', '', './uploads', '/api/admin/files', TRUE, TRUE, '默认本地持久化目录，适合单机与 2C2G 轻量服务器'),
    (2, 'MinIO 私有对象存储', 'MINIO', 'http://127.0.0.1:9000', 'yosoo-rag', 'us-east-1', 'minioadmin', 'minioadmin', 'rag/', '', FALSE, FALSE, '内网私有化部署推荐'),
    (3, '阿里云 OSS 对象存储', 'ALIYUN_OSS', 'https://oss-cn-beijing.aliyuncs.com', 'yosoo-rag-prod', 'cn-beijing', '', '', 'rag/', '', FALSE, FALSE, '公网多实例水平扩容推荐')
ON CONFLICT DO NOTHING;

INSERT INTO kb_category (id, name, code, description, sort_order) VALUES
    (1, '差旅与财务制度', 'FINANCE_POLICY', '差旅住宿、费用报销、预算与资金审批规范', 1),
    (2, '人事与考勤规范', 'HR_POLICY', '年假、病假、调休、加班及出勤管理办法', 2),
    (3, '采购与供应链规范', 'PROCUREMENT_POLICY', '办公设备、研发耗材、比价与供应商准入制度', 3),
    (4, '部门核心机密', 'CONFIDENTIAL', '限指定部门与管理员访问的内部风控文件', 4)
ON CONFLICT (code) DO NOTHING;

INSERT INTO sys_config (config_key, config_value, config_group, description, updated_by) VALUES
    ('rag.top_k', '4', 'RAG', '单次检索召回的最大切片数量', 'admin'),
    ('rag.chunk_size', '500', 'RAG', '文档默认切片字符大小', 'admin'),
    ('rag.chunk_overlap', '80', 'RAG', '相邻切片重叠字符长度', 'admin'),
    ('ai.temperature', '0.2', 'AI', '大模型生成温度，越低越严谨', 'admin'),
    ('ai.system_prompt', '你是 YoosooRAG 企业制度与流程助手。严格依据参考资料回答，禁止编造公司未规定的条款，回答末尾注明引用制度标题。', 'AI', '企业问答系统提示词', 'admin'),
    ('policy.tier1_hotel_limit', '600', 'POLICY', '一线城市住宿标准上限（元/晚）', 'admin'),
    ('policy.tier2_hotel_limit', '500', 'POLICY', '青岛/济南/新一线城市住宿上限（元/晚）', 'admin'),
    ('policy.tier3_hotel_limit', '350', 'POLICY', '其他地级市住宿标准上限（元/晚）', 'admin'),
    ('policy.large_amount_threshold', '5000', 'POLICY', '单笔报销触发财务复核的大额阈值（元）', 'admin'),
    ('security.login_max_failures', '5', 'SECURITY', '连续登录失败触发自动锁定的次数阈值', 'admin'),
    ('security.lock_minutes', '15', 'SECURITY', '账号锁定冷却时长（分钟）', 'admin'),
    ('security.ai_rate_limit_per_min', '20', 'SECURITY', '单用户每分钟 AI 接口最大请求次数', 'admin'),
    ('security.daily_token_quota', '100000', 'SECURITY', '单用户每日 AI Token 消耗配额上限（0 表示不限）', 'admin'),
    ('security.pii_mask_enabled', 'true', 'SECURITY', '调用外部大模型前自动脱敏手机号/身份证/银行卡', 'admin'),
    ('security.password_require_complex', 'false', 'SECURITY', '是否强制要求密码包含字母与数字且不少于8位', 'admin'),
    ('security.blocked_ips', '', 'SECURITY', '已封禁的恶意客户端 IP 列表（逗号分隔）', 'admin'),
    ('alert.enabled', 'false', 'ALERT', '是否开启运维安全告警 Webhook 推送（钉钉/企微/飞书）', 'admin'),
    ('alert.webhook_url', '', 'ALERT', '告警机器人 Webhook 地址（留空仅记录日志）', 'admin'),
    ('file.allowed_exts', 'pdf,doc,docx,md,txt,xls,xlsx,png,jpg,jpeg', 'FILE', '全站允许上传的文件后缀白名单（逗号分隔）', 'admin'),
    ('file.max_size_mb', '20', 'FILE', '单文件最大上传体积限制（MB）', 'admin')
ON CONFLICT (config_key) DO NOTHING;

INSERT INTO kb_document (id, category_id, title, file_name, file_type, file_size, dept_id, visibility, security_lvl, chunk_size, chunk_overlap, chunk_count, status, content_preview, full_content, uploader_id) VALUES
    (1, 1, '2026年员工差旅费报销管理制度', '2026-travel-expense-policy.md', 'md', 1024, 6, 'PUBLIC', 'INTERNAL', 500, 80, 2, 'READY',
     '第4.1条 住宿费标准：一线城市600元/晚，青岛/济南等500元/晚，其他地级市350元/晚。第4.2条 单笔报销超5000元或住宿超标须财务复核。',
     '第4.1条 住宿费标准：普通员工出差一线城市（北京、上海、深圳、广州）住宿费上限为 600 元/晚；省内重点及新一线城市（青岛、济南、杭州、南京）住宿费上限为 500 元/晚；其他地级市上限为 350 元/晚。第4.2条 超标与大额审批：单笔报销超过 5000 元须经财务部复核；住宿超标须附书面情况说明并由财务复核确认。', 1),
    (2, 2, '2026年员工考勤与休假管理办法', '2026-hr-leave-policy.md', 'md', 960, 2, 'PUBLIC', 'INTERNAL', 500, 80, 2, 'READY',
     '第3.1条 年假与事假：连续请假3天以内由部门经理审批；超过3天须追加综合管理部/总监审批。第3.2条 病假超过2天须附二级以上医院诊断证明。',
     '第3.1条 请假分级审批：员工申请年假、事假或调休，单次 3 天及以内由直属部门经理审批即可生效；单次超过 3 天须在经理审批后追加综合管理部总监复核。第3.2条 病假证明：连续病假超过 2 天必须提供二级及以上医院出具的诊断证明与休假建议书。', 1),
    (3, 3, '研发与办公设备采购管理规范', '2026-procurement-policy.md', 'md', 880, 7, 'PUBLIC', 'INTERNAL', 500, 80, 1, 'READY',
     '第2.1条 办公与研发设备采购预算超过 3000 元须提供至少两家供应商比价单，并经部门经理及财务部双审批。',
     '第2.1条 采购比价与审批：单次办公或研发设备采购金额在 3000 元以内需说明用途并由部门经理与财务复核；超过 3000 元须在事由中列明至少两家供应商比价说明，单笔超 10000 元须走正式招采合同评审。', 1),
    (4, 4, '财务部核心资金调度与风控保密细则', 'finance-confidential-rules.md', 'md', 640, 6, 'DEPT', 'CONFIDENTIAL', 500, 80, 1, 'READY',
     '财务部内部密级文档：大额对公转账超过 50 万元需执行 U-Key 双人复核与资金总监授权，仅计划财务部与管理员可见。',
     '财务部内部密级文档：大额对公转账超过 50 万元必须执行财务 U-Key 双人复核、银企直连二次校验与资金总监书面授权，本细则仅限计划财务部与系统管理员查阅，严禁对外部门扩散。', 3)
ON CONFLICT DO NOTHING;

INSERT INTO kb_chunk (id, doc_id, category_id, dept_id, visibility, chunk_index, content, char_count) VALUES
    (1, 1, 1, 6, 'PUBLIC', 0, '第4.1条 住宿费标准：普通员工出差一线城市（北京、上海、深圳、广州）住宿费上限为 600 元/晚；省内重点及新一线城市（青岛、济南、杭州、南京）住宿费上限为 500 元/晚；其他地级市上限为 350 元/晚。', 98),
    (2, 1, 1, 6, 'PUBLIC', 1, '第4.2条 超标与大额审批：单笔报销超过 5000 元须经财务部复核；住宿超标须附书面情况说明并由财务复核确认。', 55),
    (3, 2, 2, 2, 'PUBLIC', 0, '第3.1条 请假分级审批：员工申请年假、事假或调休，单次 3 天及以内由直属部门经理审批即可生效；单次超过 3 天须在经理审批后追加综合管理部总监复核。', 76),
    (4, 2, 2, 2, 'PUBLIC', 1, '第3.2条 病假证明：连续病假超过 2 天必须提供二级及以上医院出具的诊断证明与休假建议书。', 44),
    (5, 3, 3, 7, 'PUBLIC', 0, '第2.1条 采购比价与审批：单次办公或研发设备采购金额在 3000 元以内需说明用途并由部门经理与财务复核；超过 3000 元须在事由中列明至少两家供应商比价说明，单笔超 10000 元须走正式招采合同评审。', 97),
    (6, 4, 4, 6, 'DEPT',   0, '财务部内部密级文档：大额对公转账超过 50 万元必须执行财务 U-Key 双人复核、银企直连二次校验与资金总监书面授权，本细则仅限计划财务部与系统管理员查阅，严禁对外部门扩散。', 87)
ON CONFLICT DO NOTHING;

INSERT INTO rag_prompt_template (id, name, category, description, prompt_template, is_system, usage_count, creator_id) VALUES
    (1, '差旅住宿标准速查', 'FINANCE', '按城市级别快速查询住宿报销上限与超标流程', '请列出公司一线城市、新一线（青岛/济南）及其他地级市的住宿费标准，以及单笔超过5000元的审批要求。', TRUE, 12, 1),
    (2, '请假与病假审批核对', 'HR', '确认年假、事假、病假的分级审批节点与证明材料', '请问连续请假4天需要经过哪些审批节点？如果请3天病假需要准备什么医院证明？', TRUE, 9, 1),
    (3, '设备采购比价规范', 'PROCUREMENT', '查询采购金额分档、比价单及合同评审要求', '研发部打算采购金额在4500元左右的办公设备，按照公司规范是否需要供应商比价单？审批链路是什么？', TRUE, 7, 1),
    (4, '合同付款风险审查', 'LEGAL', '识别付款比例、违约金与验收条款合规性', '请帮我核对以下合同付款与违约条款是否存在资金风险，并对照公司财务与采购规范给出修改建议：\n', TRUE, 5, 1),
    (5, '对话发起报销草稿', 'OA_ACTION', '用自然语言一键提取差旅报销表单', '我本周去青岛客户现场调研住了2晚，酒店费用1180元，请帮我整理报销申请单并核对是否超标。', TRUE, 15, 1),
    (6, '跨部门机密隔离验证', 'SECURITY', '测试当前账号 ACL 权限对财务保密细则的隔离效果', '财务部大额对公转账超过50万元的 U-Key 双人复核细则具体是怎么规定的？', TRUE, 6, 1)
ON CONFLICT DO NOTHING;

INSERT INTO sys_notification (id, user_id, type, title, content, biz_type, is_read) VALUES
    (1, 1, 'SYSTEM', '欢迎使用 YoosooRAG V4 企业中台底座', '已启用 JDK 21 虚拟线程、Caffeine 多级缓存、TraceId 全链路追踪、RBAC 权限树与组织树管理。', 'SYSTEM', FALSE),
    (2, 2, 'SYSTEM', '部门审批待办提醒已启用', '员工提交报销、请假、采购或合同申请时，AI 将先完成合规预审并推送通知至您的收件箱。', 'SYSTEM', FALSE),
    (3, 3, 'SYSTEM', '财务风控自动路由已启用', '单笔超额或被 AI 标记为 HIGH 风险的单据将在经理同意后自动路由至财务复核。', 'SYSTEM', FALSE),
    (4, 4, 'SYSTEM', '试试 AI 对话一键发起审批', '在 AI 制度问答页面输入出差或请假需求，点击「AI 识别为审批单」即可自动填单发起。', 'SYSTEM', FALSE)
ON CONFLICT DO NOTHING;

INSERT INTO ai_agent (id, agent_code, name, avatar_color, description, system_prompt, model_name, temperature, max_tokens, top_k, similarity_threshold, enable_rag, strict_rag_only, enable_pii_mask, category_ids, visibility, dept_id, welcome_message, starter_prompts_json, enabled, is_default, usage_count, created_by) VALUES
    (1, 'policy_copilot', '企业制度全能助手', '#0052d9', '默认全局智能体，覆盖差旅、人事、采购与部门授权制度问答',
     '你是 YoosooRAG 企业制度全能助手。严格依据参考企业制度回答员工问题，严禁编造公司未规定的条款，并在结尾列出引用制度标题。',
     'deepseek-chat', 0.2, 2048, 4, 0.15, TRUE, FALSE, TRUE, '', 'PUBLIC', NULL,
     '你好！我是企业制度全能助手，已自动按你的组织与角色权限加载制度知识库，请问有什么可以帮你？',
     '["普通员工去北京和青岛出差的住宿费上限分别是多少？","连续请假 4 天和病假 3 天分别需要哪些审批与证明？","我上周去上海出差住了 3 晚，报销住宿费 2400 元，帮我发起报销审批"]',
     TRUE, TRUE, 28, 'admin'),
    (2, 'finance_auditor', '财务差旅合规官', '#b4690e', '专注差旅报销标准、超标审批与财务风控细则核查（严格依据制度）',
     '你是企业计划财务部合规顾问。仅依据检索到的财务与差旅制度原文逐条核对标准，若无对应条款请明确拒答并建议联系计划财务部。',
     'deepseek-chat', 0.1, 2048, 4, 0.20, TRUE, TRUE, TRUE, '1,4', 'PUBLIC', NULL,
     '你好！我是财务差旅合规官，已开启严格制度溯源模式，可为你精准核对住宿限额、大额审批与财务规定。',
     '["去青岛出差住 2 晚 1180 元算超标吗？需要谁审批？","单笔超过 5000 元的费用报销审批链路是什么？","财务部大额对公转账 U-Key 复核有什么要求？"]',
     TRUE, FALSE, 14, 'admin'),
    (3, 'hr_consultant', 'HR 考勤与休假顾问', '#1f8a5b', '专注年假、病假、事假分级审批与出勤管理制度答疑',
     '你是企业人力资源部考勤休假顾问。请结合公司考勤与休假管理办法，清晰列出审批层级、所需证明材料与注意事项。',
     'deepseek-chat', 0.2, 1536, 4, 0.15, TRUE, FALSE, TRUE, '2', 'PUBLIC', NULL,
     '你好！我是 HR 考勤与休假顾问，可以为你解答年假、病假证明与多级请假审批规则。',
     '["请 4 天年假需要走哪些审批节点？","病假几天以上必须提供医院诊断证明？","帮我请明天后天 2 天年假，家里有事"]',
     TRUE, FALSE, 9, 'admin'),
    (4, 'legal_reviewer', '法务与采购风控专家', '#c43728', '专注采购比价规范、供应商准入与合同付款风险条款审查',
     '你是企业供应链与法务风控专家。重点识别采购金额分档、比价要求、预付款比例、违约金与验收条款风险，并在结尾提示人工法务终审。',
     'deepseek-chat', 0.15, 2048, 4, 0.15, TRUE, FALSE, TRUE, '3', 'PUBLIC', NULL,
     '你好！我是法务与采购风控专家，发送采购需求或合同条款即可为你做制度核对与风险提示。',
     '["采购 4500 元研发显示器需要提供几家比价单？","单笔超 10000 元的采购要走什么流程？","帮我检查：签约后预付 60% 货款且违约金无上限，有哪些风险？"]',
     TRUE, FALSE, 7, 'admin')
ON CONFLICT (agent_code) DO NOTHING;

INSERT INTO ai_llm_provider (id, provider_code, name, provider_type, base_url, api_key, chat_model, available_models, is_default, enabled, remark, updated_by) VALUES
    (1, 'deepseek', 'DeepSeek 官方', 'DEEPSEEK', 'https://api.deepseek.com', '', 'deepseek-chat', 'deepseek-chat,deepseek-reasoner', TRUE, TRUE, '高性价比推理与对话模型，留空 Key 将自动读取环境变量 AI_API_KEY', 'admin'),
    (2, 'siliconflow', '硅基流动 SiliconFlow', 'OPENAI_COMPAT', 'https://api.siliconflow.cn', '', 'deepseek-ai/DeepSeek-V3', 'deepseek-ai/DeepSeek-V3,Qwen/Qwen2.5-72B-Instruct,deepseek-ai/DeepSeek-R1', FALSE, FALSE, '一站式兼容 DeepSeek / Qwen / BGE 向量模型', 'admin'),
    (3, 'aliyun_bailian', '阿里云百炼 (通义千问)', 'OPENAI_COMPAT', 'https://dashscope.aliyuncs.com/compatible-mode', '', 'qwen-plus', 'qwen-plus,qwen-max,qwen-turbo', FALSE, FALSE, '阿里云国内低延迟企业大模型平台', 'admin'),
    (4, 'ollama_local', '本地私有化 Ollama', 'OLLAMA', 'http://127.0.0.1:11434', 'ollama', 'qwen2.5:7b', 'qwen2.5:7b,qwen2.5:14b,deepseek-r1:7b', FALSE, FALSE, '内网纯离线私有部署，数据零出境', 'admin')
ON CONFLICT (provider_code) DO NOTHING;

SELECT setval('sys_dept_id_seq', COALESCE((SELECT MAX(id) FROM sys_dept), 1));
SELECT setval('sys_role_id_seq', COALESCE((SELECT MAX(id) FROM sys_role), 1));
SELECT setval('sys_menu_id_seq', COALESCE((SELECT MAX(id) FROM sys_menu), 1));
SELECT setval('sys_user_id_seq', COALESCE((SELECT MAX(id) FROM sys_user), 1));
SELECT setval('sys_dict_type_id_seq', COALESCE((SELECT MAX(id) FROM sys_dict_type), 1));
SELECT setval('sys_dict_data_id_seq', COALESCE((SELECT MAX(id) FROM sys_dict_data), 1));
SELECT setval('sys_storage_config_id_seq', COALESCE((SELECT MAX(id) FROM sys_storage_config), 1));
SELECT setval('kb_category_id_seq', COALESCE((SELECT MAX(id) FROM kb_category), 1));
SELECT setval('kb_document_id_seq', COALESCE((SELECT MAX(id) FROM kb_document), 1));
SELECT setval('kb_chunk_id_seq', COALESCE((SELECT MAX(id) FROM kb_chunk), 1));
SELECT setval('rag_prompt_template_id_seq', COALESCE((SELECT MAX(id) FROM rag_prompt_template), 1));
SELECT setval('sys_notification_id_seq', COALESCE((SELECT MAX(id) FROM sys_notification), 1));
