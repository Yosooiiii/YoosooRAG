package com.yosoo.rag.module.docstudio.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.docstudio.dto.ContractComponentRequest;
import com.yosoo.rag.module.docstudio.entity.ContractComponent;
import com.yosoo.rag.module.docstudio.mapper.ContractComponentMapper;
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
public class ContractComponentService {

    private final ContractComponentMapper componentMapper;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    public List<ContractComponent> listAll(String category, String keyword) {
        ensureBuiltinComponents();
        LambdaQueryWrapper<ContractComponent> wrapper = new LambdaQueryWrapper<ContractComponent>()
                .orderByDesc(ContractComponent::getIsBuiltin)
                .orderByDesc(ContractComponent::getUpdatedAt);
        if (StringUtils.hasText(category)) {
            wrapper.eq(ContractComponent::getCategory, category.trim().toUpperCase());
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(ContractComponent::getName, kw)
                    .or().like(ContractComponent::getDescription, kw)
                    .or().like(ContractComponent::getComponentCode, kw));
        }
        return componentMapper.selectList(wrapper);
    }

    public ContractComponent getById(Long id) {
        ContractComponent comp = componentMapper.selectById(id);
        if (comp == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "自定义组件不存在");
        }
        return comp;
    }

    @Transactional(rollbackFor = Exception.class)
    public ContractComponent create(ContractComponentRequest req, LoginUser user) {
        validateBlocks(req.getBlocksJson());
        String code = StringUtils.hasText(req.getComponentCode())
                ? req.getComponentCode().trim()
                : "comp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Long dup = componentMapper.selectCount(new LambdaQueryWrapper<ContractComponent>()
                .eq(ContractComponent::getComponentCode, code));
        if (dup != null && dup > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "组件编码已存在: " + code);
        }

        LocalDateTime now = LocalDateTime.now();
        ContractComponent entity = new ContractComponent();
        entity.setComponentCode(code);
        entity.setName(req.getName().trim());
        entity.setCategory(StringUtils.hasText(req.getCategory()) ? req.getCategory().trim().toUpperCase() : "CUSTOM");
        entity.setIcon(StringUtils.hasText(req.getIcon()) ? req.getIcon().trim() : "🧩");
        entity.setDescription(req.getDescription());
        entity.setBlocksJson(req.getBlocksJson().trim());
        entity.setIsBuiltin(false);
        entity.setUsageCount(0);
        entity.setCreatedBy(user != null ? user.getUsername() : "system");
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        componentMapper.insert(entity);

        auditLogService.record(user, "COMPONENT_STUDIO", "CREATE_COMPONENT", code, "创建原子复合组件：" + entity.getName());
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public ContractComponent update(Long id, ContractComponentRequest req, LoginUser user) {
        validateBlocks(req.getBlocksJson());
        ContractComponent existing = getById(id);
        existing.setName(req.getName().trim());
        if (StringUtils.hasText(req.getCategory())) {
            existing.setCategory(req.getCategory().trim().toUpperCase());
        }
        if (StringUtils.hasText(req.getIcon())) {
            existing.setIcon(req.getIcon().trim());
        }
        existing.setDescription(req.getDescription());
        existing.setBlocksJson(req.getBlocksJson().trim());
        existing.setUpdatedAt(LocalDateTime.now());
        componentMapper.updateById(existing);

        auditLogService.record(user, "COMPONENT_STUDIO", "UPDATE_COMPONENT", existing.getComponentCode(),
                "更新原子复合组件：" + existing.getName());
        return existing;
    }

    @Transactional(rollbackFor = Exception.class)
    public ContractComponent cloneComponent(Long id, LoginUser user) {
        ContractComponent src = getById(id);
        LocalDateTime now = LocalDateTime.now();
        ContractComponent copy = new ContractComponent();
        copy.setComponentCode("comp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
        copy.setName(src.getName() + "（副本）");
        copy.setCategory(src.getCategory());
        copy.setIcon(src.getIcon());
        copy.setDescription(src.getDescription());
        copy.setBlocksJson(src.getBlocksJson());
        copy.setIsBuiltin(false);
        copy.setUsageCount(0);
        copy.setCreatedBy(user != null ? user.getUsername() : "system");
        copy.setCreatedAt(now);
        copy.setUpdatedAt(now);
        componentMapper.insert(copy);
        return copy;
    }

    public ContractComponent recordUsage(Long id) {
        ContractComponent comp = getById(id);
        comp.setUsageCount((comp.getUsageCount() != null ? comp.getUsageCount() : 0) + 1);
        comp.setUpdatedAt(LocalDateTime.now());
        componentMapper.updateById(comp);
        return comp;
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, LoginUser user) {
        ContractComponent existing = getById(id);
        componentMapper.deleteById(id);
        auditLogService.record(user, "COMPONENT_STUDIO", "DELETE_COMPONENT", existing.getComponentCode(),
                "删除原子复合组件：" + existing.getName());
    }

    private void validateBlocks(String blocksJson) {
        try {
            List<Map<String, Object>> list = objectMapper.readValue(blocksJson, new TypeReference<>() {});
            if (list == null || list.isEmpty()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "组件至少需要包含 1 个底层原子元素");
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "组件原子 JSON 非法: " + ex.getMessage());
        }
    }

    private synchronized void ensureBuiltinComponents() {
        try {
            Long count = componentMapper.selectCount(null);
            if (count != null && count > 0) {
                return;
            }
            LocalDateTime now = LocalDateTime.now();
            insertSeed("comp_trade_sig_atoms", "大宗贸易双栏开户行签章表（原子搭建示例）", "SIGNATURE", "🏦",
                    "由「多栏嵌套行容器 + 行内下划线填空流」纯原子拼装而成，支持自由增删任意开户行/法人字段并自带防跨页截断",
                    """
                    [
                      {
                        "id":"a1","type":"row_container","colWidths":"1fr 1fr","outerBorder":true,"innerDivider":true,
                        "style":{"keepTogether":true},
                        "nestedCols":[
                          {"items":[
                            {"kind":"title","text":"卖　　方","align":"center"},
                            {"kind":"kv","label":"卖方（章）：","text":"{{sellerName}}"},
                            {"kind":"kv","label":"住所：","text":"{{sellerAddress}}"},
                            {"kind":"kv","label":"法定代表人：","text":""},
                            {"kind":"kv","label":"业务联系人：","text":""},
                            {"kind":"kv","label":"电话：","text":""},
                            {"kind":"kv","label":"开户银行：","text":"{{sellerBank}}"},
                            {"kind":"kv","label":"账号：","text":"{{sellerAccount}}"}
                          ]},
                          {"items":[
                            {"kind":"title","text":"买　　方","align":"center"},
                            {"kind":"kv","label":"买方（章）：","text":"{{buyerName}}"},
                            {"kind":"kv","label":"住所：","text":"{{buyerAddress}}"},
                            {"kind":"kv","label":"法定代表人：","text":""},
                            {"kind":"kv","label":"业务联系人：","text":""},
                            {"kind":"kv","label":"电话：","text":""},
                            {"kind":"kv","label":"开户银行：","text":"{{buyerBank}}"},
                            {"kind":"kv","label":"账号：","text":"{{buyerAccount}}"}
                          ]}
                        ]
                      },
                      {
                        "id":"a2","type":"inline_flow",
                        "style":{"textAlign":"right","keepTogether":true},
                        "segments":[
                          {"kind":"text","text":"合同有效期限 "},
                          {"kind":"slot","text":"{{validFrom}}","minWidth":130},
                          {"kind":"text","text":" 至 "},
                          {"kind":"slot","text":"{{validTo}}","minWidth":130}
                        ]
                      }
                    ]
                    """, now);

            insertSeed("comp_trade_goods_grid", "大宗商品7列明细+合并合计表（原子搭建示例）", "TRADE", "📦",
                    "由「合并单元格自由网格表」原子搭建，展示如何自由设置 colspan 合并总金额单元格",
                    """
                    [
                      {
                        "id":"g1","type":"rich_grid_table","title":"1、产品信息","style":{"keepTogether":true},
                        "gridRows":[
                          [
                            {"text":"产品名称","colspan":1,"align":"center","bold":true,"bg":"#f8fafc"},
                            {"text":"规格型号","colspan":1,"align":"center","bold":true,"bg":"#f8fafc"},
                            {"text":"计量单位","colspan":1,"align":"center","bold":true,"bg":"#f8fafc"},
                            {"text":"数量","colspan":1,"align":"center","bold":true,"bg":"#f8fafc"},
                            {"text":"暂定单价","colspan":1,"align":"center","bold":true,"bg":"#f8fafc"},
                            {"text":"含税金额","colspan":1,"align":"center","bold":true,"bg":"#f8fafc"}
                          ],
                          [
                            {"text":"{{productName}}","colspan":1,"align":"center"},
                            {"text":"{{specModel}}","colspan":1,"align":"center"},
                            {"text":"吨","colspan":1,"align":"center"},
                            {"text":"{{quantity}}","colspan":1,"align":"center"},
                            {"text":"￥{{unitPrice}}","colspan":1,"align":"center"},
                            {"text":"￥{{taxAmount}}","colspan":1,"align":"center"}
                          ],
                          [
                            {"text":"总金额（人民币）","colspan":1,"align":"center","bold":true},
                            {"text":"￥{{totalAmount}}","colspan":5,"align":"center","bold":true}
                          ]
                        ]
                      }
                    ]
                    """, now);
        } catch (Exception ex) {
            log.debug("初始化内置原子复合组件跳过: {}", ex.getMessage());
        }
    }

    private void insertSeed(String code, String name, String category, String icon,
                            String desc, String blocksJson, LocalDateTime now) {
        ContractComponent comp = new ContractComponent();
        comp.setComponentCode(code);
        comp.setName(name);
        comp.setCategory(category);
        comp.setIcon(icon);
        comp.setDescription(desc);
        comp.setBlocksJson(blocksJson.trim());
        comp.setIsBuiltin(true);
        comp.setUsageCount(0);
        comp.setCreatedBy("system");
        comp.setCreatedAt(now);
        comp.setUpdatedAt(now);
        componentMapper.insert(comp);
    }
}
