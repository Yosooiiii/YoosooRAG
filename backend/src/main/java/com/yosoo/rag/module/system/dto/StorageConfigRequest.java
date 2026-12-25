package com.yosoo.rag.module.system.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class StorageConfigRequest {

    @NotBlank(message = "存储名称不能为空")
    private String name;

    @NotBlank(message = "存储类型不能为空")
    private String provider;

    private String endpoint;
    private String bucket;
    private String region;
    private String accessKey;
    private String secretKey;
    private String basePath;
    private String publicDomain;
    private Boolean isDefault;
    private Boolean enabled;
    private String remark;
}
