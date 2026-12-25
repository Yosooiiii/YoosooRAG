-- ==============================================================
-- YoosooRAG 初始化脚本 (PostgreSQL 16 + pgvector)
-- 包含：
--   1. pgvector / uuid 扩展
--   2. 系统权限底座表 (sys_dept, sys_user)
--   3. 企业级 RAG 知识库文档元数据表 (kb_document)
--   4. OA 审批业务单据与 AI 合规预审表 (oa_approval_order)
--   5. 初始演示数据（研发部/财务部/综合管理部 + 管理员/经理/员工账号）
-- ==============================================================

-- 1. 开启向量检索与 UUID 扩展（Spring AI PgVectorStore 依赖）
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS hstore;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- 2. 部门表（同时用于 OA 组织架构 & RAG 文档权限隔离）
CREATE TABLE IF NOT EXISTS sys_dept (
    id          BIGSERIAL PRIMARY KEY,
    parent_id   BIGINT       NOT NULL DEFAULT 0,
    dept_name   VARCHAR(64)  NOT NULL,
    dept_code   VARCHAR(32)  NOT NULL UNIQUE,
    sort_order  INT          NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE sys_dept IS '组织部门表';

-- 3. 用户表（简化 RBAC：role_code 支持 ADMIN / MANAGER / FINANCE / EMPLOYEE）
CREATE TABLE IF NOT EXISTS sys_user (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    password_hash VARCHAR(128) NOT NULL,
    nickname      VARCHAR(64)  NOT NULL,
    dept_id       BIGINT       NOT NULL REFERENCES sys_dept(id),
    role_code     VARCHAR(32)  NOT NULL DEFAULT 'EMPLOYEE',
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE sys_user IS '系统用户表';
COMMENT ON COLUMN sys_user.role_code IS '角色编码：ADMIN-管理员, MANAGER-部门经理, FINANCE-财务, EMPLOYEE-普通员工';

-- 4. 企业知识库文档元数据表
-- 核心企业级设计：visibility + dept_id 控制检索级 ACL 权限隔离
CREATE TABLE IF NOT EXISTS kb_document (
    id            BIGSERIAL PRIMARY KEY,
    title         VARCHAR(200) NOT NULL,
    file_name     VARCHAR(255) NOT NULL,
    file_type     VARCHAR(32)  NOT NULL,
    dept_id       BIGINT       NOT NULL REFERENCES sys_dept(id),
    visibility    VARCHAR(32)  NOT NULL DEFAULT 'PUBLIC',
    security_lvl  VARCHAR(32)  NOT NULL DEFAULT 'INTERNAL',
    chunk_count   INT          NOT NULL DEFAULT 0,
    status        VARCHAR(32)  NOT NULL DEFAULT 'READY',
    content_preview TEXT,
    uploader_id   BIGINT       NOT NULL REFERENCES sys_user(id),
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE kb_document IS '企业知识库文档表';
COMMENT ON COLUMN kb_document.visibility IS '可见范围：PUBLIC-全员可见, DEPT-仅本部门可见, ADMIN_ONLY-仅管理员可见';
COMMENT ON COLUMN kb_document.status IS '向量化状态：PROCESSING-处理中, READY-已就绪, FAILED-失败';

CREATE INDEX IF NOT EXISTS idx_kb_document_dept ON kb_document(dept_id);
CREATE INDEX IF NOT EXISTS idx_kb_document_visibility ON kb_document(visibility);

-- 5. OA 审批业务单据表（与 Flowable 流程实例关联 + 持久化 AI 合规预审结果）
CREATE TABLE IF NOT EXISTS oa_approval_order (
    id                   BIGSERIAL PRIMARY KEY,
    order_no             VARCHAR(64)    NOT NULL UNIQUE,
    biz_type             VARCHAR(32)    NOT NULL DEFAULT 'EXPENSE',
    title                VARCHAR(200)   NOT NULL,
    applicant_id         BIGINT         NOT NULL REFERENCES sys_user(id),
    dept_id              BIGINT         NOT NULL REFERENCES sys_dept(id),
    amount               NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    city                 VARCHAR(64),
    days                 INT            DEFAULT 1,
    reason               TEXT           NOT NULL,
    status               VARCHAR(32)    NOT NULL DEFAULT 'PENDING',
    process_instance_id  VARCHAR(64),
    ai_risk_level        VARCHAR(16)    DEFAULT 'UNKNOWN',
    ai_audit_summary     TEXT,
    ai_matched_rule      TEXT,
    ai_suggestion        TEXT,
    created_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE oa_approval_order IS 'OA 审批业务单据表（含 AI 合规预审结果）';
COMMENT ON COLUMN oa_approval_order.status IS '单据状态：PENDING-审批中, APPROVED-已通过, REJECTED-已驳回';
COMMENT ON COLUMN oa_approval_order.ai_risk_level IS 'AI 预审风险等级：LOW-低风险, MEDIUM-需复核, HIGH-高风险超标';

CREATE INDEX IF NOT EXISTS idx_oa_order_applicant ON oa_approval_order(applicant_id);
CREATE INDEX IF NOT EXISTS idx_oa_order_proc_inst ON oa_approval_order(process_instance_id);

-- ==============================================================
-- 初始演示数据
-- 默认测试密码均为：123456 (BCrypt 加密)
-- ==============================================================
INSERT INTO sys_dept (id, parent_id, dept_name, dept_code, sort_order) VALUES
    (1, 0, '潍坊总部综合管理部', 'HQ_ADMIN', 1),
    (2, 1, '智能制造研发中心', 'RD_CENTER', 2),
    (3, 1, '计划财务部', 'FINANCE', 3)
ON CONFLICT (dept_code) DO NOTHING;

SELECT setval('sys_dept_id_seq', COALESCE((SELECT MAX(id) FROM sys_dept), 1));

INSERT INTO sys_user (id, username, password_hash, nickname, dept_id, role_code) VALUES
    (1, 'admin',    '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '系统管理员', 1, 'ADMIN'),
    (2, 'manager',  '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '张经理（研发）', 2, 'MANAGER'),
    (3, 'finance',  '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '李会计（财务）', 3, 'FINANCE'),
    (4, 'employee', '$2a$10$iy48Of6VSB20J9RtjQM2keca0gg1I.fuvI/2eA8SYRG8h8s8493V.', '王工（研发员工）', 2, 'EMPLOYEE')
ON CONFLICT (username) DO NOTHING;

SELECT setval('sys_user_id_seq', COALESCE((SELECT MAX(id) FROM sys_user), 1));

-- 预置两份示例企业制度，便于直接体验 RAG 问答与 AI 审批预审
INSERT INTO kb_document (id, title, file_name, file_type, dept_id, visibility, security_lvl, chunk_count, status, content_preview, uploader_id) VALUES
    (1, '2026年员工差旅费报销管理制度', '2026-travel-expense-policy.md', 'md', 3, 'PUBLIC', 'INTERNAL', 3, 'READY',
     '【第4.1条 住宿费标准】普通员工出差一线城市（北京、上海、深圳）住宿费上限为 600 元/晚；省内及新一线城市（青岛、济南等）住宿费上限为 500 元/晚；其他地级市上限为 350 元/晚。【第4.2条 超标审批】单笔报销超过 5000 元须经总经理/总监加签；住宿超标须附书面情况说明并经财务复核。',
     1),
    (2, '财务部核心资金调度与风控保密细则', 'finance-confidential-rules.md', 'md', 3, 'DEPT', 'CONFIDENTIAL', 2, 'READY',
     '【财务部内部密级文档】大额对公转账超过 50 万元需执行 U-Key 双人复核，此条款仅计划财务部与管理员可见，严禁对外部门公开。',
     3)
ON CONFLICT DO NOTHING;

SELECT setval('kb_document_id_seq', COALESCE((SELECT MAX(id) FROM kb_document), 1));
