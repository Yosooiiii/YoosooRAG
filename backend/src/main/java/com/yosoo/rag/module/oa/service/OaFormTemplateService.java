package com.yosoo.rag.module.oa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.oa.dto.OaFormTemplateRequest;
import com.yosoo.rag.module.oa.entity.OaFormTemplate;
import com.yosoo.rag.module.oa.mapper.OaFormTemplateMapper;
import com.yosoo.rag.module.system.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OaFormTemplateService {

    private final OaFormTemplateMapper formTemplateMapper;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    public List<OaFormTemplate> listAll() {
        ensureBuiltinTemplates();
        return formTemplateMapper.selectList(new LambdaQueryWrapper<OaFormTemplate>()
                .orderByDesc(OaFormTemplate::getUpdatedAt));
    }

    public List<OaFormTemplate> listEnabled() {
        ensureBuiltinTemplates();
        return formTemplateMapper.selectList(new LambdaQueryWrapper<OaFormTemplate>()
                .eq(OaFormTemplate::getEnabled, true)
                .orderByAsc(OaFormTemplate::getId));
    }

    public OaFormTemplate getById(Long id) {
        OaFormTemplate tpl = formTemplateMapper.selectById(id);
        if (tpl == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "动态表单模板不存在");
        }
        return tpl;
    }

    @Transactional(rollbackFor = Exception.class)
    public OaFormTemplate create(OaFormTemplateRequest req, LoginUser user) {
        validateSchemaJson(req.getSchemaJson());
        String code = StringUtils.hasText(req.getFormCode())
                ? req.getFormCode().trim()
                : "form_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        Long dup = formTemplateMapper.selectCount(new LambdaQueryWrapper<OaFormTemplate>()
                .eq(OaFormTemplate::getFormCode, code));
        if (dup != null && dup > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "表单编码已存在: " + code);
        }

        LocalDateTime now = LocalDateTime.now();
        OaFormTemplate entity = new OaFormTemplate();
        entity.setFormCode(code);
        entity.setName(req.getName().trim());
        entity.setBizType(StringUtils.hasText(req.getBizType()) ? req.getBizType().trim().toUpperCase() : "CUSTOM");
        entity.setProcessKey(StringUtils.hasText(req.getProcessKey()) ? req.getProcessKey().trim() : "expenseApprovalProcess");
        entity.setDescription(req.getDescription());
        entity.setSchemaJson(req.getSchemaJson().trim());
        entity.setEnabled(req.getEnabled() == null ? Boolean.TRUE : req.getEnabled());
        entity.setVersion(1);
        entity.setCreatedBy(user != null ? user.getUsername() : "system");
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        formTemplateMapper.insert(entity);

        auditLogService.record(user, "OA_FORM", "CREATE_FORM_TEMPLATE", code, "创建动态表单：" + entity.getName());
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public OaFormTemplate update(Long id, OaFormTemplateRequest req, LoginUser user) {
        validateSchemaJson(req.getSchemaJson());
        OaFormTemplate existing = getById(id);
        existing.setName(req.getName().trim());
        if (StringUtils.hasText(req.getBizType())) {
            existing.setBizType(req.getBizType().trim().toUpperCase());
        }
        if (req.getProcessKey() != null) {
            existing.setProcessKey(req.getProcessKey().trim());
        }
        existing.setDescription(req.getDescription());
        existing.setSchemaJson(req.getSchemaJson().trim());
        if (req.getEnabled() != null) {
            existing.setEnabled(req.getEnabled());
        }
        existing.setVersion((existing.getVersion() != null ? existing.getVersion() : 1) + 1);
        existing.setUpdatedAt(LocalDateTime.now());
        formTemplateMapper.updateById(existing);

        auditLogService.record(user, "OA_FORM", "UPDATE_FORM_TEMPLATE", existing.getFormCode(),
                "更新动态表单：" + existing.getName() + " (v" + existing.getVersion() + ")");
        return existing;
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, LoginUser user) {
        OaFormTemplate existing = getById(id);
        formTemplateMapper.deleteById(id);
        auditLogService.record(user, "OA_FORM", "DELETE_FORM_TEMPLATE", existing.getFormCode(),
                "删除动态表单：" + existing.getName());
    }

    private void validateSchemaJson(String schemaJson) {
        try {
            List<Map<String, Object>> fields = objectMapper.readValue(schemaJson, new TypeReference<>() {});
            if (fields == null || fields.isEmpty()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "动态表单至少需要包含 1 个字段");
            }
            for (Map<String, Object> f : fields) {
                if (!StringUtils.hasText(String.valueOf(f.getOrDefault("key", "")))
                        || !StringUtils.hasText(String.valueOf(f.getOrDefault("label", "")))) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "每个表单字段必须配置有效的 key 和 label");
                }
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "表单 Schema JSON 格式非法: " + ex.getMessage());
        }
    }

    private synchronized void ensureBuiltinTemplates() {
        try {
            Long count = formTemplateMapper.selectCount(null);
            if (count != null && count > 0) {
                return;
            }
            LocalDateTime now = LocalDateTime.now();
            insertSeed("asset_requisition", "固定资产与办公设备领用表", "CUSTOM", "purchaseApprovalProcess",
                    "适用于笔记本、显示器、测试机等固定资产申领与归还登记",
                    """
                    [
                      {"key":"assetCategory","label":"资产类别","type":"select","required":true,"options":["笔记本电脑","显示器","移动测试设备","办公家具","软件License"],"width":"half"},
                      {"key":"quantity","label":"申领数量","type":"number","required":true,"min":1,"max":50,"defaultValue":1,"width":"half"},
                      {"key":"estimatedCost","label":"预估单价（元）","type":"number","required":true,"min":0,"defaultValue":3500,"width":"half"},
                      {"key":"expectedDate","label":"期望交付日期","type":"date","required":true,"width":"half"},
                      {"key":"usageLocation","label":"使用地点/工位","type":"input","required":true,"placeholder":"如 研发中心 A 座 502","width":"full"},
                      {"key":"justification","label":"业务用途与配置要求","type":"textarea","required":true,"placeholder":"请说明具体型号、配置需求及归属项目","width":"full"}
                    ]
                    """, now);

            insertSeed("overtime_request", "周末/节假日加班与调休申请表", "CUSTOM", "leaveApprovalProcess",
                    "适用于项目上线、值班保障等加班备案及调休时长核算",
                    """
                    [
                      {"key":"overtimeType","label":"加班类型","type":"radio","required":true,"options":["工作日延时","周末加班","法定节假日"],"defaultValue":"周末加班","width":"full"},
                      {"key":"overtimeDate","label":"加班日期","type":"date","required":true,"width":"half"},
                      {"key":"hours","label":"预计时长（小时）","type":"number","required":true,"min":1,"max":24,"defaultValue":4,"width":"half"},
                      {"key":"compensation","label":"补偿方式","type":"select","required":true,"options":["转为调休假期","按制度计发加班费"],"defaultValue":"转为调休假期","width":"half"},
                      {"key":"projectName","label":"关联项目/版本","type":"input","required":true,"placeholder":"如 YoosooRAG V5 发布上线","width":"half"},
                      {"key":"deliverables","label":"加班交付物说明","type":"textarea","required":true,"placeholder":"列出本次加班需完成的具体任务清单","width":"full"}
                    ]
                    """, now);

            insertSeed("supplier_onboarding", "新供应商准入与资质评审表", "CUSTOM", "majorContractCountersignProcess",
                    "绑定重大合同并行会签流，业务部门与财务部同步核验供应商资质",
                    """
                    [
                      {"key":"supplierName","label":"供应商全称","type":"input","required":true,"placeholder":"与营业执照一致","width":"half"},
                      {"key":"creditCode","label":"统一社会信用代码","type":"input","required":true,"placeholder":"18位信用代码","width":"half"},
                      {"key":"registeredCapital","label":"注册资本（万元）","type":"number","required":true,"min":1,"defaultValue":500,"width":"half"},
                      {"key":"settlementTerm","label":"结算账期","type":"select","required":true,"options":["月结30天","月结60天","验收后15日内","预付30%+尾款70%"],"defaultValue":"验收后15日内","width":"half"},
                      {"key":"isExclusive","label":"是否单一来源采购","type":"switch","required":false,"defaultValue":false,"width":"half"},
                      {"key":"qualificationNote","label":"资质核验与比价说明","type":"textarea","required":true,"placeholder":"说明三家比价情况、过往案例及风控评估","width":"full"}
                    ]
                    """, now);
        } catch (Exception ex) {
            log.debug("初始化内置动态表单模板跳过: {}", ex.getMessage());
        }
    }

    private void insertSeed(String code, String name, String bizType, String processKey,
                            String desc, String schemaJson, LocalDateTime now) {
        OaFormTemplate tpl = new OaFormTemplate();
        tpl.setFormCode(code);
        tpl.setName(name);
        tpl.setBizType(bizType);
        tpl.setProcessKey(processKey);
        tpl.setDescription(desc);
        tpl.setSchemaJson(schemaJson.trim());
        tpl.setEnabled(true);
        tpl.setVersion(1);
        tpl.setCreatedBy("system");
        tpl.setCreatedAt(now);
        tpl.setUpdatedAt(now);
        formTemplateMapper.insert(tpl);
    }
}
