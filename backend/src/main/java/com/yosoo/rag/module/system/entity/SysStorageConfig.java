package com.yosoo.rag.module.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_storage_config")
public class SysStorageConfig {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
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
    private LocalDateTime updatedAt;
}
