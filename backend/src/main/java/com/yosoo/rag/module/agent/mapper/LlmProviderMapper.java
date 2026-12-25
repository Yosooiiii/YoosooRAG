package com.yosoo.rag.module.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yosoo.rag.module.agent.entity.LlmProvider;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface LlmProviderMapper extends BaseMapper<LlmProvider> {
}
