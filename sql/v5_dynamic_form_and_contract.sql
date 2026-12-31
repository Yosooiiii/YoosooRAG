-- YoosooRAG V5 扩展迁移脚本（幂等）：OA 动态表单引擎 + 可视化拖拽合同模板画板
ALTER TABLE oa_approval_order ADD COLUMN IF NOT EXISTS form_template_id BIGINT;
ALTER TABLE oa_approval_order ADD COLUMN IF NOT EXISTS form_data_json TEXT;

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

CREATE INDEX IF NOT EXISTS idx_oa_order_form_tpl ON oa_approval_order(form_template_id);
CREATE INDEX IF NOT EXISTS idx_oa_form_tpl_enabled ON oa_form_template(enabled, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_contract_tpl_cat ON doc_contract_template(category, updated_at DESC);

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
CREATE INDEX IF NOT EXISTS idx_contract_comp_cat ON doc_contract_component(category, updated_at DESC);
