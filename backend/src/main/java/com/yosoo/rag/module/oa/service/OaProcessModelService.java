package com.yosoo.rag.module.oa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.oa.dto.ProcessModelRequest;
import com.yosoo.rag.module.oa.entity.OaProcessModel;
import com.yosoo.rag.module.oa.mapper.OaProcessModelMapper;
import com.yosoo.rag.module.system.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.ProcessDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OaProcessModelService {

    private final OaProcessModelMapper modelMapper;
    private final BpmnXmlGenerator bpmnXmlGenerator;
    private final RepositoryService repositoryService;
    private final AuditLogService auditLogService;

    public List<OaProcessModel> listModels() {
        return modelMapper.selectList(
                new LambdaQueryWrapper<OaProcessModel>().orderByDesc(OaProcessModel::getUpdatedAt)
        );
    }

    public OaProcessModel getModel(Long id) {
        OaProcessModel model = modelMapper.selectById(id);
        if (model == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "流程模型不存在");
        }
        return model;
    }

    @Transactional(rollbackFor = Exception.class)
    public OaProcessModel createModel(ProcessModelRequest req, LoginUser user) {
        if (!StringUtils.hasText(req.getModelKey())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "流程标识不能为空");
        }
        String modelKey = req.getModelKey().trim();
        Long count = modelMapper.selectCount(
                new LambdaQueryWrapper<OaProcessModel>().eq(OaProcessModel::getModelKey, modelKey)
        );
        if (count != null && count > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "流程标识已存在: " + modelKey);
        }

        String name = req.getName().trim();
        String bpmnXml = bpmnXmlGenerator.generate(modelKey, name, req.getGraphJson());
        LocalDateTime now = LocalDateTime.now();

        OaProcessModel model = new OaProcessModel();
        model.setModelKey(modelKey);
        model.setName(name);
        model.setBizType(StringUtils.hasText(req.getBizType()) ? req.getBizType().trim().toUpperCase() : "EXPENSE");
        model.setDescription(req.getDescription());
        model.setGraphJson(req.getGraphJson());
        model.setBpmnXml(bpmnXml);
        model.setDeployed(false);
        model.setVersion(1);
        model.setCreatedBy(user != null ? user.getUsername() : "system");
        model.setCreatedAt(now);
        model.setUpdatedAt(now);
        modelMapper.insert(model);
        return model;
    }

    @Transactional(rollbackFor = Exception.class)
    public OaProcessModel updateModel(Long id, ProcessModelRequest req, LoginUser user) {
        OaProcessModel model = getModel(id);
        String name = StringUtils.hasText(req.getName()) ? req.getName().trim() : model.getName();
        String graphJson = StringUtils.hasText(req.getGraphJson()) ? req.getGraphJson() : model.getGraphJson();
        String bpmnXml = bpmnXmlGenerator.generate(model.getModelKey(), name, graphJson);

        model.setName(name);
        if (StringUtils.hasText(req.getBizType())) {
            model.setBizType(req.getBizType().trim().toUpperCase());
        }
        model.setDescription(req.getDescription());
        model.setGraphJson(graphJson);
        model.setBpmnXml(bpmnXml);
        model.setUpdatedAt(LocalDateTime.now());
        modelMapper.updateById(model);
        return model;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteModel(Long id) {
        getModel(id);
        modelMapper.deleteById(id);
    }

    public String previewXml(ProcessModelRequest req) {
        String key = StringUtils.hasText(req.getModelKey()) ? req.getModelKey().trim() : "customPreviewProcess";
        String name = StringUtils.hasText(req.getName()) ? req.getName().trim() : "自定义审批流程";
        return bpmnXmlGenerator.generate(key, name, req.getGraphJson());
    }

    @Transactional(rollbackFor = Exception.class)
    public OaProcessModel deployModel(Long id, LoginUser user) {
        OaProcessModel model = getModel(id);
        String xml = bpmnXmlGenerator.generate(model.getModelKey(), model.getName(), model.getGraphJson());

        Deployment deployment;
        ProcessDefinition procDef;
        try {
            deployment = repositoryService.createDeployment()
                    .name(model.getName())
                    .addString(model.getModelKey() + ".bpmn20.xml", xml)
                    .deploy();
            procDef = repositoryService.createProcessDefinitionQuery()
                    .deploymentId(deployment.getId())
                    .singleResult();
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Flowable 流程部署失败: " + ex.getMessage());
        }

        if (procDef == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "流程部署后未生成流程定义");
        }

        model.setDeployed(true);
        model.setDeploymentId(deployment.getId());
        model.setProcessDefinitionId(procDef.getId());
        model.setVersion(procDef.getVersion());
        model.setBpmnXml(xml);
        model.setUpdatedAt(LocalDateTime.now());
        modelMapper.updateById(model);

        auditLogService.record(
                user, "OA", "DEPLOY_CUSTOM_WORKFLOW", model.getModelKey(),
                String.format("动态部署自定义流程：%s（Key=%s, Version=v%d, DeploymentId=%s）",
                        model.getName(), model.getModelKey(), procDef.getVersion(), deployment.getId())
        );
        return model;
    }
}
