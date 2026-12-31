-- YoosooRAG V4 高并发热查询复合索引迁移脚本（幂等，可在已运行 PostgreSQL 上直接执行）
CREATE INDEX IF NOT EXISTS idx_oa_order_status_created ON oa_approval_order(status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_oa_order_dept_status ON oa_approval_order(dept_id, status);
CREATE INDEX IF NOT EXISTS idx_oa_order_risk_status ON oa_approval_order(ai_risk_level, status);
CREATE INDEX IF NOT EXISTS idx_oa_order_no ON oa_approval_order(order_no);
CREATE INDEX IF NOT EXISTS idx_sys_notif_user_read ON sys_notification(user_id, is_read, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_kb_chunk_category ON kb_chunk(category_id);
CREATE INDEX IF NOT EXISTS idx_online_user ON sys_online_session(user_id);
CREATE INDEX IF NOT EXISTS idx_ai_query_user_created ON ai_query_log(user_id, created_at DESC);
