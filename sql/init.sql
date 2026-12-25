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

CREATE TABLE IF NOT EXISTS sys_user (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    password_hash VARCHAR(128) NOT NULL,
    nickname      VARCHAR(64)  NOT NULL,
    email         VARCHAR(128),
    phone         VARCHAR(32),
    dept_id       BIGINT       NOT NULL REFERENCES sys_dept(id),
    role_code     VARCHAR(32)  NOT NULL DEFAULT 'EMPLOYEE',
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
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

CREATE TABLE IF NOT EXISTS sys_audit_log (
    id           BIGSERIAL PRIMARY KEY,
    operator_id  BIGINT,
    operator     VARCHAR(64)  NOT NULL,
    role_code    VARCHAR(32),
    module       VARCHAR(32)  NOT NULL,
    action       VARCHAR(64)  NOT NULL,
    target_id    VARCHAR(64),
    detail       TEXT,
    status       VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS',
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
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
    id              BIGSERIAL PRIMARY KEY,
    category_id     BIGINT       NOT NULL DEFAULT 1 REFERENCES kb_category(id),
    title           VARCHAR(200) NOT NULL,
    file_name       VARCHAR(255) NOT NULL,
    file_type       VARCHAR(32)  NOT NULL,
    file_size       BIGINT       NOT NULL DEFAULT 0,
    dept_id         BIGINT       NOT NULL REFERENCES sys_dept(id),
    visibility      VARCHAR(32)  NOT NULL DEFAULT 'PUBLIC',
    security_lvl    VARCHAR(32)  NOT NULL DEFAULT 'INTERNAL',
    chunk_size      INT          NOT NULL DEFAULT 500,
    chunk_overlap   INT          NOT NULL DEFAULT 80,
    chunk_count     INT          NOT NULL DEFAULT 0,
    status          VARCHAR(32)  NOT NULL DEFAULT 'READY',
    content_preview TEXT,
    full_content    TEXT,
    uploader_id     BIGINT       NOT NULL REFERENCES sys_user(id),
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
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
    process_instance_id  VARCHAR(64),
    ai_risk_level        VARCHAR(16)    DEFAULT 'UNKNOWN',
    ai_audit_summary     TEXT,
    ai_matched_rule      TEXT,
    ai_suggestion        TEXT,
    created_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_kb_doc_dept ON kb_document(dept_id);
CREATE INDEX IF NOT EXISTS idx_kb_chunk_doc ON kb_chunk(doc_id);
CREATE INDEX IF NOT EXISTS idx_rag_session_user ON rag_session(user_id);
CREATE INDEX IF NOT EXISTS idx_rag_msg_session ON rag_message(session_id);
CREATE INDEX IF NOT EXISTS idx_oa_order_applicant ON oa_approval_order(applicant_id);
CREATE INDEX IF NOT EXISTS idx_oa_order_proc ON oa_approval_order(process_instance_id);
CREATE INDEX IF NOT EXISTS idx_audit_created ON sys_audit_log(created_at DESC);

INSERT INTO sys_dept (id, parent_id, dept_name, dept_code, leader_name, sort_order) VALUES
    (1, 0, '潍坊总部综合管理部', 'HQ_ADMIN', '陈总监', 1),
    (2, 1, '智能制造研发中心', 'RD_CENTER', '张经理', 2),
    (3, 1, '计划财务部', 'FINANCE', '李会计', 3),
    (4, 1, '供应链与采购部', 'PROCUREMENT', '周主管', 4)
ON CONFLICT (dept_code) DO NOTHING;

INSERT INTO sys_user (id, username, password_hash, nickname, email, phone, dept_id, role_code) VALUES
    (1, 'admin',    '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '系统管理员', 'admin@yosoo.cn', '13800000001', 1, 'ADMIN'),
    (2, 'manager',  '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '张经理', 'manager@yosoo.cn', '13800000002', 2, 'MANAGER'),
    (3, 'finance',  '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '李会计', 'finance@yosoo.cn', '13800000003', 3, 'FINANCE'),
    (4, 'employee', '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '王工', 'wang@yosoo.cn', '13800000004', 2, 'EMPLOYEE')
ON CONFLICT (username) DO NOTHING;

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
    ('policy.large_amount_threshold', '5000', 'POLICY', '单笔报销触发财务复核的大额阈值（元）', 'admin')
ON CONFLICT (config_key) DO NOTHING;

INSERT INTO kb_document (id, category_id, title, file_name, file_type, file_size, dept_id, visibility, security_lvl, chunk_count, status, content_preview, full_content, uploader_id) VALUES
    (1, 1, '2026年员工差旅费报销管理制度', '2026-travel-expense-policy.md', 'md', 1024, 3, 'PUBLIC', 'INTERNAL', 2, 'READY',
     '第4.1条 住宿费标准：一线城市600元/晚，青岛/济南等500元/晚，其他地级市350元/晚。第4.2条 单笔报销超5000元或住宿超标须财务复核。',
     '第4.1条 住宿费标准：普通员工出差一线城市（北京、上海、深圳、广州）住宿费上限为 600 元/晚；省内重点及新一线城市（青岛、济南、杭州、南京）住宿费上限为 500 元/晚；其他地级市上限为 350 元/晚。第4.2条 超标与大额审批：单笔报销超过 5000 元须经财务部复核；住宿超标须附书面情况说明并由财务复核确认。', 1),
    (2, 2, '2026年员工考勤与休假管理办法', '2026-hr-leave-policy.md', 'md', 960, 1, 'PUBLIC', 'INTERNAL', 2, 'READY',
     '第3.1条 年假与事假：连续请假3天以内由部门经理审批；超过3天须追加综合管理部/总监审批。第3.2条 病假超过2天须附二级以上医院诊断证明。',
     '第3.1条 请假分级审批：员工申请年假、事假或调休，单次 3 天及以内由直属部门经理审批即可生效；单次超过 3 天须在经理审批后追加综合管理部总监复核。第3.2条 病假证明：连续病假超过 2 天必须提供二级及以上医院出具的诊断证明与休假建议书。', 1),
    (3, 3, '研发与办公设备采购管理规范', '2026-procurement-policy.md', 'md', 880, 4, 'PUBLIC', 'INTERNAL', 1, 'READY',
     '第2.1条 办公与研发设备采购预算超过 3000 元须提供至少两家供应商比价单，并经部门经理及财务部双审批。',
     '第2.1条 采购比价与审批：单次办公或研发设备采购金额在 3000 元以内需说明用途并由部门经理与财务复核；超过 3000 元须在事由中列明至少两家供应商比价说明，单笔超 10000 元须走正式招采合同评审。', 1),
    (4, 4, '财务部核心资金调度与风控保密细则', 'finance-confidential-rules.md', 'md', 640, 3, 'DEPT', 'CONFIDENTIAL', 1, 'READY',
     '财务部内部密级文档：大额对公转账超过 50 万元需执行 U-Key 双人复核与资金总监授权，仅计划财务部与管理员可见。',
     '财务部内部密级文档：大额对公转账超过 50 万元必须执行财务 U-Key 双人复核、银企直连二次校验与资金总监书面授权，本细则仅限计划财务部与系统管理员查阅，严禁对外部门扩散。', 3)
ON CONFLICT DO NOTHING;

INSERT INTO kb_chunk (id, doc_id, category_id, dept_id, visibility, chunk_index, content, char_count) VALUES
    (1, 1, 1, 3, 'PUBLIC', 0, '第4.1条 住宿费标准：普通员工出差一线城市（北京、上海、深圳、广州）住宿费上限为 600 元/晚；省内重点及新一线城市（青岛、济南、杭州、南京）住宿费上限为 500 元/晚；其他地级市上限为 350 元/晚。', 98),
    (2, 1, 1, 3, 'PUBLIC', 1, '第4.2条 超标与大额审批：单笔报销超过 5000 元须经财务部复核；住宿超标须附书面情况说明并由财务复核确认。', 55),
    (3, 2, 2, 1, 'PUBLIC', 0, '第3.1条 请假分级审批：员工申请年假、事假或调休，单次 3 天及以内由直属部门经理审批即可生效；单次超过 3 天须在经理审批后追加综合管理部总监复核。', 76),
    (4, 2, 2, 1, 'PUBLIC', 1, '第3.2条 病假证明：连续病假超过 2 天必须提供二级及以上医院出具的诊断证明与休假建议书。', 44),
    (5, 3, 3, 4, 'PUBLIC', 0, '第2.1条 采购比价与审批：单次办公或研发设备采购金额在 3000 元以内需说明用途并由部门经理与财务复核；超过 3000 元须在事由中列明至少两家供应商比价说明，单笔超 10000 元须走正式招采合同评审。', 97),
    (6, 4, 4, 3, 'DEPT',   0, '财务部内部密级文档：大额对公转账超过 50 万元必须执行财务 U-Key 双人复核、银企直连二次校验与资金总监书面授权，本细则仅限计划财务部与系统管理员查阅，严禁对外部门扩散。', 87)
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
    (1, 1, 'SYSTEM', '欢迎使用 YoosooRAG V3 企业工作台', '系统已就绪：已加载 4 套 Flowable 审批流程、4 份企业示范制度与 6 条快捷 Prompt 模板。', 'SYSTEM', FALSE),
    (2, 2, 'SYSTEM', '部门审批待办提醒已启用', '员工提交报销、请假、采购或合同申请时，AI 将先完成合规预审并推送通知至您的收件箱。', 'SYSTEM', FALSE),
    (3, 3, 'SYSTEM', '财务风控自动路由已启用', '单笔超额或被 AI 标记为 HIGH 风险的单据将在经理同意后自动路由至财务复核。', 'SYSTEM', FALSE),
    (4, 4, 'SYSTEM', '试试 AI 对话一键发起审批', '在 AI 制度问答页面输入出差或请假需求，点击「AI 识别为审批单」即可自动填单发起。', 'SYSTEM', FALSE)
ON CONFLICT DO NOTHING;

SELECT setval('sys_dept_id_seq', COALESCE((SELECT MAX(id) FROM sys_dept), 1));
SELECT setval('sys_user_id_seq', COALESCE((SELECT MAX(id) FROM sys_user), 1));
SELECT setval('kb_category_id_seq', COALESCE((SELECT MAX(id) FROM kb_category), 1));
SELECT setval('kb_document_id_seq', COALESCE((SELECT MAX(id) FROM kb_document), 1));
SELECT setval('kb_chunk_id_seq', COALESCE((SELECT MAX(id) FROM kb_chunk), 1));
SELECT setval('rag_prompt_template_id_seq', COALESCE((SELECT MAX(id) FROM rag_prompt_template), 1));
SELECT setval('sys_notification_id_seq', COALESCE((SELECT MAX(id) FROM sys_notification), 1));
